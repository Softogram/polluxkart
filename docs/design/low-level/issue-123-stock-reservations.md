# E10-05 Stock reservations: reserve, commit, release and consume

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/`.**
Ticket: #123 (E10-05), part of epic #20.
Test plan: [../test/issue-123-stock-reservations.md](../test/issue-123-stock-reservations.md)

## Words used below

- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB.
- **On hand, held, available:** units in the shop, units of those that wait for orders, and the difference. What #119 built.
- **Movement:** one change of a stock number, kept for ever in `inventory.stock_movements`.
- **Reservation:** units that the shop holds for one order, so that nobody else can buy them. It has lines, one for each version, and a status.
- **Hold time:** how long an active reservation waits for its order to be paid or confirmed.
- **Idempotency key:** a random id that a caller sends with one request. When the same request comes again with it, the shop does it once.
- **Interface (`InventoryApi`):** the list of calls that other services may make to inventory. Today they are plain Java calls; one day they may cross a network.
- **Typed result:** an answer that says what happened as data, such as "out of stock", instead of an error.
- **Lock order:** the order in which a transaction takes the locks of several rows. When every transaction takes them in the same order, two can never wait for each other for ever (a deadlock).
- **Trigger:** a small program that the database runs by itself when a row is written.

## Why

The first version read the stock in its code, and then wrote a new number (`docs/legacy/audit-2026-09.md`, sections 3.1 and 3.2).
Two shoppers who bought the last phone at the same moment both read "1 left", and both were sold it.
Its reservations never ended either, so stock that nobody paid for stayed blocked.

Orders cannot share a database transaction with inventory, because they are separate services (`docs/design/high-level/service-boundaries.md`, "Placing an order across services").
So the order service first asks inventory to hold the units, then saves the order, and tells inventory afterwards what became of it.
This ticket builds those calls.
Nothing calls them yet: order placement (#133), payments (E13), shipping (#149) and cancelling (#137) do.

## The change

### Four calls

`InventoryApi` gets four methods.

| Call | What it does | Stock |
|---|---|---|
| `reserve(ReserveStock)` | Holds units of each line for an order, all or nothing | `reserved` grows by each line |
| `commit(ReservationId)` | Keeps holding for a confirmed order: cash on delivery saved, or payment captured | Nothing changes |
| `release(ReservationId)` | Gives the units back: the order failed, was cancelled, or its payment ran out | `reserved` falls by each line |
| `consume(ReservationId)` | The units left the shop with the order | `on_hand` and `reserved` fall together |

A reservation moves one way only.

```mermaid
stateDiagram-v2
  [*] --> ACTIVE: reserve
  ACTIVE --> COMMITTED: commit
  ACTIVE --> RELEASED: release
  COMMITTED --> RELEASED: release
  COMMITTED --> CONSUMED: consume
  RELEASED --> [*]
  CONSUMED --> [*]
```

A reservation that is released or consumed never becomes active again.
When an order needs stock again, for example a payment that arrives after its order was cancelled (`order-lifecycle.md`, "Late capture"), it makes a new reservation with a new key.

### What goes in and what comes out

All of these are records in `com.polluxkart.inventory.api`, so they can cross a network one day (Rule 2 of `service-boundaries.md`).

```java
ReserveStock(UUID idempotencyKey, OrderId order, List<Line> lines, int holdMinutes)
ReserveStock.Line(SkuId sku, int quantity)

Reservation(ReservationOutcome outcome, ReservationId id, Instant heldUntil, List<SkuId> outOfStock)
ReservationOutcome { RESERVED, OUT_OF_STOCK, RELEASED }

