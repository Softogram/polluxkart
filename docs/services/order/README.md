# order

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13), confirmed ticket by ticket. Built in slices S5 and S7.**

## Owns

The checkout quote, the GST tax engine, the rule of the delivery fee, the rule of cash on delivery, orders and order items, order status history, the order state machine, and idempotency keys for order actions.
Schema: `orders` (`order` is a reserved word in SQL).

## Promises

- **One source of totals.** `POST /api/v1/checkout/quote` computes prices, discount, shipping, GST split and total from current data; the frontend only displays it.
  **Built (#131, 2026-12-22)** as `Quotes` and `Pricing` in `order.internal`, with the checkout page: [../../design/low-level/issue-131-checkout-quote-and-page.md](../../design/low-level/issue-131-checkout-quote-and-page.md).
  It says what stops an order in a list of `problems`, and the order is placed only when the list is empty.
- **One rule of the delivery fee, which only the quote applies.** A fee, and an order value from which delivery is free, for all of India. Admins change it; a new shop delivers free.
  **Built (#132, 2026-12-22)** as `DeliveryFeeRule` and `DeliveryFees` in `order.internal`: [../../design/low-level/issue-132-delivery-fee-rules.md](../../design/low-level/issue-132-delivery-fee-rules.md).
- **A coupon only from the server.** The quote asks promotion whether a typed code works, splits its discount across the lines before GST, and names the reason when it does not work; placing the order takes the coupon's use before the stock, and gives it back at every stop after that.
  **Built (#162, 2026-12-22)** with `CouponsOfOrders`, the listeners that count a use once its order is saved and give it back when the order is cancelled, and the column `orders.coupon_code`: [../../design/low-level/issue-162-coupons.md](../../design/low-level/issue-162-coupons.md).
- **No surprise charges.** Placing an order sends the total the shopper saw; if it differs from a fresh quote, the order is refused with `409 price_changed`, and the page asks for the new quote.
- **One order per attempt.** Placing an order requires an `Idempotency-Key`; repeating it returns the same order.
- **Stock before saving.** The order service asks inventory to reserve, then saves the order; if saving fails, it releases the reservation, and expiry is the safety net.
- **Snapshots.** Each order item keeps the product name, variant, HSN code, GST rate, MRP and price it was sold at, and the order keeps the delivery address as it was.
  **Built (#133, 2026-12-22)** as `Placements` in `order.internal`, with the tables `orders.attempts`, `orders`, `order_items` and `order_status_history`, and "Place order" on the checkout page: [../../design/low-level/issue-133-order-placement.md](../../design/low-level/issue-133-order-placement.md).
  A cash order's reservation is committed by order's own listener of `OrderPlaced`, and the shopper's copy of their data holds their orders.
- **Tax engine.** A pure function: prices include GST; taxable value and tax per line; CGST and SGST for same-state delivery, IGST otherwise; deterministic paisa rounding. Rules and worked examples: [../../design/high-level/data-model.md](../../design/high-level/data-model.md).
  **Built (#130, 2026-12-21)** as `TaxEngine` in `order.internal`: [../../design/low-level/issue-130-gst-tax-engine.md](../../design/low-level/issue-130-gst-tax-engine.md).
- **State machine.** Every status change goes through one transition table; illegal moves are refused with `409 illegal_transition`; every accepted change writes history and audit. See [../../design/high-level/order-lifecycle.md](../../design/high-level/order-lifecycle.md).
  **Built (#146, 2026-12-22)** as `Transitions` and `OrderStates.move` in `order.internal`, with the table `orders.status_moves` and a trigger that applies each new history row: [../../design/low-level/issue-146-order-state-machine.md](../../design/low-level/issue-146-order-state-machine.md).
  No address of the API makes a move yet; each action calls `move`.
- **Cash on delivery rules.** Maximum order value, serviceable pincode, cap on open cash on delivery orders.
  Since #131 the quote offers cash only where the delivery area does (#327).
  **Built (#134, 2026-12-22)** as `CashRule` and `CashOnDelivery` in `order.internal`, with the table `orders.cash_rule`: a highest total, a most of open cash orders for each shopper and a fee for cash, which admins set below the law's ₹2 lakh.
  The quote tells them in its part `cash`, placement refuses with `409 cod_not_available`, and a trigger counts the shopper's open cash orders under a lock of the shopper when the order is saved: [../../design/low-level/issue-134-cash-on-delivery.md](../../design/low-level/issue-134-cash-on-delivery.md).
- **Ownership.** A shopper can see and act only on their own orders.
  **Built for reading one order (#135, 2026-12-22)** as `ShopperOrders` in `order.internal`: the query asks for the number and the shopper together, so another shopper's number answers `404 order_not_found`, exactly as a number that no order has.
  **Built for the list of a shopper's orders (#136, 2026-12-22)** as `ShopperOrders.list`: the query asks only for the shopper of the session, ten on a page in a stable order, with one query for a page: [../../design/low-level/issue-136-shopper-order-history.md](../../design/low-level/issue-136-shopper-order-history.md).
- **The invoice of an order goes to its shopper only.** The query asks for the number and the shopper together, and only then order asks invoice for the PDF, so another shopper's number answers `404 order_not_found`.
  **Built (#156, 2026-12-25)** as `OrderInvoices` in `order.internal`, with "Download invoice" on the order's page: [../../design/low-level/issue-156-invoice-pdf-download.md](../../design/low-level/issue-156-invoice-pdf-download.md).
  The credit note that took the invoice back goes the same way. **Built (#388, 2026-12-25)**, with "Download credit note" beside it: [../../design/low-level/issue-388-credit-note-pdf.md](../../design/low-level/issue-388-credit-note-pdf.md).
- **A payment only for an order that waits for it.** Starting a payment reads the shopper's own order, refuses one that does not wait for its payment online with `409`, and passes payment the order's stored total: the request carries no amount.
  **Built (#138, 2026-12-23)** as `OrderPayments` in `order.internal`, with the page `/orders/<number>/pay` that opens Razorpay's window: [../../design/low-level/issue-138-create-razorpay-payment.md](../../design/low-level/issue-138-create-razorpay-payment.md).
- **A paid order is confirmed once, whoever says it first.** The shopper's request and the event `PaymentCaptured` both call `PaidOrders`: it commits the reservation, then marks the order `CAPTURED` and moves it to `CONFIRMED` in one transaction.
  An order that cannot be confirmed any more is left to the event's listener, which settles the payment as a late one (below).
  **Built (#139, 2026-12-23)** as `PaidOrders` in `order.internal`: [../../design/low-level/issue-139-verify-payment.md](../../design/low-level/issue-139-verify-payment.md).
- **One email for each order, made from the order as it was saved.** A cash order gets "Your order is placed" from order's listener of `OrderPlaced`, and an order paid online gets "We have your payment" from its listener of `OrderConfirmed`.
  Each key names the order, so an event that comes twice writes one email.
  **Built (#135, 2026-12-22)** as `OrderEmails` in `order.internal`, with the page after Place order: [../../design/low-level/issue-135-order-confirmation.md](../../design/low-level/issue-135-order-confirmation.md).
- **A shopper cancels their own order until it is packed, once, and gets everything back once.** The request sends the status that the page showed and an `Idempotency-Key`, and one move cancels the order, also when many requests come at once or an admin packs it at the same moment.
  Its listeners of `OrderCancelled` act only on a shopper's cancel: they give the reservation back, ask payment for a full refund of each payment that Razorpay took, each with a key made from the move and the payment, and write one email whose key names the move.
  An order that waits for its payment is marked `FAILED` in the same transaction, and while Razorpay has money of it that is being checked, the cancel waits with `409 payment_being_checked`.
  **Built (#137, 2026-12-24)** as `Cancellations` and `CancelledOrders` in `order.internal`, with "Cancel order" on the order's page: [../../design/low-level/issue-137-shopper-cancels-before-packing.md](../../design/low-level/issue-137-shopper-cancels-before-packing.md).
- **A payment that comes late, or twice, is kept with a confirmed order or given back in full, exactly once.** An order that the shop gave up on, because its time to pay ran out or its stock went back while it waited, holds new stock and is confirmed, with the move `CANCELLED` to `CONFIRMED` where it was cancelled; with no stock, or a coupon that its cancel gave back, the payment goes back.
  A payment of an order that its shopper or an admin cancelled, and a second payment of a paid order, go back too.
  Each payment has one row in `orders.late_payments`: one delivery of the event at a time holds the claim, the units that it held are written down at once, and the decision is written once under the order's lock.
  **Built (#144, 2026-12-25)** as `LatePayments` and `LateRule` in `order.internal`: [../../design/low-level/issue-144-late-payment-capture.md](../../design/low-level/issue-144-late-payment-capture.md).
- **An order is packed, then shipped once, with one invoice number, one parcel and one sale of its units, also when a step fails and is tried again or two admins ship at once.** An admin packs a confirmed order with one move.
  Shipping writes a ship request first, under the order's lock, with the courier and the tracking number; from then on the order can only be shipped, with that parcel.
  Then, with no transaction open, invoice issues the GST invoice, shipping records the parcel, inventory sells the units held for it, and one move makes the order `SHIPPED`; each step done before is a repeat, so "Finish shipping" mends a shipping that stopped.
  The shopper gets one email with the tracking link, whose key names the order, and the daily job `invoices_of_unshipped_orders` names any invoice whose order did not leave.
  **Built (#149, 2026-12-25)** as `AdminPacking`, `AdminShipping`, `ShippedOrders` and `InvoicesOfUnshippedOrders` in `order.internal`, with the table `orders.ship_requests` and the buttons on the order's page in admin: [../../design/low-level/issue-149-pack-and-ship.md](../../design/low-level/issue-149-pack-and-ship.md).
- **Delivered, and the cash of an order in cash.** An admin marks a shipped order delivered with one move; its listeners mark the parcel delivered at the move's moment and write the shopper one email, each once.
  Later, once the courier paid the shop, an admin records the cash: one row of `orders.cash_collections` under the order's lock, and the payment status `COD_PENDING` to `COD_COLLECTED` in the same transaction, only for an order in cash that reached its shopper.
  **Built (#150, 2026-12-25)** as `AdminDeliveries`, `DeliveredOrders`, `CashCollections` and `CashCollection` in `order.internal`, with the buttons on the order's page in admin: [../../design/low-level/issue-150-mark-delivered-and-cash-collected.md](../../design/low-level/issue-150-mark-delivered-and-cash-collected.md).
- **A parcel that came back (RTO, return to origin).** An admin records a shipped order as come back with one move, and in its transaction one row of `orders.sent_back_lines` for each line: how many units passed the check. The database refuses the move without them, and a unit written off without a note.
  Its listeners mark the parcel come back at the move's moment, issue one credit note, put the units that passed back on sale, refund each payment that Razorpay took in full, and write the shopper one email, each once.
  **Built (#152, 2026-12-27)** as `AdminSentBack`, `SentBackCheck` (since #401 `UnitsCheck`) and `SentBackOrders` in `order.internal`, with the button on the order's page in admin: [../../design/low-level/issue-152-returned-to-origin.md](../../design/low-level/issue-152-returned-to-origin.md).
- **A return asked for, and declined.** At launch a shopper asks the shop, and an admin records the request on the order's page within the window: 7 days of India from the day of delivery, the setting `polluxkart.returns.days`. One move to `RETURN_REQUESTED` with one row of `orders.return_requests`, the reason, in its transaction; the database refuses the move without it.
  An admin declines it with a reason that the shopper reads: one move back to `DELIVERED`, and nothing else changes. Each move writes the shopper one email, keyed by the move.
  **Built (#151, 2026-12-28)** as `AdminReturns`, `ReturnWindow`, `ReturnWindows` and `ReturnEmails` in `order.internal`, with the buttons on the order's page in admin: [../../design/low-level/issue-151-returns.md](../../design/low-level/issue-151-returns.md).
- **A return accepted.** An admin accepts a return asked for with one move to `RETURNED`, and in its transaction one row of `orders.returned_lines` for each line: how many units passed the check. An order in cash is refused until its cash is recorded, and then owes it in the same transaction (`REFUND_PENDING`). The database refuses the move without the rows, a unit written off without a note, and a returned cash order that owes nothing.
  Its listeners issue one credit note, put the units that passed back on sale, refund each payment that Razorpay took in full, and write the shopper one email, each once.
  **Built (#401, 2026-12-28)** as `AdminReturns.accept`, `UnitsCheck` and `ReturnedOrders` in `order.internal`, with the button on the order's page in admin: [../../design/low-level/issue-401-accept-returns.md](../../design/low-level/issue-401-accept-returns.md).
- **A shopper with an order under way cannot delete the account, and one who is deleting it cannot order.** Order says which orders stand in the way and why, then promises that none begins in the next ten minutes; a trigger on `orders` keeps that promise, so an order and a deletion at the same moment take turns.
  A late payment of a cancelled order whose shopper is gone goes back, and no listener writes to them any more.
  **Built (#167, 2026-12-27)** as `Unfinished` and `LeavingShoppers` in `order.internal`, with the table `orders.leaving_shoppers`: [../../design/low-level/issue-167-account-deletion.md](../../design/low-level/issue-167-account-deletion.md).

## Interface (planned)

`OrderApi`: order snapshots for review (who received which product).

Built (#167): `LeavingShoppersApi.unfinishedOf(shopper)`, the orders that keep an account from being deleted, and `letGo(shopper)`, the promise. Only `app` calls it.

order is the orchestrator: it calls inventory, payment, cart, shipping, invoice, promotion, catalog, identity, notification and audit, and listens to payment's events.
No other service calls order except review, which listens to `OrderDelivered`.
It runs the payment expiry job: for orders past their payment hold, it asks payment for the latest status, then confirms or cancels.
Built in #142: the job `payment_expiry`, every minute ([../../design/low-level/issue-142-payment-expiry-job.md](../../design/low-level/issue-142-payment-expiry-job.md)).

## Endpoints (planned)

Built (#131): `POST /api/v1/checkout/quote`, for a signed-in shopper.
Built (#132): `GET` and `PUT /api/v1/admin/checkout/delivery-fee`, for admins.
Built (#134): `GET` and `PUT /api/v1/admin/checkout/cash-on-delivery`, for admins.
Built (#133): `POST /api/v1/orders`, for a signed-in shopper, with `Idempotency-Key`.
Built (#135, and #136 added its payment status and history): `GET /api/v1/orders/{number}`, for the signed-in shopper whose order it is.
Built (#136): `GET /api/v1/orders?page=1&size=10`, the signed-in shopper's own orders, the newest first.
Built (#138): `POST /api/v1/orders/{number}/payments`, for the signed-in shopper whose order it is, with `Idempotency-Key` and no body.
Built (#139): `POST /api/v1/orders/{number}/payments/verify`, for the signed-in shopper whose order it is, with what Razorpay's window reported. Admins read the attempts to pay in `GET /api/v1/admin/orders/{number}`.
Built (#356): `POST /api/v1/orders/{number}/buy-again`, for the signed-in shopper whose order it is, with no body: the lines still on sale go into their cart through `CartApi.putIn`, and the answer names what became of each line.
Built (#147): `GET /api/v1/admin/orders` with its filters, and `GET /api/v1/admin/orders/{number}`, for admins.
Built (#163): `GET /api/v1/admin/orders/summary`, the numbers of the dashboard for admins: what waits to be packed with its cash, and the orders of today and of the last seven days in India by status, in one query.
Built (#137): `POST /api/v1/orders/{number}/cancellation`, for the signed-in shopper whose order it is, with `Idempotency-Key` and the body `{"from": "<status the page showed>"}`.
Built (#153): `POST /api/v1/admin/orders/{number}/cancellation`, for admins, with `Idempotency-Key` and the body `{"from": "<status the page showed>", "reason": "<one of five>", "note": "<for the shop>"}`. `GET /api/v1/admin/orders/{number}` names the moves that an admin may make now (`allowedMoves`) and what a cancel would give back (`refundIfCancelledPaise`).
Built (#156): `GET /api/v1/orders/{number}/invoice`, the PDF of the invoice, for the signed-in shopper whose order it is.
Built (#388): `GET /api/v1/orders/{number}/credit-note`, the PDF of the credit note, for the same shopper. `GET /api/v1/orders/{number}` names it in `creditNoteNumber`.
Built (#149): `POST /api/v1/admin/orders/{number}/packing`, for admins, with `Idempotency-Key` and the body `{"from": "CONFIRMED"}`; `POST /api/v1/admin/orders/{number}/shipment`, with `Idempotency-Key` and the body `{"from": "PACKED", "courierId": "...", "trackingNumber": "..."}`, which answers the invoice's number and the parcel. `GET /api/v1/admin/orders/{number}` names a shipping that began (`shipRequest`) and the parcel (`shipment`), and `GET /api/v1/orders/{number}` the parcel for its shopper.
Built (#150): `POST /api/v1/admin/orders/{number}/delivery`, for admins, with `Idempotency-Key` and the body `{"from": "SHIPPED"}`; `POST /api/v1/admin/orders/{number}/cash-collection`, with `Idempotency-Key` and no body. `GET /api/v1/admin/orders/{number}` says whether the cash may be recorded now (`mayRecordCash`) and who recorded it (`cashCollection`).

Built (#152): `POST /api/v1/admin/orders/{number}/return-to-origin`, for admins, with `Idempotency-Key` and the body `{"from": "SHIPPED", "unitsBack": [<one number for each line>], "note": "<for the shop>"}`. `GET /api/v1/admin/orders/{number}` says what would go back (`refundIfSentBackPaise`), what came back of each line (`sentBack`), and the credit note (`creditNoteNumber`).

Built (#151): `POST /api/v1/admin/orders/{number}/return-request`, for admins, with `Idempotency-Key` and the body `{"from": "DELIVERED", "reason": "DAMAGED", "note": "<for the shop>"}`; `POST /api/v1/admin/orders/{number}/return-decline`, with `Idempotency-Key` and the body `{"from": "RETURN_REQUESTED", "note": "<the reason, for the shopper>"}`. `GET /api/v1/admin/orders/{number}` names the window (`returnLastDay`, `returnWindowOpen`) and the return asked for (`returnAsked`), and `GET /api/v1/orders/{number}` the last day while the shopper may still ask.

`POST /api/v1/checkout/quote`; `POST /api/v1/orders`; `GET /api/v1/orders`, `/orders/{number}`; `POST /api/v1/orders/{number}/payments`, `/payments/verify`, `/buy-again`, `/cancellation`; a shopper's own request of a return is E20-05.
Admin: list with filters, pack, ship, deliver, record cash collected, cancel, accept or reject returns under `/api/v1/admin/orders/**`; the rules of the checkout under `/api/v1/admin/checkout/**`.

## Events

Publishes `OrderPlaced` (built, #133), `OrderConfirmed` (built, #146, when a move confirms an order), `OrderPacked` and `OrderShipped` (built, #149), `OrderDelivered` (built, #150), `OrderSentBack` (built, #152), `OrderCancelled` (built, #146; since #137 it names the move and who made it), `OrderReturnRequested` and `OrderReturnDeclined` (built, #151, each naming its move), `OrderReturned` (built, #401), `OrderReplacementDue` (built, #403).

Listens to its own `OrderPlaced` (commits a cash order's reservation, #134, and writes its email, #135), `OrderConfirmed` (writes the email of the payment, #135) and `OrderCancelled` (a person's cancel gives the stock back, refunds and writes its email: the shopper's since #137, an admin's since #153, whose email says why), `OrderShipped` (writes the email of the parcel, #149), `OrderDelivered` (marks the parcel delivered and writes its email, #150), `OrderSentBack` (marks the parcel, issues the credit note, puts units back on sale, refunds and writes its email, #152), `OrderReturnRequested` and `OrderReturnDeclined` (write their emails, #151), `OrderReplacementDue` (keeps the replacement's units held, puts the units back on sale and writes its email, #403), and to payment's `PaymentCaptured` (confirms the order, #139).

## Refuses

- An order whose expected total does not match a fresh quote.
- An order paid in cash that a rule of cash stops: `409 cod_not_available`, also when it is the shopper's third at once.
- An order without an idempotency key.
- Any transition not in the table.
- Cancelling after packing (shoppers, `409 illegal_transition`, built #137) or after shipping (anyone; admins built #153).
- An admin's cancel without a reason from the list (`400 cancel_reason_needed`) or without a note (`400 move_note_needed`), built #153.
- An admin's cancel of an order whose shipping began (`409 order_being_shipped`), and a second parcel for it, built #149.
- Reading or acting on another shopper's order.

## See also (do not follow recursively)

- [../payment/README.md](../payment/README.md) - how online orders get confirmed
- [../invoice/README.md](../invoice/README.md) - what happens at shipping
