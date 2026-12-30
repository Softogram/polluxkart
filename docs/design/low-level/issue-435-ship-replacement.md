# E14-14 Shipping and delivering a replacement

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-30), in `api/order/`, `api/shipping/`, `api/invoice/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #435 (E14-14), part of epic #24.
Test plan: [../test/issue-435-ship-replacement.md](../test/issue-435-ship-replacement.md)

## Words used below

- **Replacement:** the same item sent again at no charge, in place of a refund, after a return was accepted (#403).
- **Delivery challan:** the paper that goes with goods that leave the shop without being sold, here the replacement (#434). "Challan" for short.
- **Reservation:** units held in inventory for one order, so nobody else can buy them. It is *committed* while it holds them with no end, and *consumed* once they left the shop.
- **Ship request:** the row that an admin's press writes first, under the order's lock, before anything that cannot be taken back (#149).
- **Idempotency key:** a random id that the admin's page sends with each press, so a second press after a lost answer is the same press, not a new one.
- **Listener:** code that runs after a change is saved, once for each event, and runs again until it succeeds.
- **Second door:** a rule that the database keeps too, so a mistake in the code cannot break it.

## What was already decided before this document

- [issue-403-replacement.md](issue-403-replacement.md): accepting the return with a replacement moves the order to `REPLACEMENT_DUE`, holds every unit of every line with a reservation of its own (`orders.replacements.reservation_id`), and charges nothing, refunds nothing and issues no new invoice.
- [issue-434-delivery-challan.md](issue-434-delivery-challan.md): `InvoiceApi.issueChallan(order)` issues the one challan of the order's invoice, safe to repeat, and must be called outside a transaction.
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md): how a sale ships, which this copies step by step.
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md): how an admin marks a parcel delivered.
- The owner's go-ahead for this work, 2026-12-20: "yes merge all of them and continue on next task with rules for sessions".

## Why

A replacement that is held in stock helps nobody until it leaves.
The goods must leave with a challan, the units must leave the stock once, and the order must say where it stands, also when two admins press at once or an answer is lost.

## The two new statuses

| Status | Means | Badge word | Under way (#167) |
|---|---|---|---|
| `REPLACEMENT_SHIPPED` | The replacement left with a courier | Replacement shipped | Yes: its shopper waits for a parcel |
| `REPLACED` | The replacement was delivered | Replaced | No: the order is finished |

Two moves join the table of moves (`Transitions` and its copy `orders.status_moves`), both by an admin, with no note:

- `REPLACEMENT_DUE` to `REPLACEMENT_SHIPPED`, which publishes `OrderReplacementShipped`.
- `REPLACEMENT_SHIPPED` to `REPLACED`, which publishes `OrderReplaced`.

`REPLACED` is the end.
Nothing cancels a replacement, and no return of a replacement is asked for: both are cut (see "What is cut").

## Shipping the replacement

`POST /api/v1/admin/orders/{number}/replacement-shipment`, with an `Idempotency-Key`, and a body of the status that the page showed, the courier and the tracking number, as for a sale.
`AdminReplacementShipping.ship` takes these steps, as `AdminShipping` does for a sale:

1. A status that is not `REPLACEMENT_DUE` is refused with `illegal_transition` before anything is read.
2. A number that no order has is refused with `order_not_found`.
3. When the order has no replacement ship request yet, it begins one:
   - `ShippingApi.checkParcel`: the courier is offered and the tracking number is one.
   - `InvoiceApi.requireChallanIssuable(order)`, new: the challan could be issued now. So `invoice_not_found`, `invoice_taken_back`, `invoice_settings_incomplete` and `invoice_numbers_used_up` are answered while the order can still wait, as for a sale's invoice.
   - The replacement's units are made sure of (next section), which may hold them again.
   - Under the order's lock, in one short transaction: the request of another press if one was written meanwhile, else `order_status_changed` when the order moved since the page, else the request is written.
4. The same parcel finishes the shipping, whatever the key. The same key with another parcel is `move_key_reused`, another parcel while the order is at `REPLACEMENT_DUE` is `order_being_shipped`, and another once it moved on is `order_status_changed`.
5. Then, with no transaction open, each step safe to repeat:
   - `InvoiceApi.issueChallan(order)`.
   - The sale's parcel is marked delivered at the moment of the order's move to `DELIVERED`, if its listener has not done it yet (see "Two parcels of one order").
   - `ShippingApi.record` of the replacement's parcel, with the request's key.
   - `InventoryApi.consume` of the reservation that the request names. One that is not consumed after it logs `replacement_stock_not_consumed` and fails, as for a sale.
   - The move `REPLACEMENT_DUE` to `REPLACEMENT_SHIPPED`, by the admin of the request, with the request's key.

The answer names the move's moment, the challan's number and the parcel.
A failure after the request leaves an order whose "Finish shipping" sends the same parcel again.
The challan is issued after the request, so no challan exists for goods that never left: once the request stands, the order moves only to `REPLACEMENT_SHIPPED`.

## The replacement's units

The replacement's reservation was held for 30 minutes at the accept press, and its listener `order.hold_replacement_stock` commits it.
A listener that comes more than 45 minutes late finds it given back by the sweeper, and logs `replacement_lost_its_stock` (#403).
The ship step answers that case before it writes its request:

- It commits the reservation itself. A committed one stays committed, so this changes nothing in the usual case.
- When the reservation was given back, it holds every unit of every line again, with a key made from the order and the reservation that was given back. Two presses at once use the same key, so they share the one new reservation. It commits the new one at once.
- When too few units are free, it refuses with `replacement_out_of_stock` and writes nothing. The admin can press again once stock arrives.
- When the new reservation was itself given back, because an earlier press stopped between holding and committing more than 45 minutes ago, the step holds again with a key made from that one, at most three times.

The request names the reservation that the shipping consumes: the first one, or the one held again.
`orders.replacements` stays as it was accepted.

## Two parcels of one order

The order now has two parcels in `shipping.shipments`, the sale's and the replacement's, each with the key of its own ship request.
`shipments_one_active_for_an_order` allows the second only once the first is no longer `IN_TRANSIT`, which is why the ship step marks the sale's parcel delivered first.

`ShippingApi.markDelivered(order, at)` marked whichever parcel of the order was on its way.
A late repeat of the sale's listener could then mark the replacement's parcel delivered at the sale's moment.
So it becomes **`markDelivered(order, key, at)`**, which marks only the parcel recorded with that key.
The sale's listener `order.parcel_delivered` names the key of the sale's ship request, and the replacement's listener names its own.

Everything that shows one parcel of an order picks the one it means by its place, as `Parcels` does:

- Shipping gives an order's parcels oldest first.
- The sale's parcel is the first, on both order pages, in the sale's email, and in the admin's answer.
- The replacement's parcel is the second, shown after it.
- This holds because the replacement ships only once the sale's parcel was delivered, and no order has a third parcel: a replacement of a replacement is cut.
The keys are for writing, so that a late listener marks the right parcel; the place is for reading, so that a page needs no key to show one.

`markSentBack` stays as it is: an order that came back undelivered is at `RTO`, which no replacement follows.

## Delivering the replacement

`POST /api/v1/admin/orders/{number}/replacement-delivery`, with an `Idempotency-Key` and the status that the page showed.
`AdminDeliveries.deliverReplacement` refuses a status that is not `REPLACEMENT_SHIPPED` with `illegal_transition`, finds the order, and moves it to `REPLACED`, as #150 marks a sale delivered.
What follows the move are listeners of `OrderReplaced`, each once for each order:

- `order.replacement_parcel_delivered`: the replacement's parcel is marked delivered at the move's moment, by its key.
- `order.replaced_email`: one email, key `order.replaced/<order id>`.

No cash is collected: a cash order's cash was collected before its return was accepted (`orders_cash_collected_when_replacing`), and the replacement costs nothing.

## Emails

- **Replacement shipped** (`order.replacement_shipped/<order id>`): the courier, the tracking number, the link to follow the parcel when the courier has one, and the challan's number, which the shopper downloads on the order's page. Nothing is to be paid.
- **Replacement delivered** (`order.replaced/<order id>`): the moment of the delivery.

Both name the order, as every order email does, and a shopper who deleted their account since is told nothing (#167).

## What is kept

A new table, `orders.replacement_ship_requests`, one row for each order at most:

| Column | What |
|---|---|
| `order_id` | The order, and the primary key. It references `orders.replacements`, so only a replaced order has one |
| `request_key` | The key of the press that wrote it, unique, which the move to `REPLACEMENT_SHIPPED` carries too |
| `courier_id`, `tracking_number` | The parcel, as shipping tidied it |
| `reservation_id` | The reservation that the shipping consumes |
| `asked_by`, `asked_at` | The admin who began, and when |

The running shop may add rows and read them, and nothing else.

## The database is a second door

- **`replacement_ship_requests_of_due_orders`:** a request is written only for an order at `REPLACEMENT_DUE`, with the order's row share-locked, as for a sale.
- **`replacement_ship_requests_new_stock`:** the request never names the reservation whose parcel left with the sale.
- **`order_status_history_replacement_shipped_as_asked`:** a move to `REPLACEMENT_SHIPPED` carries the key of the order's request. `REPLACEMENT_DUE` leads nowhere else, so no rule like `order_status_history_shipping_began` is needed.
- **`orders_cash_collected_when_replacing`** now holds at all three statuses of a replacement.
- **`orders.is_under_way`** names `REPLACEMENT_SHIPPED` too.
- The three checks of known statuses, and the two moves in `orders.status_moves`.

## What the shopper and the admin see

The order's answers name `challanNumber` and `replacementShipment`.
The admin's answer names `replacementShipRequest` too, as `shipRequest` for a sale.

- **The shopper's order page:** a second parcel, "The replacement", after the first, with its courier, tracking number and link "Follow your replacement", on its way until the order is `REPLACED`.
In the GST invoice part, "Delivery challan number DC/.. Your replacement travels with it, under the same invoice, at no charge.", and its download, `GET /api/v1/orders/{number}/delivery-challan`, which answers `404 challan_not_found` until one is issued.
- **The admin's order page:** "Ship the replacement", or "Finish shipping" with what began, while the API allows `REPLACEMENT_SHIPPED`.
Its dialog says that the delivery challan is issued now, under the GST invoice of the order, and that the replacement costs the shopper nothing.
Then "Mark the replacement as delivered", which asks for no cash.
The couriers are read while the order or its replacement can be shipped.
"The replacement left with delivery challan DC/..", with its download, stands in the "GST invoice" detail, and the replacement's parcel follows the sale's.
The part "The return" says that the replacement is on its way, or was delivered.
- **The admin's orders list, the audit log and the badges:** the two new statuses in words: "Replacement shipped" as readable as a parcel on its way, and "Replaced" as a delivered order.
- **The shopper's copy of their data (#166):** a part `deliveryChallans`, each with its number, its order, its invoice's number, its moment and its value. The replacement's parcel stands in `shipments` with the sale's.

These add no new look: each is a part that the pages have already, with other words.

## Refusals that the admin's page explains

`illegal_transition`, `order_status_changed`, `order_being_shipped`, `move_key_reused`, `courier_hidden`, `courier_not_found`, `tracking_number_invalid`, `replacement_out_of_stock`, `invoice_not_found`, `invoice_taken_back`, `invoice_settings_incomplete` and `invoice_numbers_used_up` each have a sentence in `explain.ts` already.
No new error code is needed.
One sentence is the page's own: `replacement_out_of_stock` in `explain.ts` speaks of a return that waits, which can still end with a refund.
At the ship step the return was accepted already, so "Ship the replacement" says instead: "The shop has too few in stock to ship the replacement now. Once more arrive, ship it again."

The steps write these lines in the log, as a sale's do: `replacement_shipping_began`, `replacement_stock_held_again`, `replacement_stock_not_consumed` and `replacement_shipped`.

## Edge cases

- **Two admins press "Ship the replacement" at once:** one request is written, under the order's lock. The other press continues it when it names the same parcel, and is refused with `order_being_shipped` when it names another. One challan, one parcel, one consume and one move.
- **The answer is lost, or the app restarts after the request:** the same parcel again finishes, and each step gives what it gave the first time.
- **The tax settings are incomplete:** refused before the request. Mended after it, the same parcel finishes.
- **The sale's parcel was never marked delivered:** the ship step marks it, and the late listener then changes nothing.
- **A late repeat of the sale's `order.parcel_delivered`:** it names the sale's key, so the replacement's parcel stays on its way.

## Questions on the ticket, and how they were settled

The ticket names none for the owner.
**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "Shipping and delivering a replacement (2026-12-29)"):

- The two statuses and their words, and that `REPLACED` is the end.
- A ship request of its own, in a table of its own.
- Lost stock is held again, or refused with `replacement_out_of_stock`.
- Each parcel is marked delivered by its own key.
- **A credit note may still follow a challan.** Nothing in #435 asks for one: the credit notes follow moves to `RETURNED` and `RTO`, and no move leads there from the statuses of a replacement. A later ticket that turns a replacement into a refund, or takes back a replacement that came back undelivered, needs one, so the database keeps allowing it, as #434 left it.

## What later tickets must do

- **#431 (e-way bills):** the challan of a replacement worth more than ₹50,000 leaves with an e-way bill, from the ship step here.
- **#174 (the review before launch):** read the two emails and the two dialogs.
- **#177 (alarms):** an alarm on `replacement_stock_not_consumed`, and on the listeners of `OrderReplacementShipped` and `OrderReplaced` that give up.
- **A replacement that comes back undelivered, or turns into a refund:** a move out of `REPLACEMENT_SHIPPED`, its stock back, and a credit note, which the database allows.

## What is cut

- The e-way bill (#431).
- Turning a replacement into a refund.
- A replacement of a replacement, and a return of one.
- A replacement parcel that comes back undelivered.
- Cancelling a replacement that has not shipped.

## See also (do not follow recursively)

- [issue-403-replacement.md](issue-403-replacement.md)
- [issue-434-delivery-challan.md](issue-434-delivery-challan.md)
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md)
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md)
