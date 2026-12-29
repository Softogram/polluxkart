# E14-09 Returns: accepting a returned order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-28), in `api/order/`, `api/inventory/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #401 (E14-09), part of epic #24.
Test plan: [../test/issue-401-accept-returns.md](../test/issue-401-accept-returns.md)

## Words used below

- **Return:** a shopper sends a delivered order back to the shop, because something is wrong with it (#151).
- **Accepting a return:** an admin has the item back, has checked it, and agrees that the shopper gets their money back.
- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Reservation:** the units of stock that an order holds (#123). It is `CONSUMED` once its parcel left the shop (#149).
- **Stock movement:** one change of a stock number, a row that is never changed or deleted (#119). `RETURN` is its reason for units that a shopper sent back.
- **The check:** what an admin does with an item that came back: open it and look whether each unit can be sold again.
- **Written off:** a unit that failed the check. It never goes back on sale.
- **Credit note:** the GST paper that takes an issued invoice back (#157). GST is India's goods and services tax.
- **Refund:** money that the shop sends back for a payment that Razorpay took, once and never more than was taken (#145).
- **Cash on delivery:** the shopper pays the courier in cash at the door, and the courier pays the shop later (#150). "The cash is recorded" means that an admin recorded that the courier paid it.
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written. A **deferred** one runs when the transaction ends.
- **Confirm dialog:** the question that a page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).

## What was already decided before this document

- **Returns within 7 days of delivery, only for an item that arrived damaged or faulty, or the wrong item; a full refund or a replacement at the shopper's choice** (owner decision, 2026-12-22, on #169). The replacement is #403.
- **A refund of an online payment starts within 2 working days of receiving the returned item; cash on delivery is refunded to a UPI ID or bank account within 7 working days** (owner decision, 2026-12-22, on #169). UPI is India's system for paying from one bank account to another by phone. Paying the cash back is #402.
- **The move is in the table already** (#146): `RETURN_REQUESTED` to `RETURNED`, by an admin, with no note required, and the event `OrderReturned`. `RETURNED` is an end: no move leads out of it.
- **A unit that fails the shop's check never goes back on sale; a unit of an accepted return that fails it is written off** (#152, and decisions.md, "A return asked for and declined (2026-12-28)", which said "built with #401").
- **A caller of refunds moves the order first, and then, in a listener with no transaction open, asks for a refund of each captured attempt** with a key of its own (#145). `REFUND_PENDING` comes to an order paid online that is `CANCELLED`, `RTO` or `RETURNED`, from what payment tells order of its refunds.
- **A credit note takes the whole invoice back,** asked for outside a transaction with `InvoiceApi.issueCreditNote(order, RETURNED)`, and a repeat gives the same one (#157). Its PDF is made by itself (#388).
- **Collected cash goes on only to a refund of it** (#150): the trigger `orders_cash_collected_as_recorded` lets `COD_COLLECTED` change only to `REFUND_PENDING` or `REFUNDED`.
- **A second payment of an order that was paid already goes back by itself** (#144), so whoever refunds the order leaves it out (`CancelledOrders.toGiveBack`).
- **A shopper who is owed money cannot delete the account** (#167): `Unfinished` names a `RETURNED` order whose payment is `REFUND_PENDING` as money coming back.
- **A return keeps the shopper's right to review and their review** (#160, decisions.md, "Reviews from shoppers who received the product"). So this ticket touches no review.
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).

## Why

A shopper whose phone arrived cracked asked to return it (#151), and the shop arranged its way back.
Once it is back and an admin has looked at it, five things must follow, each exactly once:
the units that can be sold again go back on sale and the others are written off, the invoice is taken back by a credit note, a shopper who paid online gets all the money back, a shopper who paid in cash is owed it, and the shopper is told.
A double click, a lost answer, a restart of the server, or two admins pressing at the same moment must not do any of them twice, and must not lose one.

## The request

`POST /api/v1/admin/orders/{number}/return-accept`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body names the status that the page showed, the units of each line that passed the check, and a note:
  `{"from": "RETURN_REQUESTED", "unitsBack": [0, 1], "note": "The screen of the first is cracked, as the shopper said."}`.
  `unitsBack` has one number for each line of the order, in the order in which the order lists its lines.
- The answer is `200` with `{"number": "...", "returnedAt": "..."}`. A repeat with the same key gets the same answer, also after the order moved on.

`AdminReturns.accept` does this, in this order:

1. **The status.** Any `from` but `RETURN_REQUESTED` is `409 illegal_transition`, before anything is read.
2. **The order.** No such number is `404 order_not_found`.
3. **The check.** `UnitsCheck.of`, the check of #152 under a name that fits both: `unitsBack` must have one number for each line, each from 0 to the line's quantity, or `400 units_back_invalid`. When a unit is written off, the note must say why, or `400 write_off_note_needed`. A note of spaces is none. The lines of an order never change, so this is read without a lock.
4. **In one transaction:**
   1. **The move.** `OrderStates.move` from `RETURN_REQUESTED` to `RETURNED`, by the admin, with the note and the key. It holds the order's row until the transaction ends, so another move of the same order waits, and then sees what this one did. `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move or with another note, and nothing changed then.
   2. **What passed the check.** For a new move, one row of `orders.returned_lines` for each line, with its units back. For a repeat of the key, the rows that the first press wrote: when they say other units, `400 move_key_reused`, and nothing changed.
   3. **The cash, for a new move of an order paid in cash.** Its payment status is read under the move's lock. `COD_COLLECTED` becomes `REFUND_PENDING`: the shop owes the cash back. `COD_PENDING`, cash that nobody recorded yet, is `409 cash_not_recorded`, and the whole transaction is undone.

So two presses at once with one key make one move, and both get the same answer; ten keys at once make one move, and nine get `409 order_status_changed`.
"Accept" and "Decline" at the same moment ask for the same row: exactly one wins, and the other gets `409 order_status_changed`.
"Accept" and "Record the cash" at the same moment take the same row too: when the cash goes first, the accept sees it recorded and goes on; when the accept goes first, it finds no cash, is refused and undone, and the cash is recorded after it.

**Why a cash order waits for its cash:** the shop owes back only cash that it holds.
Until an admin records that the courier paid it, the cash may still be with the courier, and the order's payment status says `COD_PENDING`.
An order paid in cash ends `RETURNED` only with its payment `REFUND_PENDING`, which #402 turns into `REFUNDED` when the cash is paid back.

**Why the check of the cash is under the lock and not before it:** recording the cash also holds the order's row (#150).
Read before the lock, a press could see no cash a moment before the cash is recorded, which only refuses one press too many; read under it, the answer is always the order's own.
One place decides, so nothing repeats it.

## What follows the move

Four listeners of `OrderReturned`, in `ReturnedOrders`, each with no transaction open, each safe to repeat:

| Listener | Does | A repeat |
|---|---|---|
| `order.credit_returned_order` | `InvoiceApi.issueCreditNote(order, RETURNED)` | The same credit note |
| `order.restock_returned_order` | `InventoryApi.takeBack(reservation, units)`, the units of each version that passed the check | A reservation that came back changes nothing |
| `order.refund_returned_order` | For each attempt of `toGiveBack`, `PaymentApi.refund` of its whole amount, with the reason `RETURNED` and the key `keyOf(order, attempt)` | The same key gets the same refund, and Razorpay is asked once |
| `order.order_returned_email` | One email to the shopper, keyed `order.order_returned/<order id>`; none for a shopper who deleted the account since (#167), whose money goes back all the same | The outbox keeps the key once |

A return has no step for the parcel: the parcel was delivered (#150) and stays so.
The way back to the shop was arranged by the shop outside the courier's record (#151).

**The move comes first, and everything else follows it,** because the move decides between "accepted" and "declined".
A listener that fails is not lost: its event stays open and is handed to it again, and the alarm of #177 sees one that gave up.
No listener waits for another: the credit note, the stock, the refund and the email are independent.

**The keys are made from the order,** not from the move: an order is returned once at most, because `RETURNED` is an end.
The refund is the attempt's whole amount, which is the order's total, the delivery fee included.
A cash order has nothing to refund through Razorpay: `PaymentApi.taken` names no attempt of it, and its cash is owed by its payment status.

## The units that come back

**Built in inventory:** `InventoryApi.takeBack(ReservationId, List<UnitsBack>)`, beside `sendBack` of #152, with the same `UnitsBack(SkuId, units)` for each version of the reservation.

- Allowed for a `CONSUMED` reservation, whose units left the shop with the parcel.
- It holds the reservation's row first, and the stock rows after it in the order that PostgreSQL sorts their ids, as every move of a reservation does.
- It moves the reservation from `CONSUMED` to the new status `RETURNED`, and writes one stock movement `RETURN` for each version with at least one unit back: `on_hand` grows by those units, and `reserved` stays.
- A version whose units all failed the check gets no movement: its units left the shop's count when the parcel was shipped, and never come back to it.
- A repeat finds the reservation `RETURNED`, writes nothing, and answers `DONE`. A reservation that is not consumed, or that came back undelivered, answers `NOT_ALLOWED` with its status, and changes nothing.
- A list that does not name each version of the reservation once, or names more units than it holds, is an `IllegalArgumentException`: only a mistake in the caller sends one.

`sendBack` and `takeBack` share one method, which differs only in the status that it moves to and the reason of its movements.

The database holds the same rules as a second door:

| Rule | Says |
|---|---|
| `stock_reservations_status_known` | A reservation may also be `RETURNED` |
| `stock_reservations_one_way` | A reservation moves from `CONSUMED` to `RETURNED` too, and nowhere from `RETURNED` |
| `stock_movements_back_as_sent` | A movement `RTO` belongs to an order whose reservation is `SENT_BACK`, a movement `RETURN` to one whose reservation is `RETURNED`, and all of an order's units back of a version stay within the units that its reservation held of it |

So no unit comes back twice, no more units come back than left, and a unit comes back only by the way its order came back.

**Why no movement of its own for a write-off:** as for #152, a movement must change a number, and a unit that failed the check changes none: it is not counted on hand since the parcel left.
What was written off stands on the order's record of the check, with the admin's note, and the page of the order shows it.

**The wrong item:** when the shop sent the wrong item, the unit of the order's line never left the shelf, although the shop's count let it go at shipping.
So the admin counts it as back: the line's units go back on sale, which makes the count right again.
Whatever is wrong with the item that did come back is a stock adjustment of its own version (#119).

## The record of the check

`orders.returned_lines`: one row for each line of an order whose return was accepted, with its units back. The units written off are the line's quantity less them.
It has the shape and the rules of `orders.sent_back_lines` (#152), for `RETURNED` in place of `RTO`, in a table of its own so that each table names one status.

| Rule | Says |
|---|---|
| Primary key `(order_id, position)`, and a foreign key to the order's line | One row for each line of the order, never one of a line that the order does not have |
| `returned_lines_of_an_order_returned` | A row is written only for an order that is `RETURNED` |
| `returned_lines_within_the_line` | Units back are from 0 to the line's quantity |
| `order_status_history_return_checked` | Deferred, when the transaction ends: a move to `RETURNED` has a row for every line of its order, and a note when any unit is written off |

The running shop (`pk_app`) may add rows and read them, and never changes or deletes one.
`ReturnedLines` in `order/internal/persistence` writes and reads them; the lines as they were sold are `OrderBook.soldOf`, for both checks.

## The cash that is owed

`OrderBook.markCashOwed(order)` writes `REFUND_PENDING` for an order paid in cash whose cash was collected, in the move's transaction and under its lock.
The database holds the rule as a second door:

| Rule | Says |
|---|---|
| `orders_cash_owed_when_returned` | Deferred, when the transaction ends: an order paid in cash is `RETURNED` exactly when its payment is `REFUND_PENDING` or `REFUNDED`. So a returned cash order always owes or paid its cash back, and no other cash order owes any |
| `orders_cash_owed_as_collected` | At once, on each change of the payment of an order in cash: `REFUND_PENDING` comes only from `COD_COLLECTED`, and `REFUNDED` only from `REFUND_PENDING`. So cash that was never recorded can never be owed, and cash is paid back only once owed |

The rule of #150 (`orders_cash_collected_as_recorded`) already kept owed cash from being collected again.
It did not keep `COD_PENDING` from becoming `REFUND_PENDING`, so this ticket adds the second rule.

## The email

`OrderReturnedEmail` in `notification.api`, with the templates `email/order-returned.txt` and `.html`:

- **Subject:** "We have accepted the return of order PK2612-00042".
- "Your order PK2612-00042 is back with us, and we have accepted its return."
- Paid online: "We have started the refund of ₹29,999, the whole amount, back to the account or card that you paid with. We email you again when it is on its way, and your bank shows it within 7 working days after that."
- In cash: "You paid ₹29,999 in cash on delivery. We pay it back to a UPI ID or bank account of yours within 7 working days, and we will get in touch to ask which one."
- Then the order's lines and "See your order".

The amount online is that of `toGiveBack`, the same that the refund's listener asks for; in cash it is the order's total, the cash that the courier collected.
A refund of an online order is usually processed within minutes, and #145's own email "Your refund ... is on its way" follows then.
The review of every email before launch (#174) reads it again.

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets two fields, and one changes:

- `refundIfReturnedPaise`: what accepting the return would give back now. For an order paid online the sum of `toGiveBack`; for one in cash its total, the cash that is owed. Null while `RETURNED` is not in `allowedMoves`.
- `returned`: for an order whose return was accepted, each line's units back and written off, in the order of the lines. Null before. One more query, only for an order that is `RETURNED`.
- `allowedMoves` names `RETURNED` only for an order paid online, or for one in cash whose cash is recorded (`AdminReturns.mayAccept`), so the page needs no rule of its own.

The order's page in admin (`/admin/orders/<number>`) shows, beside "Decline the return":

- **"Accept the return"** while `allowedMoves` holds `RETURNED` and the order is `RETURN_REQUESTED`.
  Its confirm dialog, "Accept the return of order PK2612-00042?", says to press it once the item is back and checked, why the shopper asked (from `returnAsked`), and that a unit that fails the check is written off and never goes back on sale.
  For each line, a field "Units back on sale", from 0 to the line's quantity, **empty when the dialog opens**, so that the admin types what they found.
  A field "Note for the shop", which the page asks for when fewer units go back than came, and which the shopper never sees.
  The money: "₹29,999 goes back to the shopper, delivery included, to the account or card that paid it." for an order paid online, and "₹29,999 was paid in cash. The shop owes it back, and pays it to the shopper's UPI ID or bank account." for cash.
  That the invoice is taken back by a credit note, that the shopper gets an email, and that it cannot be undone.
  After it, the page reloads its data and says "The return is accepted." in a status region, which a screen reader reads out.
- **"Record the cash first"**: for an order in cash that waits for its return while its cash is not recorded, the line "A return of an order paid in cash is accepted once its cash is recorded." stands beside "Record the cash" (#150), and no "Accept the return".
- **"What came back"**: for each line, "1 back on sale" or "None back on sale, 1 written off", and the note of the move in the history, as #152 shows a parcel that came back.
- **The invoice's line** names the credit note too: "PK/26-27/000123, taken back by CN/26-27/000012" (#152).
- **The payment's line** for a cash order that was returned: "Paid in cash, owed back to the shopper".

A refusal shows its sentence from `explain.ts`; `cash_not_recorded` reads "Record the cash of this order first: a return of an order paid in cash is accepted once its cash is recorded.".
`order_status_changed` and `illegal_transition` load the page again, so the admin sees where the order stands now.
Without JavaScript the button cannot work, and a line says so.

## What the shopper sees

The order's page has the badge "Returned" and "We have it back." already (#136).
An order paid online reads "Paid online. The refund has started." and then "Paid online, and refunded." (#145).
An order paid in cash reads "Paid in cash. We pay it back to you, and get in touch to ask where to send it." until #402 records it paid back.
The credit note is there to download once it is issued (#388).

## Edge cases

| Situation | What happens |
|---|---|
| One key twice, or ten times at once | One move, one record of the check, one credit note, one return of the units, each refund once, one email; every answer the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| "Accept" and "Decline" at the same moment | Exactly one of the two; the other `409 order_status_changed` |
| "Accept" and "Record the cash" at the same moment | The cash is recorded; the accept goes on when the cash went first, and is `409 cash_not_recorded` when it went first itself |
| `from` is not `RETURN_REQUESTED` | `409 illegal_transition`, nothing read |
| The return was declined since the page showed it | `409 order_status_changed` |
| The same key with other units or another note | `400 move_key_reused`; nothing changed |
| Fewer numbers than lines, a number below 0 or above the line's quantity | `400 units_back_invalid` |
| A unit written off without a note | `400 write_off_note_needed` |
| Every unit written off | The reservation comes back with no movement; nothing goes back on sale |
| A cash order whose cash is not recorded | `409 cash_not_recorded`; nothing changed; the page offers "Record the cash" and says why it waits |
| A cash order whose cash is recorded | `RETURNED`, its payment `REFUND_PENDING`; no refund through Razorpay; the email says that the cash is paid back within 7 working days |
| A listener fails, such as when another service is away | The order stays `RETURNED`; the event is handed to the listener again, which does its part once |
| An event comes twice | Each listener does its part once |
| An order paid twice | Only the payment that the order kept goes back by this; the second went back by itself (#144) |
| The order took a coupon | Its use stays used (#162) |
| The shopper deleted the account | Not possible while the return is asked for (#167); after the accept, not while money is owed. No email is written for a deleted account, and the money goes back all the same |
| The credit note comes after 30 November of the next financial year | It is issued and marked late (#157) |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked none that was new: #151's answers hold.
It proposed three things, built with the recommended option, and the choices made while building it are delegated too.
All are written in [decisions.md](../../platform/decisions.md), "Accepting a return (2026-12-28)".

1. **The refund is the whole total, delivery included,** as #152 refunds a parcel that came back, because the owner decided a full refund (#169).
2. **A unit that fails the check is written off and the return is still accepted, with a note why,** as decisions.md said for #401.
3. **A cash order whose cash is not recorded yet cannot be accepted until it is:** `409 cash_not_recorded`, and the page says that the cash must be recorded first.

Settled while building it:

4. **The item and its check are one step, in one dialog,** as for #152.
5. **The dialog's fields start empty:** a return comes back because something is wrong with it, so a default of every unit could put a damaged unit back on sale with one press. #152 starts with every unit, because a parcel that came back undelivered is usually whole.
6. **The record of the check has a table of its own,** `orders.returned_lines`, beside `orders.sent_back_lines`, so that each names one status.
7. **The check of each line is one type for both,** renamed from `SentBackCheck` to `UnitsCheck`.
8. **The reservation has a status of its own, `RETURNED`, and its movements the reason `RETURN`,** so the history of stock tells a return from a parcel that came back undelivered.
9. **The keys of the refund and the email are made from the order,** because an order is returned once at most.
10. **The cash is owed in the move's transaction,** not by a listener, so a returned cash order never stands without its debt.

## What later tickets must do

- **#402 (cash paid back):** move a returned cash order's payment from `REFUND_PENDING` to `REFUNDED` once an admin records that the cash went back; `orders_cash_owed_when_returned` allows both. The shopper's UPI ID or bank account is personal data, for the copy (#166) and the deletion (#167), and the email of #401 promises that the shop gets in touch to ask for it.
- **#403 (replacement):** the choice beside the refund. A replacement is no accept: it sends a new item and keeps the payment, so it needs a move of its own or a step after `RETURNED` that the CA (chartered accountant) answers for its invoice.
- **#158 (the export for the accountant):** the credit notes include those of accepted returns; what was written off stands in `orders.returned_lines`.
- **#174 (the review before launch):** read the email and the dialog.
- **#177 (alarms):** an alarm when one of the four listeners gives up.
- **E20-05 (self-service returns):** the shopper's own request; accepting stays the admin's.

## What is cut

- **Paying the cash back** (#402) and **replacements** (#403).
- **Partial returns,** exchanges for another item, return pickup booking with a courier, and warranty claims.
- **A check per unit,** with a reason for each.
- **Undoing the move.**

## See also (do not follow recursively)

- [issue-151-returns.md](issue-151-returns.md) - a return asked for, and declined
- [issue-152-returned-to-origin.md](issue-152-returned-to-origin.md) - a parcel that came back: the model of this ticket
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md) - the cash of an order
- [issue-157-credit-notes.md](issue-157-credit-notes.md) - credit notes
- [issue-145-refunds.md](issue-145-refunds.md) - refunds, and what a caller does
