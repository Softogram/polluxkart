# E14-07 A parcel that comes back to the shop undelivered (RTO, return to origin)

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-27), in `api/order/`, `api/inventory/`, `api/shipping/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #152 (E14-07), part of epic #24.
Test plan: [../test/issue-152-returned-to-origin.md](../test/issue-152-returned-to-origin.md)

## Words used below

- **RTO (return to origin):** the courier could not deliver a parcel, and brought it back to the shop.
- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Reservation:** the units of stock that an order holds (#123). It is `CONSUMED` once its parcel left the shop (#149).
- **Stock movement:** one change of a stock number, a row that is never changed or deleted (#119). `RTO` is its reason for units that came back undelivered.
- **The check:** what an admin does with the parcel that came back: open it and look whether each unit can be sold again.
- **Written off:** a unit that failed the check. It never goes back on sale.
- **Credit note:** the GST paper that takes an issued invoice back (#157).
- **Refund:** money that the shop sends back for a payment that Razorpay took, once and never more than was taken (#145).
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written. A **deferred** one runs when the transaction ends.
- **Confirm dialog:** the question that a page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).

## What was already decided before this document

- **Shipping is manual at launch, and an admin records by hand what became of a parcel** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md), "Shipping: manual at launch").
- **The move is in the table already:** `SHIPPED` to `RTO`, by an admin, without a note required, with the event `OrderSentBack` (#146). `RTO` is an end: no move leads out of it.
- **A refund of an online payment starts within 2 working days** of the order coming back (owner decision, 2026-12-22, on #169).
- **A caller of refunds moves the order first, and then, in a listener with no transaction open, asks for a refund of each captured attempt** with a key of its own (#145). `REFUND_PENDING` comes to an order paid online that is `CANCELLED`, `RTO` or `RETURNED`.
- **A credit note takes the whole invoice back,** asked for outside a transaction with `InvoiceApi.issueCreditNote(order, SENT_BACK)`, and a repeat gives the same one (#157).
- **A parcel changes once, and never after it was delivered** (#150). A cash order that is not at its shopper has no cash to record (`order_not_delivered`, #150).
- **RTO keeps a coupon's use** (#162): only a cancel gives it back.
- **A second payment of an order that was paid already goes back by itself** (#144), so whoever refunds the order leaves it out (`CancelledOrders.toGiveBack`).
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).

## Why

A courier sometimes cannot deliver: nobody is at home, the address is wrong, or the shopper refuses the parcel.
The parcel then comes back to the shop, and five things must follow, each exactly once:
the parcel's record says that it came back, the invoice is taken back by a credit note, the units that can be sold go back on sale, a shopper who paid online gets all the money back, and the shopper is told.
A double click, a lost answer, a restart of the server, or two admins pressing at the same moment must not do any of them twice, and must not lose one.

## The request

`POST /api/v1/admin/orders/{number}/return-to-origin`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body names the status that the page showed, the units of each line that passed the check, and a note:
  `{"from": "SHIPPED", "unitsBack": [1, 0], "note": "The second box was crushed."}`.
  `unitsBack` has one number for each line of the order, in the order in which the order lists its lines.
- The answer is `200` with `{"number": "...", "sentBackAt": "..."}`. A repeat with the same key gets the same answer, also after the order moved on.

`AdminSentBack.record` does this, in this order:

1. **The status.** Any `from` but `SHIPPED` is `409 illegal_transition`, before anything is read.
2. **The order.** No such number is `404 order_not_found`.
3. **The check.** `unitsBack` must have one number for each line, each from 0 to the line's quantity: otherwise `400 units_back_invalid`. When a unit is written off, the note must say why: otherwise `400 write_off_note_needed`. A note of spaces is none. The lines of an order never change, so this is read without a lock.
4. **In one transaction:**
   1. **The move.** `OrderStates.move` from `SHIPPED` to `RTO`, by the admin, with the note and the key. It holds the order's row until the transaction ends, so another move of the same order waits, and then sees what this one did. `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move or with another note, and nothing changed then.
   2. **What passed the check.** For a new move, one row of `orders.sent_back_lines` for each line, with its units back. For a repeat of the key, the rows that the first press wrote: when they say other units, `400 move_key_reused`, and nothing changed.

