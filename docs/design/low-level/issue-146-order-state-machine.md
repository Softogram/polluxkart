# E14-01 The states of an order: one table of moves, and one way to make them

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/` and `api/audit/`, with the words of the history of changes in `web/`.**
Ticket: #146 (E14-01), part of epic #24.
Test plan: [../test/issue-146-order-state-machine.md](../test/issue-146-order-state-machine.md)

## Words used below

- **Status:** where the goods of an order are, such as `CONFIRMED` or `SHIPPED`.
  An order also has a payment status, where the money is, which this document does not change.
- **Move:** one change of an order's status, such as from `CONFIRMED` to `PACKED`.
- **Transition table:** the fixed list of every move that is allowed, who may make it, and what it announces.
  A state machine is a status with such a table: the status can only change along it.
- **Mover:** whoever makes a move: the shopper of the order, an admin, or the shop itself (a job, or a listener of a payment).
- **Idempotency key:** a random id sent with a move, so that the same move sent twice, after a double click or a lost answer, is made once.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Row lock:** a hold on one row of the database for the rest of a transaction, so that another transaction that wants the same row waits until the first ends.
- **Trigger:** a small program inside the database that runs whenever a row is written, and can refuse it.
- **Event and listener:** a note that something happened, saved in the same transaction as the change, and a piece of code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Audit log:** the record of who did what, which nobody can change or delete (#104).
- **ArchUnit:** a test library that fails the build when the code breaks a rule of its structure, such as who may call a method.
- **RTO (return to origin):** a parcel that the courier brings back to the shop undelivered.

## What was already decided before this document

- **The statuses, and the moves between them,** are those of [order-lifecycle.md](../high-level/order-lifecycle.md) (proposed 2026-09-13), and the database knows the nine statuses since #133.
- **A move is a conditional change**: it succeeds only from the status that its mover saw, so two moves at once cannot both win (`polluxkart-commerce`, section 7).
- **An audit record is an `AuditEntry` event published in the transaction of the change** (#104, Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).
  Audit's own listener writes it after the commit, once for each id.
  The ticket was written before #104 and spoke of order's own listener calling audit; publishing the entry gives the same promise, the way every service does it.
- **An order's amounts and lines never change once it is placed,** and the shop never deletes one (#133).
  The database login of the running shop, `pk_app`, could change only `status`, `payment_status` and `version` of an order.
- **Finished work is merged without the owner** once `make ci` passes, and smaller questions are delegated choices (owner decisions, 2026-12-19 and 2026-12-20).

## Why

The first version had no rule about statuses at all: an admin screen could set any status on any order, and nothing kept a history of who did it ([legacy audit](../../legacy/audit-2026-09.md), sections 1.3 and 3.2).
So an order could jump from "pending" to "delivered", a shipped order could be cancelled, and nobody could tell afterwards why.

Every later action (paying, packing, shipping, delivering, cancelling, returning) changes a status.
If each of them wrote the status in its own way, one of them would forget the history, the audit record or the race.
So there is one table of moves, one method that makes a move, and the database refuses any other way.

## The change

### The transition table

| From | To | Who may | A note |
|---|---|---|---|
| `PENDING_PAYMENT` | `CONFIRMED` | the shop, once the payment is verified | |
| `PENDING_PAYMENT` | `CANCELLED` | the shop (the payment failed or ran out), the shopper | |
| `CONFIRMED` | `PACKED` | an admin | |
| `CONFIRMED` | `CANCELLED` | the shopper, an admin | needed from an admin |
| `PACKED` | `SHIPPED` | an admin | |
| `PACKED` | `CANCELLED` | an admin | needed |
| `SHIPPED` | `DELIVERED` | an admin | |
| `SHIPPED` | `RTO` | an admin | |
| `DELIVERED` | `RETURN_REQUESTED` | the shopper | |
| `RETURN_REQUESTED` | `RETURNED` | an admin | |
| `RETURN_REQUESTED` | `DELIVERED` | an admin, who declines the return | needed |

Every other pair of statuses, and every other mover, is refused.
Nothing leads back to `PENDING_PAYMENT`, and nothing leaves `CANCELLED`, `RTO` or `RETURNED`.
There are no undo moves: a mistake is put right by the next move, such as cancelling a packed order.

The table lives in one class of the order service, `Transitions`, with each row naming its event.
The database keeps a copy, `orders.status_moves`, and refuses any move that is not in it ("The database keeps the table too", below).
A test compares the two row by row.

### One method: `OrderStates.move`

```java
Moved move(Move asked)   // Move(order, from, to, mover, note, key)
```

- `from` is the status that the mover saw, such as the one on the admin's screen.
- `note` is a few words of why, at most 500 characters, or nothing.
- `key` is the idempotency key. The page makes one for each press; the shop makes one from what caused the move, such as the id of a payment's event, so that a repeated event moves once.

It does this, in one transaction, and in this order:

1. **The table.** A move that is not in the table for this mover is refused with 409 `illegal_transition`, before anything is read.
   A move that needs a note and has none is refused with 400 `move_note_needed`.
2. **The order, held.** It reads the order with a row lock (`SELECT ... FOR UPDATE`).
   No order with this id is 404 `order_not_found`.
   A shopper who moves somebody else's order gets the same 404, so nobody learns that the order exists.
3. **A repeat.** When a move of this order already has this key, the answer is that earlier move, and nothing changes.
   The same key with another move, another mover or another note is 400 `move_key_reused`.
4. **The race.** When the order is no longer at `from`, somebody else moved it first, and the answer is 409 `order_status_changed`.
5. **The move.** It writes a row of `orders.order_status_history`: from, to, the mover, their id, the note, the key and the time.
   The database applies it to the order (below), and adds one to its `version`.
6. **The event and the audit record.** It publishes the row's event, and an `AuditEntry`, in the same transaction.

It returns the move: its id, from, to and when.
A repeat returns the first move, also when the order has moved on since, so every repeat gets the same answer.

**Why the lock comes first.**
Two moves from `CONFIRMED` at the same moment, such as an admin's "Pack" and the shopper's "Cancel", both ask for the row.
The second waits until the first has saved, then reads the new status, and is refused.
Exactly one wins, and the loser has changed nothing and learns why.
The same holds for one move sent twice at once with one key: the second waits, finds the first by its key, and answers with it.

**It joins a transaction that is already open.**
So an action can make the move and another change of its own together, and a rollback undoes both: no history row, no event and no audit record are left.
A refusal leaves that transaction able to commit: the method writes nothing before it answers, and gives its answer after its own part of the transaction, so the action may catch `order_status_changed` and carry on.
It calls no other service, so it may run inside a transaction (`ServiceCallGuard` would refuse a call).

### The database keeps the table too

The status of an order changes only through a row of its history.

- `pk_app` may no longer change `status` or `version` of `orders.orders` at all.
  It keeps the right to change `payment_status`, which the payments of E13 will use, and which also lets it lock the row.
- A trigger on `orders.order_status_history` (`order_status_history_applies`) applies each new row to its order before the row is saved, with the rights of the owner of the tables.
  It changes the status only from the row's `from_status` (`UPDATE ... WHERE status = from`), and refuses the row when the order is not there (`order_status_history_from_holds`).
  It refuses a move that is not in `orders.status_moves` for that mover (`order_status_history_move_allowed`), and one that needs a note and has none (`order_status_history_note_given`).
- The first row of an order, which has no `from_status`, is written with the order when it is placed (#133).
  It must name the order's own status at version 0 (`order_status_history_starts_with_the_order`), and an order has one first row only (`order_status_history_starts_once`).
  It is `PENDING_PAYMENT` or `CONFIRMED`, by the shopper (`order_status_history_first_move`).
- A new order starts as an order is placed: `PENDING_PAYMENT` waiting for an online payment, or `CONFIRMED` for cash on delivery, at version 0 (`orders_start_placed`).
  By the end of the transaction that saved it, it has its first row (`orders_start_in_history`).
  So no order can be saved further along the table, which would be a status written without a move.
- Every move has a key, and the first row none (`order_status_history_key_given`); one key moves one order once (`order_status_history_key_once`).
- A note is 1 to 500 characters, or nothing (`order_status_history_note_form`).

So the history always tells the truth: each row names the status that the order really had before it, and no status changes without a row.
The method checks everything first and gives the friendly answer; the database is the last line, for a mistake in a later ticket or a hand-made fix.

### Only one method writes a move

Three checks keep it so:

- **ArchUnit:** no class but `OrderStates` calls `StatusHistory.write`, the only code that adds a move to the history, and `OrderStates` does call it.
- **The source:** no file of the shop's code changes `orders.orders` with SQL, and only `StatusHistory` and the placing of an order (`OrderBook.save`, the first row) add history rows.
- **The database:** `pk_app` has no right to change the status itself, so any other way fails with "permission denied".

### Events

Each row of the table names one event, published in the transaction of the move, so it exists exactly when the move does.

| Move | Event |
|---|---|
| to `CONFIRMED` | `OrderConfirmed` |
| to `PACKED` | `OrderPacked` |
| to `SHIPPED` | `OrderShipped` |
| `SHIPPED` to `DELIVERED` | `OrderDelivered` |
| to `RTO` | `OrderSentBack` |
| to `RETURN_REQUESTED` | `OrderReturnRequested` |
| to `RETURNED` | `OrderReturned` |
| `RETURN_REQUESTED` to `DELIVERED` | `OrderReturnDeclined` |
| to `CANCELLED` | `OrderCancelled`, which also names the status it left |

Each carries the order's id and number, the shopper's id and the time: ids and facts, no personal data, because finished events are kept 30 days.
`OrderDelivered` is published for a parcel that arrived, and not again when an admin declines a return, so review (#160) and the emails count a delivery once.
They are records in `order.api`, so that review may listen to `OrderDelivered` (Rule 7), and `ServiceContractsTest` sends each through JSON and back.
Nobody listens to them yet: each action ticket adds its own listeners.

### The audit record

Each move publishes one `AuditEntry` with the action `ORDER_STATUS_CHANGED`, the order's number as its subject, and `ORDER_STATUS` from the old to the new status.
The mover becomes its actor: an admin by their id, the shopper as a customer by theirs, and the shop as the shop.
**The entry's id is the id of the move's history row,** so a move has exactly one entry, and audit's listener writes it once however often the event comes (`ON CONFLICT (id) DO NOTHING`).
The note stays out of the audit log, because an admin types it, and the log holds no text that a person typed about somebody.

The admin page "History of changes" (#165) names the action "Order moved to another status", in a new group "Orders", with each status in words, and the order's number as its subject.
It links to nothing yet: the page of an order is #147's.

### The shopper's copy of their data

A note is new data about a shopper's order, so the copy of #166 shows each order's history: each status, when, whether the shopper, an admin or the shop made the move, and its note.
It names no admin, as the rest of the copy does.

### Where the actions plug in

The actions are later tickets.
Each does its own steps around one call of `move`, and none writes a status itself.

- **Before the move,** with no transaction open, what must happen first and can be repeated with the same key: the invoice before `SHIPPED` (#155), the stock consumed (#149).
- **With the move,** in one transaction, a change of the order service's own data: the action opens the transaction and calls `move` inside it.
  The payment status (E13) joins the same row as a new column of the move, and the trigger applies it too; until then nothing changes it after placing.
- **After the move,** a listener of its event, with an id of its own and a key made from the move, so a repeated event acts once: the release of the stock and the refund after `OrderCancelled`, the emails, review after `OrderDelivered`.

| Ticket | Calls `move` for | Its own steps |
|---|---|---|
| #138 to #144 (paying) | `PENDING_PAYMENT` to `CONFIRMED` or `CANCELLED`, by the shop | the payment status in the same move; commit or release the stock after |
| #137 (a shopper cancels) | `PENDING_PAYMENT` or `CONFIRMED` to `CANCELLED`, by the shopper | release and refund after |
| #147, #149 (admin, packing and shipping) | `CONFIRMED` to `PACKED`, `PACKED` to `SHIPPED` | the invoice and the stock before shipping |
| #150 (delivered) | `SHIPPED` to `DELIVERED` | the cash collected as its own step afterwards, once the courier paid the shop (settled while building #150) |
| #151 to #153 (returns, RTO, an admin cancels) | the moves of returns, `SHIPPED` to `RTO`, cancelling | credit note, stock back, refund after |

A payment that is captured after its order was cancelled ("late capture" in [order-lifecycle.md](../high-level/order-lifecycle.md)) needs a move from `CANCELLED` back to `CONFIRMED`, only for an order cancelled while it waited for its payment.
It is not in the table: #144 adds it, with a change of `order-lifecycle.md` first.

## Edge cases

- **The same key on another order** is another move, because a key belongs to one order.
- **A repeat after the order moved on**, such as a late double click of "Pack" after shipping, answers with the packing, and changes nothing.
- **A note of spaces** counts as no note; a note is kept as typed, without the spaces at its ends.
- **A shopper's move of an order that is not theirs** is 404 `order_not_found`, as for an order that does not exist.
  A move that the table never allows is 409 `illegal_transition` before the order is read, so that answer says nothing about the order either.
- **Two different moves from one status at once,** such as "Pack" and "Cancel", or "Pack" twice with two keys: one wins, the other is 409 `order_status_changed`.
- **A move whose transaction is rolled back** after it, by the action around it, leaves no history row, no event and no audit record, and the order keeps its status.
- **A status that a later ticket adds** fails the test of every pair until each of its pairs is classified, and the migration that allows it in `orders_status_known` must also list its moves in `orders.status_moves`.

## Questions on the ticket, and how they were settled

The ticket asked the owner four questions.
The first touches money and the law of returns, so it was asked on #146 on 2026-12-22, with the recommended option built until the owner answers.
Nobody waits for it.
The other three are delegated choices ([decisions.md](../../platform/decisions.md), "The states of an order (2026-12-22)").

1. **The moves, and who may cancel what.** As [order-lifecycle.md](../high-level/order-lifecycle.md) proposes: an admin may cancel a packed order, and nobody cancels after shipping, when the way back is a return or the courier bringing the parcel back. Asked.
2. **Undo moves.** None, as proposed. Delegated.
3. **A note.** Needed when an admin cancels an order or declines a return, because the shopper is told the reason; optional for every other move. Delegated.
4. **Who marks an order delivered.** Admins only at launch; updates from couriers can join that row later as moves by the shop. Delegated.

Settled while building it, also delegated:

5. **Every move has an audit record,** also the shopper's and the shop's, with the order's number as its subject.
6. **A lost race is its own answer,** 409 `order_status_changed`, so the page can say that somebody else changed the order, apart from a move that is never allowed.
7. **The database keeps a copy of the table** and applies each move itself, as inventory does with stock (#119).
8. **A new order starts as placing makes it, with its first row,** so that saving an order is no way around the table either.
9. **A refusal does not spoil the transaction of the action around it,** so a payment that arrives for an order that was cancelled meanwhile can be handled in the same transaction (#144).

## What is cut

- **The actions** and their stock, money, invoice and emails (E12-08, E13-02, E13-05, E14-04 to E14-08), and the admin's order screens (#147): no address of the API makes a move yet.
- **Moves of the payment status** (E13).
- **Cancelling or returning part of an order, and sending a returned parcel again**, which are not in the launch table.

## Open questions for the owner

Asked on #146 on 2026-12-22, and nobody waits:

1. Which orders may be cancelled, and by whom (recommended: the shopper until packing, an admin until shipping, nobody after).
