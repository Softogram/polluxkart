# Test plan: E14-12 The e-way bill of a parcel worth ₹50,000 or more

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2026-12-30).**
Ticket: #431 (E14-12).
Design: [../low-level/issue-431-e-way-bills.md](../low-level/issue-431-e-way-bills.md)

## Words used below

- **E-way bill:** the permit that goods worth ₹50,000 or more need before they travel; its number has twelve digits.
- **Consignment value:** what decides whether a parcel needs one: for a sale the order's total, for a replacement its goods with their GST.
- **Ship request:** the row that the first press writes under the order's lock, before anything that cannot be taken back.
- **The limit:** the one row of `orders.eway_bill_rule`, ₹50,000.
- **`pk_app`:** the database login of the running shop. **`pk_migrator`:** the login that owns the tables, which only migrations use.

## Where the tests are

- `api/app/src/test/java/com/polluxkart/order/internal/`: the integration tests, with the whole shop and a real database (Testcontainers), through the admin's addresses.
  The orders are placed through the checkout and paid online, because an order in cash may cost at most ₹50,000; the parcels above the limit are of a phone repriced for the test, or of several units.
- `api/order/src/test/`: the unit tests of the number, the value and the same parcel.
- `web/src/`: the component tests of the admin's dialogs and pages (Vitest).
- `web/e2e/admin-eway-bill.spec.ts`: the browser test of the whole shop.
  It runs on GitHub only, as every browser test of the whole shop does.

## The acceptance criteria of the ticket

| Criterion | Tests |
|---|---|
| The e-way bill number is recorded with a shipment above the limit | S1, R1, T2 |
| Refused without it, before anything is written | S1, S4, R1, T2 |
| The value that counts: the invoice's total, and a replacement's goods with GST | S2, R2, U2 |
| From ₹50,000 itself, and not below it | S2, U2, T1 |
| The number on the admin's order page | S6, W5 |
| The limit in one setting, read by the code and the database | T1, T3 |
| The same for the delivery challan of a replacement | R1 to R4 |
| A shipping tried again finishes with the same number, and not with another | S5, R4 |
| One number, one parcel, also at once | S3, R3, T4, T5 |

## Shipping a sale (`EwayBillShippingTest`)

- **S1:** a packed order worth more than ₹50,000, shipped without a number, is `400 eway_bill_needed`, and nothing is written: no request, no invoice, no parcel, the order still packed and its units still held.
  With the number typed with spaces in it, it ships: the request holds the twelve digits, and the invoice, the parcel, the units and the move are as #149 made them.
- **S2:** an order of exactly ₹50,000 needs one; an order of ₹49,999.99 ships without one.
- **S3:** a number that another order's sale names is `409 eway_bill_number_used`, and nothing is written.
- **S4:** eleven digits, thirteen digits and a letter are each `400 eway_bill_number_invalid`, with nothing written; an empty field above the limit is `eway_bill_needed`.
  Below the limit, a number is checked and kept too.
- **S5:** a shipping that stopped after its request with a number: the same parcel with another key finishes it.
  The same courier and tracking number with another number, or with none, is `order_being_shipped`; with the request's key `move_key_reused`; once the order left, `order_status_changed`.
  Nothing more is issued, recorded or sold.
- **S6:** the admin's answer of a packed order has `consignment` with its total and `ewayBillNeeded`, true at the limit and false below it, and none for an order that is confirmed or shipped.
  Once shipped, `shipRequest.ewayBillNumber` is the number.
- **S7:** four admins at once ship four packed orders with one number: one ships, and three hear `eway_bill_number_used` with nothing written.

## Shipping a replacement (`EwayBillReplacementTest`)

- **R1:** a replacement worth more than ₹50,000, shipped without a number, is `400 eway_bill_needed`: no request, no challan, no parcel, and the order still due.
  With a number, it ships, and `replacementShipRequest.ewayBillNumber` names it.
- **R2:** a replacement whose challan's value is below ₹50,000 and whose goods with their GST are not needs one, and `consignment.valuePaise` is the goods with GST, without the delivery fee.
  A replacement of one phone below the limit ships without one.
- **R3:** the number of the order's own sale is `eway_bill_number_used` for its replacement, and so is another order's replacement's.
- **R4:** a shipping of the replacement that stopped after its request finishes with the same number, and another number is `order_being_shipped`.

## The rules of the tables (`EwayBillTablesTest`)

Each statement is sent straight to the database as `pk_app`, unless it says `pk_migrator`, and breaks one rule only.

- **T1:** the limit is one row of ₹50,000.
  `pk_app` cannot add, change or delete it; `pk_migrator` cannot set it above ₹50,000 or below ₹1, nor add a second row.
- **T2:** a sale's request and a replacement's request of an order at or above the limit, with no number, are refused (`ship_requests_eway_bill_needed`, `replacement_ship_requests_eway_bill_needed`); with a number they are written, and the number stands in `orders.eway_bill_numbers` with its order.
  Below the limit, a request needs none.
- **T3:** with the limit lowered by `pk_migrator` in a transaction that is rolled back, a request of a cheap order with no number is refused: the database reads the one setting.
- **T4:** a number that is not twelve digits is refused by `ship_requests_eway_bill_number_digits` and `replacement_ship_requests_eway_bill_number_digits`.
  One number in a sale's and a replacement's request is refused by `eway_bill_numbers_pkey`.
- **T5:** two transactions at once write one number into the two tables: one is written, and the other is refused by `eway_bill_numbers_pkey`.
- **T6:** `pk_app` cannot change or delete a row of `orders.eway_bill_numbers`.
- **T7:** a request of an order at the wrong status, above the limit and with no number, hears the rule of its status, not the e-way bill's.

## Unit tests (`api/order/src/test/`)

- **U1:** the number: spaces and dashes taken out, twelve digits kept, an empty or blank field is none, and eleven, thirteen or a letter refused (`EwayBillNumberTest`).
- **U2:** the consignment needs an e-way bill from the limit itself, and not one paisa below it (`ConsignmentTest`).
- **U3:** the same parcel is the same courier, tracking number and e-way bill number, with none on both the same (`ShipRequestTest`).

## The website (Vitest)

- **W1:** "Ship the order" asks for "E-way bill number" only while `consignment.ewayBillNeeded`, says what the parcel is worth with GST, and sends `ewayBillNumber`; otherwise there is no field and the body has none (`AdminShip.test.tsx`).
- **W2:** the same for "Ship the replacement" (`AdminShip.replacement.test.tsx`).
- **W3:** `eway_bill_needed`, `eway_bill_number_invalid` and `eway_bill_number_used` are told in words on the field (`explain.test.ts`, `AdminShip.test.tsx`).
- **W4:** "Finish shipping" names the request's e-way bill number and sends it (`AdminShip.test.tsx`, `words.test.ts`).
- **W5:** the admin's page shows "E-way bill" and the number under each parcel that has one; the shopper's page never does (`page.test.tsx`, `OrderParts.test.tsx`).

## The whole shop (`admin-eway-bill.spec.ts`)

- **B1:** an admin ships an order of four phones paid online: the dialog asks for the e-way bill number, refuses to ship without it, ships with it, and the page shows it under the parcel.
- **B2:** the same parcel once more, with a key of its own, finishes nothing new, and another order cannot use the number.

## Seen failing

Planned: every new test class runs alone first, then every older class that the change touches, then planted mistakes, one at a time in a throw-away copy of the branch.

## Not covered, and why

- Making, cancelling or extending an e-way bill on the portal: cut, the admin does it on the portal.
- A wrong number of twelve digits: the shop cannot know it.