ReservationMove(MoveOutcome outcome, ReservationStatus status)
MoveOutcome { DONE, NOT_ALLOWED }
ReservationStatus { ACTIVE, COMMITTED, RELEASED, CONSUMED }
```

- A `ReserveStock` has 1 to 100 lines, each version once, 1 to 10,000 units in a line, and a hold of 1 to 60 minutes. The record itself refuses anything else, before it is sent.
- `RESERVED`: the units are held, `id` names the reservation and `heldUntil` says until when it is active.
- `OUT_OF_STOCK`: nothing is held, and `outOfStock` names each version that has too few. It says no number, as the page of a product says none (decisions.md, "In stock on the page of a product").
- `RELEASED`: only for a key that came before. Its reservation was made, and has been given back since. Nothing is held now, and the caller needs a new key to try again.
- A move answers `DONE` when the reservation is now where the call wanted it, or past it on the one way. It answers `NOT_ALLOWED` when it cannot get there, and `status` says where it stands.

Out of stock and a move that is not allowed are answers, not errors, because the caller decides what to do next (Rule 2).
Errors are mistakes of the caller, and come as a `ServiceException` with a code:

| Code | When |
|---|---|
| `idempotency_key_reused` | A key that came before, with another order, other lines or another hold time |
| `order_holds_stock` | A new reservation for an order that holds stock already, that is not released |
| `reservation_not_found` | A move for a reservation that does not exist |

### Which moves are allowed

| Call | From `ACTIVE` | From `COMMITTED` | From `RELEASED` | From `CONSUMED` | From `SENT_BACK` (#152) |
|---|---|---|---|---|---|
| `commit` | moves to `COMMITTED` | `DONE`, nothing changes | `NOT_ALLOWED` | `DONE`, nothing changes | `DONE`, nothing changes |
| `release` | moves to `RELEASED` | moves to `RELEASED` | `DONE`, nothing changes | `NOT_ALLOWED` | `NOT_ALLOWED` |
| `consume` | `NOT_ALLOWED` | moves to `CONSUMED` | `NOT_ALLOWED` | `DONE`, nothing changes | `DONE`, nothing changes |
| `sendBack` (#152) | `NOT_ALLOWED` | `NOT_ALLOWED` | `NOT_ALLOWED` | moves to `SENT_BACK` | `DONE`, nothing changes |

Since #152 a consumed reservation whose parcel came back moves on to `SENT_BACK`, with the units that passed the shop's check: [issue-152-returned-to-origin.md](issue-152-returned-to-origin.md).
`ReservationRulesTest` checks every cell of this table.

- **Commit of a consumed reservation is `DONE`,** because a reservation is only consumed after it was committed. Such a call can only be an old one that arrives late.
- **Consume of an active reservation is not allowed.** An order ships only after it was confirmed, and that commits its reservation first.
- **Commit works also after the hold time.** The order service's own job asks the payment service about an order past its hold, and may commit then (`order-lifecycle.md`, "Expiry"). Only the sweeper of #124 looks at the hold time, and it waits a grace period on top.

### The tables

| Table | What it holds |
|---|---|
| `stock_reservations` | One row for each reservation: `id`, `idempotency_key` (unique), `order_id`, `status`, `hold_minutes` (1 to 60), `created_at`, `held_until` |
| `stock_reservation_lines` | One row for each version of a reservation: `reservation_id`, `sku_id`, `quantity` (1 to 10,000), with the pair as its key |

`data-model.md` had planned one table with a row for each order and version, each with its own status and key.
Two tables keep one status, one key and one hold time for the whole reservation, so its lines can never disagree.

The database guards them, so that a later mistake in the code cannot break them:

- At most one reservation of an order is not released: a unique index on `order_id` for every status but `RELEASED`.
- A new reservation is `ACTIVE`, and a status moves only along the arrows above. The trigger `stock_reservations_one_way` refuses anything else, also a change to the same status.
- `pk_app`, the database login of the running shop, may change only the column `status`. It may never delete a reservation, nor change or delete a line.

### Reserving: never read, then write

Reserving holds each line with one new `RESERVE` movement, as `data-model.md` ("The reservation rule") says.
The trigger of #119 adds it to `reserved`, and takes the lock of the stock row while it does.
When too few units are free, the check `stock_reserved_within_on_hand` refuses, and nothing of the movement is saved.
No code reads a number first, so two shoppers can never both get the last unit.

All in one transaction, in this order:

1. The reservation row, with its key, its order, `ACTIVE`, and `held_until` from the shop's clock plus the hold time.
2. Its lines.
3. One movement for each line, through `StockMovements.write` (#120), in lock order.
   A refusal ends the transaction, and the database undoes everything of it: the reservation, its lines, and the lines held before.

Then, for a refusal, inventory reads the numbers of all lines once more and names every version that has too few at that moment.
When none has too few any more, because units arrived in between, it names the version that was refused.

**Lock order.**
Every reservation takes the stock rows of its versions sorted by id, as PostgreSQL sorts a `uuid`: byte by byte, each byte without a sign.
Java's own `UUID.compareTo` compares numbers with a sign and can sort two ids the other way, so `LockOrder` in inventory compares like PostgreSQL, and a test holds both against each other.
Release and consume read the lines with `ORDER BY sku_id`, so they take the rows in the same order.
And each call takes the row of its reservation first and the stock rows after it.
So two orders that want the same two versions, listed the other way round, never wait for each other for ever.

### Sent twice, held once

- **The same key with the same request:** the answer of the first time, with the same id and hold time, and nothing is held a second time.
- **The same key at the same moment:** the reservation row comes first in the transaction, so the second waits at its unique key until the first is saved, and then answers what the first saved.
  The second never reaches the stock rows, so it is never refused as out of stock for units that the first took.
  After a refusal inventory still looks for the key once more, as `StockAdmin` does since #119.
- **The same key after its reservation was released:** `RELEASED`, and nothing is held.
- **The same key with another order, other lines or another hold:** `idempotency_key_reused`, and nothing changes.
- **A refusal saves nothing,** also not its key. The same key may try again later, and gets `RESERVED` when units arrived in between. Trying again holds nothing twice, because the first try held nothing.

**Moves need no key of their own.**
A move names its reservation, and a reservation moves one way only.
So a move that is repeated finds the reservation where the first one left it, answers `DONE`, and changes nothing.
A move and its repeat can never be told apart, and there is no second, different move with the same name that a key would have to keep apart.

### Moving: the reservation's own lock decides

Each move first takes the lock of the reservation row (`SELECT ... FOR UPDATE`), and a second move of the same reservation waits for it until the first has finished.
Then it reads where the reservation stands, which no other move can change any more before this transaction ends.

- When the move is allowed from there, it changes the status.
  Then release writes a `RELEASE` movement for each line, and consume a `SALE` movement, in the same transaction.
  Should a later change ever lose the lock, the trigger still refuses the second of two moves to the same status, so nothing moves twice.
- When it is not, nothing changes, and the answer comes from the table above.

A first plan changed the status first and read it only when nothing had changed.
That read came after the lock was gone, so it could see a later move: a consume that found an active reservation could read "committed" a moment later and answer wrongly.

Ten releases of one reservation at the same moment therefore give one `RELEASE` movement for each line, and ten answers `DONE`.

A release and a commit of one reservation at the same moment both end with it released: the commit before the release is allowed, and a commit after it is not.

### The numbers always add up

For every version, `reserved` is the sum of what its movements held and gave back.
Each status change and its movements are one transaction, so `reserved` also equals the units in the lines of all active and committed reservations.
The tests check both after every race.

A `RESERVE` movement can make a version run low, and then `StockMovements.write` publishes `StockLow` (#120) as for an admin's change.
`RELEASE` and `SALE` never make one run low: the first frees units, and the second takes units that were already held.

### Who may call

`InventoryApi` is for other services, inside the program.
There is no address for the browser, and no page.
Inventory never reads order data (Rule 7): it knows an order only by the id it was given.

The calls refuse to run inside a transaction of the caller (`ServiceCallGuard`), because inventory commits its own work, which the caller's rollback could not undo once it crosses a network.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A version that never had a movement | Out of stock. No stock row is made |
| One line of three has too few | Out of stock, naming it. No line is held, no reservation and no movement is saved |
| The database fails in the middle of a reservation | The transaction is undone, and nothing is held |
| 50 shoppers want the last 5 units at once | 5 reservations, 45 answers out of stock, and `reserved` is 5 |
| A reserve that timed out is sent again | The same reservation, held once |
| The order service crashes between reserving and saving its order | The reservation stays active. The sweeper of #124 releases it after the hold time and a grace period |
| An admin takes units away while orders hold them | The admin can never take away units that are held, as in #119 |
| A move for an unknown id | `reservation_not_found` |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Reserving stock". The owner can change them.

1. **How long is stock held for a shopper who pays online?** 30 minutes, as proposed. The caller says how long, from 1 to 60 minutes, because only order knows how a shopper pays. Order passes 30 when it is built (#133). Also possible: a longer hold, which blocks other buyers longer, or a shorter one, which can cancel slow payers.
2. **More units ordered than are free: refuse the whole order, or offer what there is?** The whole reservation is refused, and the answer names each version that has too few, without a number. The shopper changes the cart and tries again. Also possible: hold what there is and say how many, which shows a number that may be wrong a second later.
3. **Can admins see which orders hold stock?** Not on a page of its own. The history of each version already names the order of every hold and release. Also possible: a list of active reservations for each version, which can come with the orders in admin (#147).

Three more, from building it:

4. **Two tables in place of one,** so that a reservation has one status, one key and one hold time.
5. **Moves name the reservation and need no key,** because a reservation moves one way only.
6. **The database refuses a status that goes backwards, a second live reservation of one order, and any change but the status.**

## What later tickets must do

- **#124 (sweeper):** release `ACTIVE` reservations past `held_until` plus a grace period.
  Take the lock of each reservation as `release` does, and look again under it that it is still `ACTIVE` and past its time, so that a commit at the same moment wins or loses cleanly.
- **#133 (placing an order):** reserve with a key of its own for the attempt, and save the reservation id with the order. When saving fails, release it. Pass 30 minutes for online payment.
- **#134 (cash on delivery) and E13 (payment):** commit once the order is confirmed. A `NOT_ALLOWED` with `RELEASED` means that the stock is no longer held.
- **#137, #153 (cancelling):** release. **#149 (shipping):** consume before the order is `SHIPPED`.
- **E13-07 (late capture):** a new reservation with a new key for the same order.
