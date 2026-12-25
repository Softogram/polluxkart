# Test plan: E14-04 An admin packs an order, then ships it with a courier and a tracking number

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2026-12-25).**
Ticket: #149 (E14-04).
Design: [../low-level/issue-149-pack-and-ship.md](../low-level/issue-149-pack-and-ship.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Fake inbox:** Mailpit, which keeps every email that the local shop sends, so a test can read it.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock, and packed and shipped over HTTP by an admin who has the code, as the page does (`Shipping`).
The shop's tax settings are complete in these tests (`TaxSettingsPage.complete`), and the invoices take this financial year's numbers by the shop's own clock, one after another in the shared test database, because an invoice can never be deleted.
Every test of shipping uses the same prefix, because a year keeps the prefix of its first invoice.
A test of many requests at once sends them with `Browser.atOnce`, in several rounds.
A test of a failure (`ShipFailuresTest`) puts stand-ins in front of the real `InvoiceApi`, `ShippingApi` and `InventoryApi`: each does the real work and then fails once with the database's own error, as a lost answer looks.
It has a Spring context of its own for that.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `ShippingInvoiceTest` and `ChargeTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `./mvnw -B verify` in `api/` |
| Integration | `PackAndShipTest`, `ShipRacesTest`, `ShipFailuresTest` and `InvoicedOrdersCheckTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helpers `Shipping` and `ShipRequestRows` there; the race of a ship and a cancel in `AdminCancelRacesTest` there; `ShipmentsTest` in `api/app/src/test/java/com/polluxkart/shipping/`; `InvoicesTest` in `api/app/src/test/java/com/polluxkart/invoice/internal/` | the same |
| Shared rules | `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `OrderMoveRulesTest` (the tables' rules), `AdminOrdersTest` (the fields of the answer), `OrderConfirmationTest` (the fields of the shopper's), `DataExportTest` and `DataExportsTest`, `ContractSamples` with `ServiceContractsTest`, and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `AdminPack.test.tsx`, `AdminShip.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `words.test.ts` beside them, `OrderDetail.test.tsx` of the shopper's order page, `web/src/lib/admin-ship.test.ts` and `web/src/lib/orders.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-ship.spec.ts`, and `web/e2e/admin-orders.spec.ts`, whose confirmed order now has "Mark as packed" too | `make ci-e2e` |

## The rules (unit)

| Id | Case | Expected |
|---|---|---|
| U1 | The invoice of an order with one rate, a delivery fee and a fee for cash (`ShippingInvoiceTest`) | Each line of goods as stored; one line for each fee; the sums are the order's |
| U2 | Goods of two rates and a delivery fee | Two lines of the fee, one for each rate, whose sums are the stored fee's value and taxes to the paisa |
| U3 | A fee of nothing, and a fee whose share of one rate is nothing | No line for it |
| U4 | A stored fee whose taxes do not split as the quote split them | Refused with an exception; no `IssueInvoice` |
| U5 | `Charge.partsOf` for many fees and lines (`ChargeTest`) | The parts add up to `Charge.of` of the same fee, to the paisa |
| U6 | Which moves stay possible once shipping began: the answer for admins, not the table of moves, which stays as it is (S13 and F4) | Only `SHIPPED` |
| U7 | A line of goods with its share of a coupon | The share stands on its line, the line is taxed on what is left, and the invoice's discount is the shares together |

## Packing and shipping (integration, `PackAndShipTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | An admin packs a confirmed order | `200` with the number and the moment; `PACKED`, one history row by the admin, one audit entry; the units still held; no email |
| P2 | Each status but `CONFIRMED` as `from` of a pack | `409 illegal_transition`; nothing changed |
| P3 | A pack of an order that a shopper cancelled since | `409 order_status_changed` |
| P4 | A pack repeated with its key, after the order was shipped | The first answer |
| S1 | An admin ships a packed order paid online | `200` with the invoice's number, the courier, the number and the link; `SHIPPED` with one history row by the admin; one invoice; one shipment with the courier and the tidy number; the reservation `CONSUMED`, on hand and held both lower by the quantity; one email with the link and the invoice's number |
| S2 | A packed order in cash, with a fee for cash and a delivery fee | As S1; the invoice has the fees as lines; the email names the amount to keep ready |
| S3 | Each status but `PACKED` as `from` of a ship, also `CONFIRMED` and `CANCELLED` | `409 illegal_transition`; nothing read, nothing changed |
| S4 | A ship of an order that an admin cancelled since its page showed it packed | `409 order_status_changed`; no request, no invoice |
| S5 | No courier, no tracking number, a number of spaces, one of 41 signs, no key, no `from` | `400` with the field; no request, no invoice, no shipment |
| S6 | An unknown courier, and a hidden one | `404 courier_not_found`, `409 courier_hidden`; nothing changed |
| S7 | The tax settings lack the signature, or name another state | `409 invoice_settings_incomplete` or `invoice_state_changed`; no request; the order can still be cancelled |
| S8 | The same key with another courier or number | `400 move_key_reused`; nothing changed |
| S9 | Another key with another parcel after the request | `409 order_being_shipped` while packed, `409 order_status_changed` once shipped |
| S10 | An admin's cancel of an order whose shipping began | `409 order_being_shipped`; the order stays packed and can be shipped |
| S11 | A courier without a tracking page | The shipment and the email have no link, and name the courier and the number |
| S12 | The courier's tracking page is changed after the shipment | The answers of the order and a later email show the new link |
| S13 | The answer of one order for admins: confirmed, packed, packed with a request, shipped | `allowedMoves` as the design says; `shipRequest` and `shipment` only when they exist; no `refundIfCancelledPaise` once shipping began |
| S14 | The shopper's own order once shipped, and before | `shipment` with the courier, number and link, and null before |
| S15 | A shopper, a stranger and an admin without the code, on both addresses | `403`, `401`, `403`; nothing changed |

## Two at once (integration, `ShipRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten ships with one key at once, five rounds | One request, invoice, shipment, sale, move and email each round; every answer the same |
| R2 | Ten ships with ten keys and ten parcels at once, five rounds | One request each round; nine `409 order_being_shipped` or `order_status_changed`; one of everything |
| R3 | Ten ships with ten keys and the same parcel, five rounds | Ten `200` with one invoice number; one of everything |
| R4 | A ship and an admin's cancel of the same packed order at once, ten rounds (`AdminCancelRacesTest`, its R3, over HTTP since #149) | Exactly one wins each round; a cancelled order has no invoice, no shipment, its units back; a shipped one has one of each; the cancel that lost answers `order_being_shipped` or `order_status_changed` |
| R5 | Many orders shipped at once | Invoice numbers one after another, without a gap |

## A failure, then again (integration, `ShipFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | The answer of the invoice is lost, and the admin presses again with the same key | One invoice, the same number; then everything once |
| F2 | The answer of the shipment is lost; again with the same key | One shipment |
| F3 | The answer of the sale is lost; again with the same key | The units fall once |
| F4 | The move fails; "Finish shipping" with a new key and the same parcel | One invoice, one shipment, one sale, one move by the admin who began, one email |
| F5 | The server stopped after the request, before the invoice | The page's "Finish shipping" does all four steps |
| F6 | After each failure, before it is finished | The order stays `PACKED` with its request; a cancel is refused |
| F7 | The settings change after the request and before the invoice | The ship answers `invoice_settings_incomplete`; the request stays; after the settings are complete, "Finish shipping" ships it |
| F8 | The order's units were given back before it ships | The ship answers `500`; the order stays `PACKED` with its request and its invoice; nothing leaves the shelf; no email |

## The daily check (integration, `InvoicedOrdersCheckTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | An invoice whose shipping stopped before the move, an hour later | One line `invoice_without_shipped_order` with the invoice's and the order's numbers; the count is one |
| D2 | The same, younger than an hour | Not named |
| D3 | Shipped, delivered and other orders that left | Not named |
| D4 | More invoices than one page | Every one is read, each once |
| D5 | After "Finish shipping" | Not named any more |
| D6 | A page of invoices that holds the invoice it was asked to begin after | The check stops with an exception, instead of reading for ever and counting twice |

## Shipments and invoices (integration)

| Id | Case | Expected |
|---|---|---|
| H1 | `record` twice with one key (`ShipmentsTest`) | One shipment, the same answer |
| H2 | `record` of a second shipment for an order with another key | Refused; one shipment |
| H3 | `pk_app` changes or deletes a shipment or a ship request | Refused by the database |
| H4 | A ship request for an order that is not packed, written straight into the table | Refused by `ship_requests_of_packed_orders` |
| H5 | A move to `SHIPPED` without a request, or with another key; a cancel with one (`OrderMoveRulesTest`) | Refused by `order_status_history_shipped_as_asked` and `order_status_history_shipping_began` |
| H6 | `requireIssuable` with complete settings, incomplete ones, another state (`InvoicesTest`) | Nothing, `invoice_settings_incomplete`, `invoice_state_changed`; no invoice issued |
| H7 | `invoicesAfter` from nothing and from a number, across two financial years | Every invoice once, in the order of their numbers |
| H8 | A move to `SHIPPED` through `OrderStates.move` with another key than its request's, or with no request (`OrderMovesTest`) | Refused by the code before the database; nothing changed |

## The email (`EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | The shipped email with a link, in text and HTML | Subject, courier, number, the link, the invoice's number, the lines, and "See your order" |
| E2 | Without a link, and for an order in cash | No link, the sentence to ask the courier; the amount to keep ready |

## The website (component)

| Id | Case | Expected |
|---|---|---|
| W1 | "Mark as packed" from `allowedMoves`, its dialog, and the key | Shown only while `PACKED` is allowed; one key for each dialog; the page loads again and says it is packed |
| W2 | "Ship this order": the courier list, the fields, what is missing | Shown while `SHIPPED` is allowed and no request exists; only offered couriers; each missing field says so and goes on its own change; nothing sent without both |
| W3 | A refusal | Its sentence; `order_status_changed`, `illegal_transition`, `order_being_shipped` and `courier_hidden` load the page again; a 4xx closes the dialog, except a refused tracking number, which stands under its field |
| W4 | An unfinished request | The sentence with when, the courier and the number, and "Finish shipping", which sends them with a new key |
| W5 | No courier offered | A sentence and a link to the couriers, no button |
| W6 | Once shipped, on the admin's and the shopper's pages | The courier, the number and "Follow your parcel" ("Follow the parcel" for an admin), which opens in a new tab; no link for a courier without a tracking page |
| W7 | Every new error code | A sentence in `explain.ts` |

## In a real browser (`admin-ship.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin packs and ships a cash order on a phone, an iPhone and a laptop | The page shows the parcel; the shopper's email in the fake inbox has the tracking link, which leads to the courier's page; the shopper's page shows it; `look()` passes on every page |
| B2 | Another admin ships the same order with another parcel | The refusal's sentence, and the page shows the order shipped |

## Planted mistakes

Planted in a throw-away copy with `mutate.py` and `mutate_web.py`; the results are in "Seen failing" below once run.

## Seen failing

To be filled in once run.
