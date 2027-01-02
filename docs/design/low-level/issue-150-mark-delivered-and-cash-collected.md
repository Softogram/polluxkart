# E14-05 An admin marks a shipped order delivered, and records the cash of a cash order as collected

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/order/`, `api/shipping/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #150 (E14-05), part of epic #24.
Test plan: [../test/issue-150-mark-delivered-and-cash-collected.md](../test/issue-150-mark-delivered-and-cash-collected.md)

## Words used below

- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Cash on delivery:** the shopper pays the courier in cash at the door. The order's payment status is `COD_PENDING` from the moment it is placed.
- **Courier:** a company that carries the shop's parcels (#148).
- **Remittance:** the courier's transfer to the shop of the cash that it collected at many doors, often some days later.
- **Shipment:** the shop's record that a parcel left with a courier and a tracking number (#149). The shipping service keeps it.
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written.
- **Audit log:** the shop's list of who changed what and when (#165), at `/admin/audit`.
- **Confirm dialog:** the question that a page asks before an action that cannot be undone or that moves money (`ConfirmDialog`).

## What was already decided before this document

- **Shipping is manual at launch, and an admin marks an order delivered by hand;** courier updates come later (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md), "Shipping: manual at launch").
- **The move is in the table already:** `SHIPPED` to `DELIVERED`, by an admin, without a note, with the event `OrderDelivered` (#146).
  An admin who declines a return also moves the order to `DELIVERED`, but that move publishes `OrderReturnDeclined` (#151), so `OrderDelivered` comes once for each order.
- **A cash order's payment status is one of `COD_PENDING`, `COD_COLLECTED`, `REFUND_PENDING` and `REFUNDED`** (`orders_status_fits_payment`, #133). Nothing wrote `COD_COLLECTED` before this ticket.
- **An order has one parcel on its way, and the running shop may not change a shipment** (#149).
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).

## Why

Two facts happen on two different days.
The parcel reaches the shopper, and the courier says so.
Some days later the courier pays the shop the cash that it took at the door.
Each is written once, by an admin, also after a double click, a lost answer, or two admins pressing at the same moment.

The delivery matters later: a return (#151) counts its days from it, and a review (#160) is allowed only after it.
The cash matters to the books: cash recorded twice, recorded for an order paid online, or recorded before the parcel arrived, is money that the shop does not have.

## Delivered

### The request

`POST /api/v1/admin/orders/{number}/delivery`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body names the status that the page showed: `{"from": "SHIPPED"}`.
  Since #455 it also names the day on which the courier delivered it: `{"from": "SHIPPED", "deliveredOn": "2026-12-27"}` ([issue-455-day-of-delivery.md](issue-455-day-of-delivery.md)).
- The answer is `200` with `{"number": "...", "deliveredAt": "..."}`, and since #455 `deliveredOn` too. A repeat with the same key gets the same answer, also after the order moved on.

`AdminDeliveries.deliver` does this, in this order:

1. **The status.** Any `from` but `SHIPPED` is `409 illegal_transition`, before anything is read.
   The other move to `DELIVERED`, from `RETURN_REQUESTED`, is a declined return with a note, and belongs to #151.
2. **The order.** No such number is `404 order_not_found`.
3. **The move.** `OrderStates.move` from `SHIPPED` to `DELIVERED`, by the admin, with the key.
   It holds the order's row until the move is written, so another move of the same order waits for it and then sees what it did.
   `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move, and nothing changed then.

**The moment of the delivery is the moment of the move:** the shop's clock when the admin pressed "Mark as delivered" (a delegated choice, below).
It is `deliveredAt` in the answer, the moment of the history's row, and the `at` of `OrderDelivered`.
**Since #455 the day of the delivery is the one that the admin gives,** from the day the parcel left to today in India, and the return counts from it; the moment of the press stays in the history beside it ([issue-455-day-of-delivery.md](issue-455-day-of-delivery.md)).

So two presses at once with one key make one move, and both get the same answer; ten keys at once make one move, and nine get `409 order_status_changed`.

### What follows the move

Two listeners of `OrderDelivered`, in `DeliveredOrders`, each with no transaction open:

| Listener | Does | A repeat |
|---|---|---|
| `order.parcel_delivered` | `ShippingApi.markDelivered(order, at)`, with the move's moment | A delivered parcel stays as it was, and the answer is the same |
| `order.order_delivered_email` | One email to the shopper, keyed `order.order_delivered/<order id>` | The outbox keeps the key once |

**The move comes first, and the parcel follows it,** because the move is what decides.
If the parcel were marked first, and another admin's "back to the shop" (#152) won the move a moment later, the parcel would say delivered for an order that came back.
A listener that fails is not lost: its event stays open and is handed to it again, and the alarm of #177 sees one that gave up.

### The parcel

`shipping.shipments` gets the column `delivered_at`, and its status `DELIVERED`:

| Rule | Says |
|---|---|
| `shipments_status_known` | `IN_TRANSIT` or `DELIVERED` |
| `shipments_delivered_when` | A parcel has a moment of delivery exactly when it is `DELIVERED` |
| `shipments_only_move_on` | A parcel changes only once, from `IN_TRANSIT` to `DELIVERED`, and nothing else of it changes |

The running shop (`pk_app`) may change only those two columns, and the trigger allows only that one change.

`ShippingApi.markDelivered(order, at)` marks the order's parcel that is on its way as delivered at that moment, and answers with it.
A repeat finds it delivered already, changes nothing, and answers with it as it is.
An order without any parcel is an `IllegalStateException`: only a mistake in the caller sends one, because an order is shipped only after its parcel is recorded (#149).

`Shipment` gets `deliveredAt`, null while the parcel is on its way.
The shopper's copy of their data (#166) shows it in its part `shipments`.

### The email

`OrderDeliveredEmail` in `notification.api`, with the templates `email/order-delivered.txt` and `.html`:

- **Subject:** "Your order PK2612-00042 was delivered".
- "Your order PK2612-00042 was delivered on 27 December 2026, 3:30 PM.", the moment in India.
- The order's lines, as every email of an order shows them, and "See your order".

It invites no review, because reviews come with #160 and #161, and it offers no return, because returns come with #151, which adds its sentence.
The review of every email before launch (#174) reads it again.

## Cash collected

### The request

`POST /api/v1/admin/orders/{number}/cash-collection`, for an admin with the code, with the header `Idempotency-Key` and no body.
The answer is `200` with `{"number": "...", "collectedAt": "..."}`. A repeat with the same key gets the same answer.

`CashCollections.record` does this:

1. **The order.** No such number is `404 order_not_found`.
2. **Under the order's lock,** in one transaction: it holds the order's row with `FOR UPDATE`, the same lock as every move, so a move and a collection of one order take turns.
   1. **The key.** A collection that this key wrote before: of this order, the first answer; of another order, `400 cash_key_reused`.
   2. **Paid online:** `409 not_paid_in_cash`.
   3. **Recorded already, with another key:** `409 cash_collected_already`.
   4. **Not at the shopper yet:** an order that is not `DELIVERED`, `RETURN_REQUESTED` or `RETURNED` is `409 order_not_delivered`. These three are the statuses of an order that reached its shopper; one sent back by the courier (`RTO`) never did.
   5. **The record.** It writes the collection, with the key, the admin and the moment, sets the payment status from `COD_PENDING` to `COD_COLLECTED`, and publishes the audit entry `ORDER_CASH_COLLECTED`, whose change is the field `ORDER_PAYMENT_STATUS`.

Nothing changed after a refusal.
So two admins who press at the same moment record the cash once: one gets `200`, the other `409 cash_collected_already`, and the page shows who recorded it.
A delivery and a collection of the same order at the same moment take turns on the lock: the collection that comes first finds the order shipped and is refused, the one that comes second records the cash.

No event is published: nothing listens yet. The accountant's export (#158) can read the collections themselves.

### The database

| Rule | Says |
|---|---|
| `orders.cash_collections` | One row for each order (its primary key), with a key that no other row has (`cash_collections_key_once`), the admin and the moment. The running shop may add a row and read them, and never changes or deletes one |
| `cash_collections_of_delivered_cash_orders` | A row is written only for an order paid in cash, whose cash is `COD_PENDING`, that reached its shopper |
| `orders_cash_collected_as_recorded` | An order's payment status becomes `COD_COLLECTED` only from `COD_PENDING`, and only with its row; once collected, it goes only on to `REFUND_PENDING` or `REFUNDED`, which a return's refund (#151) may need |

`CollectedCash` in `orders/internal/persistence` holds the order's row and reads and writes the collections.
`OrderBook.markCashCollected` is the sixth statement of the shop's code that changes an order, and the fifth that sets only its payment status (`OneWayToMoveAnOrderTest`).

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets two fields:

- `mayRecordCash`: true exactly when the cash of the order may be recorded now: paid in cash, `COD_PENDING`, and at its shopper. `CashCollection.mayRecord` is the one rule, for the answer and the request alike.
- `cashCollection`: who recorded the cash and when. Null until then.

Reading the order asks the database once more only for an order paid in cash that reached its shopper.

The order's page in admin (`/admin/orders/<number>`) shows, beside "Cancel this order" and the buttons of #149:

- **"Mark as delivered"** while `allowedMoves` holds `DELIVERED` and the order is `SHIPPED`.
  Its confirm dialog, "Mark order PK2612-00042 as delivered?", says to do it once the courier says that the parcel reached the shopper, that the shopper gets an email, and that it cannot be undone.
  For an order in cash it also says that the courier collects the amount at the door, and to record it here once the courier pays it to the shop.
  After it, the page reloads its data and says "The order is delivered." in a status region, which a screen reader reads out.
- **"Record the cash"** while `mayRecordCash` is true.
  Its confirm dialog, "Record the cash of order PK2612-00042?", names the amount, says to do it once the courier has paid it to the shop, and that it cannot be undone.
  After it, the page says "The cash is recorded."
- **The payment's line:** for a cash order at its shopper and not recorded, "Cash on Delivery, ₹29,999 to come from the courier"; once recorded, "Cash on Delivery, collected", and under it who recorded it and when.
- **"The parcel"** says "Delivered by Delhivery, tracking number 1234567890." once the order reached its shopper.
  The words follow the order's status, not the parcel's, so they never disagree with the badge, also in the moment before the parcel's listener ran.

A refusal shows its sentence from `explain.ts`.
`order_status_changed` and `illegal_transition` load the page again after "Mark as delivered", and `cash_collected_already`, `order_not_delivered` and `not_paid_in_cash` after "Record the cash", so the admin sees where the order stands now.
Without JavaScript the buttons cannot work, and a line says so.

The history of changes (audit log) has the move's entry `ORDER_STATUS_CHANGED`, and the collection's `ORDER_CASH_COLLECTED`, with the payment status from `COD_PENDING` to `COD_COLLECTED`.

## What the shopper sees

The order's page has the badge "Delivered" and "It was delivered." already (#136), and its history says "Delivered on ...".
"The parcel" says "Delivered by Delhivery, tracking number 1234567890.", as for an admin.
A cash order reads "Paid in cash on delivery." from the delivery on: the shopper paid at the door, and when the courier pays the shop is the shop's own matter.

## Edge cases

| Situation | What happens |
|---|---|
| "Mark as delivered" with one key twice, or ten times at once | One move, one parcel marked, one email; every answer the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| `from` is not `SHIPPED`, also `RETURN_REQUESTED` | `409 illegal_transition`, nothing read |
| The order is `RTO` or delivered already since the page showed it shipped | `409 order_status_changed` |
| The parcel's listener or the email fails | The order stays `DELIVERED`; the event is handed to the listener again, which marks the parcel once and writes one email |
| `OrderDelivered` comes twice | The parcel stays as the first marked it; one email |
| "Record the cash" with one key twice, or ten times at once | One collection; every answer the first one |
| Ten keys at once | One collection; nine `409 cash_collected_already` |
| An order paid online | `409 not_paid_in_cash`, also once it is delivered |
| A cash order that is confirmed, packed, shipped, sent back or cancelled | `409 order_not_delivered` |
| A key that recorded the cash of another order | `400 cash_key_reused` |
| A delivery and a collection at the same moment | They take turns on the order's lock: the cash is recorded only once the order is delivered |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked four questions.
Two touch money, so they were asked on #150 on 2026-12-25 with the recommended option, which is built; nobody waits for the answer.
All four are written in [decisions.md](../../platform/decisions.md), "Delivered and cash collected (2026-12-25)".

1. **The delivery's date?** The moment that the admin presses "Mark as delivered", from the shop's clock. A date typed in from the courier's website is a wish for later; Shiprocket (E20-02) will bring the courier's own time. A return counts its days from this moment. **Superseded on 2026-12-30** by the owner's answer on #423, new part 4: the admin types the day of delivery, and the 7 days of a return count from it (#455).
2. **When is cash "collected"? (asked)** When the courier pays it to the shop, recorded by an admin as its own step after the delivery. Also possible: at the door, with the delivery, which puts money into the books that the courier still holds.
3. **Does the admin type the amount? (asked)** No. The amount is the order's total, which the courier collected at the door; a shortfall is the shop's matter with its courier, and matching remittances against orders is a wish for a later ticket.
4. **The delivered email?** It says that the order arrived, and invites no review yet.

Settled while building it, also delegated:

5. **The move comes first, and the parcel is marked by a listener,** so the move decides and the parcel follows the one that won.
6. **Another key after the cash is recorded is `409 cash_collected_already`,** not the first answer: a second admin learns that somebody else recorded it, and the page shows who.
7. **Cash may be recorded for an order that reached its shopper, also once a return was asked for or accepted,** because the courier took the cash at the door either way.
8. **The shopper's page says "Paid in cash on delivery." from the delivery on,** not only once the cash is recorded.

## What later tickets must do

- **#151 (returns):** count the return window from the move to `DELIVERED` (`OrderDelivered.at`, or the history's row). A return's refund of a cash order needs its cash recorded first: `orders_cash_collected_as_recorded` allows `COD_COLLECTED` to go on to `REFUND_PENDING` and `REFUNDED`. The delivered email gets the sentence about returns.
- **#152 (back to the shop):** `shipments_only_move_on` gets the change from `IN_TRANSIT` to a status of its own, such as `RETURNED`. A cash order sent back has no cash to record, which `order_not_delivered` says already.
- **#158 (the export for the accountant):** the collections of `orders.cash_collections`, with their moments.
- **#160, #161 (reviews):** a third listener of `OrderDelivered`.
- **#174 (the review before launch):** read the delivered email and both dialogs.
- **#177 (alarms):** an alarm when `order.parcel_delivered` or `order.order_delivered_email` gives up.
- **E20-02 (Shiprocket):** a courier's update makes the same move, by the shop (`SYSTEM`) with the courier's moment, which the table of moves must then allow.
- **Later, if wanted:** the amount that the courier paid and a shortfall, matching remittances, and a tile of delivered cash orders whose cash has not come (the list already filters `status=DELIVERED&paymentStatus=COD_PENDING`).

## What is cut

- **A date of delivery typed by the admin,** and courier updates (E20-02).
- **The amount of cash, shortfalls and remittances.**
- **Undoing a delivery or a collection.**
- **Returns** (#151), **parcels that came back** (#152) and **reviews** (#160, #161).

## See also (do not follow recursively)

- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md) - shipping, the parcel and its email
- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - the moves and `OrderStates.move`
- [issue-153-admin-cancels-with-refund.md](issue-153-admin-cancels-with-refund.md) - a move with a dialog, a key and a refusal
- [issue-134-cash-on-delivery.md](issue-134-cash-on-delivery.md) - cash on delivery at checkout