So two presses at once with one key make one move, and both get the same answer; ten keys at once make one move, and nine get `409 order_status_changed`.
"Mark as delivered" and "came back" at the same moment ask for the same row: exactly one wins, and the other gets `409 order_status_changed`.

## What follows the move

Five listeners of `OrderSentBack`, in `SentBackOrders`, each with no transaction open, each safe to repeat:

| Listener | Does | A repeat |
|---|---|---|
| `order.parcel_sent_back` | `ShippingApi.markSentBack(order, at)`, with the move's moment | A parcel that came back stays as it was |
| `order.credit_sent_back_order` | `InvoiceApi.issueCreditNote(order, SENT_BACK)` | The same credit note |
| `order.restock_sent_back_order` | `InventoryApi.sendBack(reservation, units)`, the units of each version that passed the check | A reservation that came back changes nothing |
| `order.refund_sent_back_order` | For each attempt of `toGiveBack`, `PaymentApi.refund` of its whole amount, with the reason `SENT_BACK` and the key `keyOf(order, attempt)` | The same key gets the same refund, and Razorpay is asked once |
| `order.order_sent_back_email` | One email to the shopper, keyed `order.order_sent_back/<order id>`; none for a shopper who deleted the account since (#167), whose money goes back all the same | The outbox keeps the key once |

**The move comes first, and everything else follows it,** because the move is what decides between "came back" and "delivered".
A listener that fails is not lost: its event stays open and is handed to it again, and the alarm of #177 sees one that gave up.
No listener waits for another: the credit note, the stock, the refund and the email are independent.

**The refund's key** is made from the order and the attempt, not from the move: an order moves to `RTO` once at most, because `RTO` is an end.
The refund is the attempt's whole amount, which is the order's total, the delivery fee included.
A cash order has nothing to refund: `PaymentApi.taken` names no attempt of it.

## The units that come back

**Built in inventory:** `InventoryApi.sendBack(ReservationId, List<UnitsBack>)`, with `UnitsBack(SkuId, units)` for each version of the reservation.

- Allowed for a `CONSUMED` reservation, whose units left the shop with the parcel.
- It holds the reservation's row first, and the stock rows after it in the order that PostgreSQL sorts their ids, as every move of a reservation does.
- It moves the reservation from `CONSUMED` to the new status `SENT_BACK`, and writes one stock movement `RTO` for each version with at least one unit back: `on_hand` grows by those units, and `reserved` stays.
- A version whose units all failed the check gets no movement: its units left the shop's count when the parcel was shipped, and never come back to it.
- A repeat finds the reservation `SENT_BACK`, writes nothing, and answers `DONE`. A reservation that is not consumed answers `NOT_ALLOWED` with its status, and changes nothing.
- A list that does not name each version of the reservation once, or names more units than it holds, is an `IllegalArgumentException`: only a mistake in the caller sends one.

The database holds the same rules as a second door:

| Rule | Says |
|---|---|
| `stock_reservations_one_way` | A reservation moves from `CONSUMED` to `SENT_BACK` too, and nowhere from `SENT_BACK` |
| `stock_movements_back_as_sent` | A movement `RTO` belongs to an order whose reservation is `SENT_BACK`, and all of an order's `RTO` units of a version stay within the units that its reservation held of it |

So no unit comes back twice, and no more units come back than left.

**Why no movement of its own for a write-off:** a movement must change a number, and a unit that failed the check changes none: it is not counted on hand since the parcel left.
Putting it back and writing it off at once would be two movements that cancel out, and the second could raise a false "low stock" alarm (#120).
What was written off stands on the order's record of the check, with the admin's note, and the page of the order shows it.

## The record of the check

`orders.sent_back_lines`: one row for each line of an order that came back, with its units back. The units written off are the line's quantity less them.

| Rule | Says |
|---|---|
| Primary key `(order_id, position)`, and a foreign key to the order's line | One row for each line of the order, never one of a line that the order does not have |
| `sent_back_lines_of_an_order_back` | A row is written only for an order that is `RTO` |
| `sent_back_lines_within_the_line` | Units back are from 0 to the line's quantity |
| `order_status_history_sent_back_checked` | Deferred, when the transaction ends: a move to `RTO` has a row for every line of its order, and a note when any unit is written off |

The running shop (`pk_app`) may add rows and read them, and never changes or deletes one.
`SentBackLines` in `order/internal/persistence` writes and reads them.

## The parcel

`shipping.shipments` gets the status `SENT_BACK` and the column `sent_back_at`:

| Rule | Says |
|---|---|
| `shipments_status_known` | `IN_TRANSIT`, `DELIVERED` or `SENT_BACK` |
| `shipments_sent_back_when` | A parcel has a moment of coming back exactly when it is `SENT_BACK` |
| `shipments_only_move_on` | A parcel changes once, from `IN_TRANSIT` to `DELIVERED` or to `SENT_BACK`, with its moment, and nothing else of it changes. A delivered parcel never comes back, and one that came back is never delivered |

The running shop may write only `status`, `delivered_at` and `sent_back_at`.
`ShippingApi.markSentBack(order, at)` marks the order's parcel on its way as come back at that moment, and answers with it; a repeat changes nothing.
An order without a parcel, or whose parcel was delivered, is an `IllegalStateException`: only a mistake sends one.
`Shipment` gets `sentBackAt`, and the shopper's copy of their data (#166) shows it in its part `shipments`.

## The email

`OrderSentBackEmail` in `notification.api`, with the templates `email/order-sent-back.txt` and `.html`:

- **Subject:** "Your order PK2612-00042 came back to us".
- "The courier could not deliver your order PK2612-00042, and brought it back to us."
- Paid online: "We are refunding ₹29,999, the whole amount, to the card, account or UPI ID that you paid with. Banks usually show it within 5 to 7 working days."
- In cash: "It was to be paid in cash on delivery, so there is nothing to pay."
- "If you still want it, please place a new order." Then the order's lines and "See your order".

The amount is that of `toGiveBack`, the same that the refund's listener asks for.
A refund of an online order is usually processed within minutes, and #145's own email "Your refund ... is on its way" follows then.
The review of every email before launch (#174) reads it again.

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets three fields:

- `refundIfSentBackPaise`: what recording the parcel as come back would give back now, the sum of `toGiveBack`. `0` for an order in cash, and null while `RTO` is not in `allowedMoves`. Cancel and come back are never both allowed, so reading the order asks payment at most once for either.
- `sentBack`: for an order that came back, each line's units back and written off, in the order of the lines. Null before. One more query, only for an order that is `RTO`.
- `creditNoteNumber`: such as `CN/26-27/000012`, once a credit note took the invoice back. invoice is asked only for an order that is `RTO` or `RETURNED`.

The order's page in admin (`/admin/orders/<number>`) shows, beside "Mark as delivered":

- **"Record as come back"** while `allowedMoves` holds `RTO` and the order is `SHIPPED`.
  Its confirm dialog, "Did the parcel of order PK2612-00042 come back?", says to press it once the courier has brought the parcel back undelivered, and to check every unit first.
  For each line, a field "Units back on sale", from 0 to the line's quantity, filled with the whole quantity when the dialog opens.
  A field "Note for the shop", which the page asks for when fewer units go back than came, and which the shopper never sees.
  The money: "₹29,999 goes back to the shopper, delivery included, to the account or card that paid it." for an order paid online, and "It was to be paid in cash on delivery, so nothing goes back." for cash.
  That the invoice is taken back by a credit note, that the shopper gets an email, and that it cannot be undone.
  After it, the page reloads its data and says "The parcel is recorded as come back." in a status region, which a screen reader reads out.
- **"The parcel"** says "Came back with Delhivery, tracking number 1234567890." once the order is `RTO`. The words follow the order's status, as #150's do.
- **"What came back"**: for each line, "2 back on sale" or "1 back on sale, 1 written off", and the note of the move in the history.
- **The invoice's line** names the credit note too: "PK/26-27/000123, taken back by CN/26-27/000012".
- **The payment's line** for a cash order that came back: "Cash on Delivery, nothing to collect: the parcel came back."

A refusal shows its sentence from `explain.ts`.
`order_status_changed` and `illegal_transition` load the page again, so the admin sees where the order stands now.
Without JavaScript the button cannot work, and a line says so.

## What the shopper sees

The order's page has the badge "Back with us" and "The courier could not deliver it and brought it back to us." already (#136).
"The parcel" says "Came back with Delhivery, tracking number 1234567890.", as for an admin.
A cash order reads "Cash on Delivery: nothing to pay, the parcel came back."
An order paid online reads "Paid online. The refund has started." and then "Paid online, and refunded." (#145).
The credit note is there to download once it is issued (#388).

## Edge cases

| Situation | What happens |
|---|---|
| One key twice, or ten times at once | One move, one parcel marked, one credit note, one return of the units, each refund once, one email; every answer the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| "Came back" and "Mark as delivered" at the same moment | Exactly one of the two; the other `409 order_status_changed` |
| `from` is not `SHIPPED` | `409 illegal_transition`, nothing read |
| The order is delivered already since the page showed it shipped | `409 order_status_changed` |
| The same key with other units or another note | `400 move_key_reused`; nothing changed |
| Fewer numbers than lines, a number below 0 or above the line's quantity | `400 units_back_invalid` |
| A unit written off without a note | `400 write_off_note_needed` |
| Every unit written off | The reservation comes back with no movement; nothing goes back on sale |
| A listener fails, such as when another service is away | The order stays `RTO`; the event is handed to the listener again, which does its part once |
| An event comes twice | Each listener does its part once |
| An order paid twice | Only the payment that the order kept goes back by this; the second went back by itself (#144) |
| A cash order | No refund; its payment stays `COD_PENDING`, and its cash can never be recorded; the shopper's count of open cash orders goes down |
| The order took a coupon | Its use stays used (#162) |
| The credit note comes after 30 November of the next financial year | It is issued and marked late (#157) |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked five questions.
Three touch money, consumer law or what the shop is, so they were asked on #152 on 2026-12-27 with the recommended option, which is built; nobody waits for the answer.
All five are written in [decisions.md](../../platform/decisions.md), "A parcel that comes back (2026-12-27)".

1. **Refund at once? (asked)** Yes: a prepaid order is refunded in full as soon as an admin records the parcel back, with the same refund as a cancel. Also possible: a second step after an admin spoke to the courier and the shopper, which can be forgotten while the shop holds the money.
2. **The delivery fee, and the courier's cost of the way back? (asked)** The delivery fee goes back too, because the refund is the whole total, and the shop charges nothing for the way back. Also possible: a fee for a failed delivery, which would have to be shown before the order is placed.
3. **Reship? (asked)** No reshipping at launch: the shopper orders again. Also possible: sending the same order again, which needs a second invoice for one order.
4. **A parcel that fails the check?** The admin says, for each line, how many units go back on sale; the others are written off, with a note why, and never go back on sale.
5. **The email?** As above. The review of #174 reads it before launch.

Settled while building it, also delegated:

6. **One step for the parcel and its check,** in one dialog, rather than "came back" now and "checked" later: the parcel is opened when it arrives, and a second step could be forgotten while the units wait off sale.
7. **The units are counted per line of the order,** not per unit with a reason for each: a parcel holds at most a few units, and the note says what happened.
8. **A write-off writes no stock movement,** for the reasons in "The units that come back" above.
9. **The note of the check is the note of the move,** so the history shows it and a repeat with another note is refused, as for every move.
10. **The refund's key is made from the order and the attempt,** because an order comes back once at most.

## What later tickets must do

- **#151 (returns):** take the same shape for units that a shopper returned: a status of a reservation beside `SENT_BACK`, a movement `RETURN`, the same check of each line, and a credit note with `RETURNED`.
- **#158 (the export for the accountant):** the credit notes include those of parcels that came back; what was written off stands in `orders.sent_back_lines`.
- **#174 (the review before launch):** read the email and the dialog.
- **#177 (alarms):** an alarm when one of the five listeners gives up.
- **E12-05, if wanted:** limiting cash on delivery for a shopper whose parcels come back often can count the orders that are `RTO`.
- **E20-02 (Shiprocket):** a courier's update that a parcel is on its way back is not the move; the move is still the admin's, after the check.

## What is cut

- **Reshipping** the same order, and a fee for a failed delivery.
- **A check per unit,** with a reason for each.
- **Undoing the move.**
- **Returns** (#151) and **courier updates** (E20-02).

## See also (do not follow recursively)

- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md) - a move with listeners after it, and the parcel's one change
- [issue-153-admin-cancels-with-refund.md](issue-153-admin-cancels-with-refund.md) - a move by an admin, its refund and its stock
- [issue-157-credit-notes.md](issue-157-credit-notes.md) - credit notes
- [issue-145-refunds.md](issue-145-refunds.md) - refunds, and what a caller does
- [issue-123-stock-reservations.md](issue-123-stock-reservations.md) - reservations and their moves
