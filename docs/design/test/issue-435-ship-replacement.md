# Test plan: E14-14 Shipping and delivering a replacement

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-30).**
Ticket: #435 (E14-14).
Design: [../low-level/issue-435-ship-replacement.md](../low-level/issue-435-ship-replacement.md)

## Words used below

- **Replacement:** the same item sent again at no charge, in place of a refund (#403).
- **Delivery challan:** the paper that goes with the replacement (#434). "Challan" for short.
- **Reservation:** units held in inventory for one order. *Committed* holds them with no end, *consumed* means they left.
- **Ship request:** the row that the first press writes under the order's lock, before anything that cannot be taken back.
- **Listener:** code that runs after a change is saved, and again until it succeeds.
- **Double:** a stand-in for a real part of the shop that fails once where the test says, then works as the real one.

## Where the tests are

- `api/app/src/test/java/com/polluxkart/order/internal/`: the integration tests, with the whole shop and a real database (Testcontainers), through the admin's and the shopper's addresses.
`ShippingReplacements` is their helper: it makes an order whose replacement is due, ships and delivers it, and reads every row that matters.
- `api/order/src/test/`, `api/shipping/src/test/`, `api/invoice/src/test/`, `api/notification/src/test/`: the unit tests of the moves, the parcels, the challans and the emails.
- `web/src/`: the component tests of the pages (Vitest).
- `web/e2e/admin-ship-replacement.spec.ts`: the browser test of the whole shop, from the replacement that is due to the delivered one.
It runs on GitHub only, as every browser test of the whole shop does.

The orders are placed through the checkout, shipped with a real invoice, delivered, asked to return and accepted with a replacement, as #403's tests make them.

## The acceptance criteria of the ticket

| Criterion | Tests |
|---|---|
| The challan is issued, the shipment recorded, the replacement's reservation consumed and the order moved, each exactly once | S1, S2, R1 to R3, F1 to F8 |
| Two admins at once, a double click, a lost answer, a restart | R1 to R4, S3, D2, F1 to F8 |
| Then the replacement is marked delivered, and its parcel | D1 to D4, P1, P2 |
| Emails for each | S1, D1, E1 to E3 |
| The admin's page: the buttons, `invoice_taken_back`, `invoice_settings_incomplete` and `replacement_out_of_stock` | W1 to W5 |
| The shopper's page: the parcel and the challan, and its download | S5, W6, W7 |
| The challan number in the order's answers and on both pages | S1, S5, W3, W6, W7 |
| `deliveryChallans` in the shopper's copy of their data | X1, X3 |
| Challan rows stay when the account is deleted | X2 |
| An order not at `REPLACEMENT_DUE` gets no challan | S4, C7 |
| Units given back before shipping are held again, or `replacement_out_of_stock` | K1 to K3 |
| Whether a credit note may follow a challan | C1 |
| `replacements_as_moved` refuses a replacement written after the next move in one transaction | T6 |

## Shipping (`ReplacementShippingTest`)

- **S1:** an order paid online, replaced: shipping the replacement answers its moment, the challan's number `DC/..` and the parcel.
Once the listeners are done: one challan, two parcels (the sale's delivered, the replacement's on its way), the replacement's reservation consumed, the units on hand fall by one, the move by the admin with the request's key, one email with the tracking link and the challan's number, and no credit note, no refund and no second invoice.
- **S2:** the same in cash: the cash stays collected, nothing is asked of the shopper, and then it is delivered.
- **S3:** the same key again answers the same, and another key with the same parcel, typed with spaces around it, answers the same too; nothing more is issued, recorded, consumed, moved or sent.
Another parcel once the replacement left is `move_key_reused` with the key that shipped it, and `order_status_changed` with a new one.
- **S4:** a status other than `REPLACEMENT_DUE` in the body is `illegal_transition` before anything is read.
An order that is delivered, asked to return, or returned with a refund, asked with `REPLACEMENT_DUE`, is `order_status_changed` and gets no challan, no parcel and no request.
- **S5:** the admin's answer and the shopper's name `challanNumber` and `replacementShipment`, and the shopper downloads the challan's PDF at `GET /api/v1/orders/{number}/delivery-challan`, the same file each time.
Another shopper's order is `404 order_not_found`, and an order with no challan `404 challan_not_found`.
- **S6:** a hidden courier, a tracking number of 41 signs, a number that no order has, and incomplete tax settings are each refused with nothing written.

## Races (`ReplacementShipRacesTest`)

Each runs three rounds, each round with new orders.

- **R1:** eight admins at once who typed the same parcel, each with their own key: all answer the same, with one challan, one parcel, one consume, one move and one email.
- **R2:** eight pages at once, each with its own key and parcel: one ships, the seven others are `order_being_shipped`, and the order has one parcel of the replacement.
- **R3:** one page that sends one shipping eight times at once, with one key: it ships once, and every answer is alike.
- **R4:** eight admins at once mark the replacement delivered, each with their own key: one move, one parcel delivered and one email; the seven others are `order_status_changed`.

## Failures (`ReplacementShipFailuresTest`)

With a double that loses the answer of a step once, after the step was done, or that is late:

- **F1:** the challan's answer is lost: the order stays at `REPLACEMENT_DUE` with its request, and "Finish shipping" with another key finishes, with one challan.
- **F2:** the parcel's answer is lost: the same, with one parcel.
- **F3:** the sale's answer is lost: the same, and the units leave once.
- **F4:** the server stopped after the sale, before the move: the order stays at `REPLACEMENT_DUE` with its request, and "Finish shipping" with a new key moves it, as the admin who began.
- **F5:** the server stopped after the request, before the challan: the admin's answer shows the request, another parcel is `order_being_shipped`, and "Finish shipping" does every step once.
- **F6:** the tax settings lose a detail after the request and before the challan: the shipping is `invoice_settings_incomplete`, its request stays, and once the settings are complete again the same parcel ships it.
- **F7:** the listener that marks the sale's parcel delivered (#150) has not run yet when the replacement ships: the ship step marks it first, at the moment of the order's move to `DELIVERED`, and the replacement leaves.
- **F8:** the units that the request names were let go after it was written, which nothing in the shop does to a committed reservation: "Finish shipping" fails without moving the order, and the log says `replacement_stock_not_consumed`.

## The replacement's units (`ReplacementStockTest`)

- **K1:** the replacement's reservation was given back by the sweeper before shipping: the step holds every unit again, commits it, names it in the request and consumes it; the first stays given back, and the log says `replacement_stock_held_again`.
- **K2:** given back, and too few units are free: `replacement_out_of_stock`, no request and no challan; once one more unit is free, the next press ships.
- **K3:** given back, and four presses at once with the same parcel: they share one new reservation.

## Delivering (`ReplacementDeliveryTest`)

- **D1:** marking the replacement delivered moves the order to `REPLACED` by the admin, marks its parcel delivered at the move's moment, leaves the sale's parcel with its own moment, allows no more moves, and writes one email that says when it arrived (since #455, the day that the admin gave).
A repeat of each listener changes nothing, and the email says the moment of the move, not of its listener.
- **D2:** the same key again answers the same; the key that shipped the replacement is the key of another move, `move_key_reused`.
- **D3:** a status other than `REPLACEMENT_SHIPPED` is `illegal_transition` before anything is read, also for a number that no order has, and an order whose replacement has not left, asked as shipped, is `order_status_changed`.
- **D4:** a late repeat of the sale's listener `order.parcel_delivered`, after the replacement left, marks the sale's parcel again and leaves the replacement's on its way.

## The parcels (`ShipmentsTest`, `DeliveredTest`)

- **P1:** `markDelivered(order, key, at)` marks only the parcel of that key, each parcel of an order by its own key, and a late second call for the sale keeps its first moment.
- **P2:** a key that recorded no parcel of the order is a mistake of the caller and throws, and never marks another parcel.
- `DeliveredTest` D3 of #150 now lists the three new statuses among those from which no sale is marked delivered.

## What the database refuses (`ReplacementShipTablesTest`)

- **T1:** a replacement ship request for an order that is not at `REPLACEMENT_DUE`.
- **T2:** a request naming the reservation whose parcel left with the sale.
- **T3:** a second request of one order, a key used twice, and a tracking number of 0 or 41 signs.
- **T4:** a move to `REPLACEMENT_SHIPPED` without a request, or with another key, or as another admin; and from there only to `REPLACED`.
- **T5:** the running shop changing or deleting a request.
- **T6:** the replacement row is written only while its order is at `REPLACEMENT_DUE` (`replacements_as_moved`, #403).
Nothing lets the order leave `REPLACEMENT_DUE` before that row in one transaction: the move needs a request, and the request needs the replacement.
Each try is one transaction, and leaves the order as it was.
- **T7:** a cash order at `REPLACEMENT_SHIPPED` or `REPLACED` whose payment is not `COD_COLLECTED`.

## The moves (`TransitionsTest`, `OrderMovesTest`, `OrderMoveRulesTest`, `UnfinishedTest`, `CashOrderRulesTest`, `ReplacementShipTablesTest`)

- **M1:** the table of moves, now 17, its events and its copy in the database: both new moves are an admin's with no note.
- **M2:** `REPLACEMENT_SHIPPED` is under way, so its shopper keeps the account until it arrives (#167), and `REPLACED` is finished.
- `ReplacementTest` P11 and `ReplacementTablesTest` T5 of #403 now say that a due replacement moves on only to `REPLACEMENT_SHIPPED`.

## Credit notes and challans (`ReplacementShippingTest`, `ChallansTest`)

- **C1:** no credit note follows the shipping or the delivery of a replacement, and the database still allows one after a challan (#434's rule stays).
- **C7:** the check that the ship step makes before its request refuses exactly as issuing would: an invoice taken back, settings that are incomplete, and no invoice.

## Emails (`EmailTemplatesTest`, `ServiceContractsTest`, `LeavingShoppersTest`)

- **E1:** "Your replacement for order .. is on its way", with and without a tracking link, in HTML and text, with the challan's number and no amount to pay.
- **E2:** "The replacement for order .. was delivered", with its moment in India (since #455, the day that the admin gave, without a time).
- **E3:** each new listener that writes to a shopper stops for an account that was deleted.

## The shopper's data (`ReplacementShippingTest`, `DataExportsTest`, `DataExportTest`)

- **X1:** the copy of a replaced shopper's data has `deliveryChallans` with the challan's number, its order, its invoice, its moment and its value, and both parcels in `shipments`.
- **X2:** deleting the account keeps every challan row.
X1 and X2 are one test in `ReplacementShippingTest`, because the orders of the older copy and deletion tests have their invoices taken back, which allows no challan.
- **X3:** a challan of another shopper's order stays out of the copy, and challans that cannot be read give no half file either.

## The pages (component tests)

- **W1:** "Ship the replacement" shows only while the API allows `REPLACEMENT_SHIPPED`, asks for a courier and a tracking number, says that the challan is issued and that it costs nothing, and sends to the replacement's address, never the sale's (`AdminShip.replacement.test.tsx`).
- **W2:** a request that did not finish shows what began and "Finish shipping", which sends the same parcel.
- **W3:** on the admin's page, the couriers are read while the replacement can be shipped, the challan's number and its download stand in the "GST invoice" detail, and the replacement's parcel follows the sale's (`page.test.tsx`).
- **W4:** `replacement_out_of_stock`, `invoice_taken_back`, `invoice_settings_incomplete`, `order_being_shipped` and `order_status_changed` are told in words, and the page loads the order again after the last two.
- **W5:** "Mark the replacement as delivered" only at `REPLACEMENT_SHIPPED` while the API allows `REPLACED`, with no cash to collect (`AdminDeliver.replacement.test.tsx`).
- **W6:** the shopper's page shows "The replacement" after the first parcel, on its way or delivered, and the two steps in its history (`OrderDetail.test.tsx`, `orders.test.ts`).
- **W7:** the shopper's page names the challan beside the invoice, and its download asks for their own order; an order with none says nothing of a challan.
- **W8:** the two statuses in words on every badge and in the audit log (`OrderParts.test.tsx`, `orders.test.ts`).

## The whole shop (`admin-ship-replacement.spec.ts`)

- **B1:** an admin ships the replacement of a returned order paid online through the dialog, downloads its challan, and marks it delivered; the unit held for it leaves once, nothing is charged or given back, the shopper gets both emails, sees both parcels and downloads the challan as their own.
- **B2:** the same parcel once more, with a key of its own, answers the same challan and sells nothing more.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches.
Then 68 planted mistakes, one at a time in a throw-away copy of the branch: 49 in the API and 19 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.
Each group of them began with a run without a mistake, and nothing failed in it.
The first heavy run found two older tests out of date, and nothing else among 3455 tests of the backend and 410 browser tests.
`WhoMayCallWhatTest` names every address of the API with who may call it, and did not name the shopper's download of the challan.
The browser test of #403 listed one button on the admin's page of a replacement that is due, before "Ship the replacement" was there.

- **61 made a test fail at once.** Among them: any status allowed to ship, no check of the challan before the request, the units not made sure of before it, a press that writes over the request of another, another parcel finishing the shipping, units held again with a new key each time, too few units not told, the log line of units held again, the units committed instead of sold, each refusal of the check before the request, the replacement's parcel read as the sale's and the sale's as the newest, the answers without the challan, a shopper downloading the challan of any order, the copy without challans, the email with the sale's parcel or without the challan, the replacement's parcel never marked delivered, a delivery that marks any parcel on its way, a key of another order's parcel answered, both moves by another mover or with a note, the event of the other move, a shopper who leaves while the replacement travels and one who cannot once it arrived, each sentence of both emails that matters, every rule of the new table and of the moves in the database, the copy of the moves, `is_under_way`, and the cash of an order in cash; in the website each address, word, button, dialog, parcel, heading, badge, download and refusal of both pages.
- **7 failed after closer tests of the API:**
  - The same key with another parcel answered `order_being_shipped`, and another parcel after the move too: S3 now presses both once the replacement left.
  - The sale's parcel not marked delivered before the replacement's is recorded, and marked at the moment of the ship step: no test had the sale's listener late. F7 now holds it back with a double.
  - Units let go after the request: the ship step moved the order without selling them. Nothing in the shop lets a committed reservation go, so F8 does it through `InventoryApi.release`, and checks that the order does not move and the log says so.
  - A status other than `REPLACEMENT_SHIPPED` read after the order: the move refuses it anyway, so only a number that no order has tells the two apart. D3 now asks with one.
  - The delivered email at the moment of its listener: the email shows minutes, and the listener runs within one. D1 now tells an event of a moment long ago.
- The first run stopped after 13 of the 18 mistakes of its group: a test of a download printed the bytes of a PDF into the log, which `mutate.py` read as UTF-8. It reads them with `errors="replace"` now, and the 4 that it had not reached ran with the 7 above, all noticed by tests that were there before.

## Not covered, and why

- An e-way bill: #431.
- A replacement that comes back undelivered, or turns into a refund: cut.
