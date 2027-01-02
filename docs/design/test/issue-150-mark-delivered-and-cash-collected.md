# Test plan: E14-05 An admin marks a shipped order delivered, and records the cash of a cash order as collected

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25).**
Ticket: #150 (E14-05).
Design: [../low-level/issue-150-mark-delivered-and-cash-collected.md](../low-level/issue-150-mark-delivered-and-cash-collected.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock, and shipped over HTTP as the admin's page ships it, with a real invoice and a real parcel (`Shipping`, #149).
An admin marks it delivered and records its cash over HTTP, as the page does, with an admin who has the code (`Delivering`).
A test of many requests at once sends them with `Browser.atOnce`.
The listeners run after the move is saved, so every check of what follows waits for them.
An order that a test needs at a status that no address reaches yet, such as a return that was asked for, is walked there by `OrderWalk`, which writes a move to `DELIVERED` without its event, because its made-up orders have no parcel.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `CashCollectionTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `./mvnw -B verify` in `api/` |
| Integration | `DeliveredTest`, `CashCollectedTest` and `DeliveredRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Delivering` there | the same |
| Tables | `ShipmentsTest` in `api/app/src/test/java/com/polluxkart/shipping/`, and `CashCollectionTablesTest` in `api/app/src/test/java/com/polluxkart/order/internal/` | the same |
| Shared rules | `OneWayToMoveAnOrderTest`, `AdminOrdersTest` (the fields of the answer), `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `DataExportTest`, and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `AdminDeliver.test.tsx`, `AdminCash.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `web/src/lib/orders.test.ts`, `web/src/lib/api/explain.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-deliver.spec.ts`, with the steps that it shares with `admin-ship.spec.ts` in `web/e2e/orders.ts` | `make ci-heavy` |

## The rule (unit, `CashCollectionTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | `mayRecord` for every way to pay, every payment status and every order status | True exactly for cash, `COD_PENDING`, and `DELIVERED`, `RETURN_REQUESTED` or `RETURNED` |

## Delivered (integration, `DeliveredTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | A shipped order in cash | `200` with the number and the moment; `DELIVERED`, one history row by the admin, one audit entry naming the admin; the parcel `DELIVERED` at the move's moment; one email "was delivered" with the moment in India (since #455 the day that the admin gave, and the answer and the history carry that day too); the payment still `COD_PENDING`, and the admin's answer says the cash may be recorded |
| D2 | A shipped order paid online | `DELIVERED`; the parcel marked; one email; the payment still `CAPTURED`; the cash may not be recorded |
| D3 | Each status but `SHIPPED` as `from`, also `RETURN_REQUESTED`, also for a number that no order has | `409 illegal_transition`; nothing changed |
| D4 | A packed order, with `from` `SHIPPED` | `409 order_status_changed`; nothing changed |
| D5 | No `from`, an unknown `from`, no key; since #455 (F1 of its plan) no `deliveredOn`, a day that does not exist, a word, a full moment | `400`; nothing changed |
| D6 | No such number | `404 order_not_found` |
| D7 | A shopper, a stranger, an admin without the code | `403`, `401`, `403`; nothing changed |
| D8 | The same key again after the delivery; the key that packed the order | The first answer and still one move and one email; `400 move_key_reused` |
| D9 | The admin's answer of a shipped and of a delivered order | `allowedMoves` `DELIVERED` and `RTO`, then none; no cash recorded |
| D10 | The shopper's answer of the delivered order | `DELIVERED`, with the move in its history, and since #455 its day of delivery |

## When something fails (integration, `DeliveredTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | The parcel's listener meets a shipping service that answers as if its database went away, on the test's own thread | The order stays `DELIVERED`, the parcel on its way; the next try marks it at the move's moment |
| F2 | Both listeners get `OrderDelivered` twice, on the test's own thread | The parcel keeps the first moment; one email |
| F3 | The parcel's listener gets an order that has no parcel | `IllegalStateException`; nothing written |

## Cash collected (integration, `CashCollectedTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | A delivered cash order | `200` with the number and the moment; `COD_COLLECTED`; one collection with the key, the admin and the moment; one audit entry `ORDER_CASH_COLLECTED` by the admin, the payment status from `COD_PENDING` to `COD_COLLECTED`; still `DELIVERED`; the admin's answer names who and when, and no longer offers it |
| C2 | The same key again | The first answer; one collection, one audit entry |
| C3 | Another key afterwards | `409 cash_collected_already`; nothing changed |
| C4 | A delivered order paid online | `409 not_paid_in_cash`; nothing changed |
| C5 | A cash order that is confirmed, packed, shipped, sent back or cancelled | `409 order_not_delivered`; nothing changed |
| C6 | A cash order whose return was asked for, and one whose return was accepted | `200`; collected |
| C7 | The key that recorded another order's cash | `400 cash_key_reused`; nothing changed |
| C8 | No such number; a shopper, a stranger, an admin without the code; no key | `404 order_not_found`; `403`, `401`, `403`; `400` |
| C9 | The service with a clock finer than a microsecond, and the same key again | The moment cut to the microsecond, and the repeat the same |

## At the same moment (integration, `DeliveredRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten "Mark as delivered" at once with one key, five rounds | One move, one parcel marked, one email; ten equal answers |
| R2 | Ten keys at once | One move; nine `409 order_status_changed` |
| R3 | Ten "Record the cash" at once with one key, five rounds | One collection, one audit entry; ten equal answers |
| R4 | Ten keys at once | One collection; nine `409 cash_collected_already` |
| R5 | A delivery and a collection of the same shipped order at once, ten rounds | The order delivered each time; the cash recorded only after the delivery, or refused with `order_not_delivered`, never recorded for a shipped order |
| R6 | A collection that waits for the order's row, held by another transaction that moves the order to delivered | It waits (`pg_stat_activity` shows a lock), then reads what the other did, and records the cash |

## The tables (integration, `ShipmentsTest` and `CashCollectionTablesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | A parcel on its way changed to `DELIVERED` with a moment | Allowed |
| T2 | `DELIVERED` without a moment, a moment without `DELIVERED`, an unknown status | Refused by `shipments_delivered_when` and `shipments_status_known` |
| T3 | A delivered parcel changed again, to another moment or back on its way; a change of its courier, number, key, order or moment of shipping | Refused by `shipments_only_move_on` |
| T4 | `markDelivered` twice, for an order without a parcel, and with a moment finer than a microsecond | The first moment stays and both answers are the same; `IllegalStateException`; the moment cut to the microsecond, where the driver would round it |
| T5 | A collection of an order paid online, of a cash order that is shipped, of one whose cash is not `COD_PENDING` | Refused by `cash_collections_of_delivered_cash_orders` |
| T6 | A second collection of an order, a key twice; a change or a delete by the running shop | Refused by the primary key and `cash_collections_key_once`; no right to change or delete |
| T7 | An order's payment status set to `COD_COLLECTED` without its collection, and `COD_COLLECTED` set back to `COD_PENDING` | Refused by `orders_cash_collected_as_recorded` |

## Shared rules

| Id | Case | Expected |
|---|---|---|
| S1 | The statements of the shop's code that change an order (`OneWayToMoveAnOrderTest`) | Six; the sixth sets `COD_COLLECTED` only for a cash order at its shopper |
| S2 | The fields of the admin's answer (`AdminOrdersTest`) | `mayRecordCash` and `cashCollection` beside the others |
| S3 | The admin sweep (`WhoMayCallWhatTest`, `RequestRulesTest`) | Both addresses only for an admin with the code |
| S4 | The email's example (`EmailTemplatesTest`) | Its subject names the order, its text the moment in India, and the order's lines |
| S5 | The shopper's copy (`DataExportTest`) | A delivered parcel names its moment of delivery |
| S6 | The shop's right to write an order's payment status (`OrderMoveRulesTest` D1) | It writes the status that the order has, because collected cash needs its record now |

## The website

| Id | Case | Expected |
|---|---|---|
| W1 | An order whose `allowedMoves` holds `DELIVERED` | "Mark as delivered" when it is `SHIPPED`; none when its return was asked for, and none for any other order |
| W2 | The dialog of an order in cash, and of one paid online | Its title names the order; for cash it names the amount that the courier collects and says to record it once paid |
| W3 | "Mark as delivered" in the dialog | One request with the dialog's key and the status that the page showed; the page refreshes and says "The order is delivered." |
| W4 | No answer, then a second press | The same key |
| W5 | `order_status_changed` and `illegal_transition` | The sentence of `explain.ts`, and the page refreshes |
| W6 | An order whose `mayRecordCash` is true, and one where it is false | "Record the cash" only for the first; its dialog names the order and the amount |
| W7 | "Record the cash" in the dialog, and a second press after no answer | One request with the dialog's key, and the same key again; the page refreshes and says "The cash is recorded." |
| W8 | `cash_collected_already`, `order_not_delivered`, `not_paid_in_cash` | The sentence of `explain.ts`, and the page refreshes |
| W9 | The payment's line in admin (`words.test.ts`, `page.test.tsx`) | A delivered cash order: the amount to come from the courier; once recorded: collected, with who and when |
| W10 | "The parcel" of a delivered order (`orders.test.ts`, `page.test.tsx`) | "Delivered by ...", for the admin and the shopper |
| W11 | The shopper's payment line of a delivered cash order (`orders.test.ts`) | "Paid in cash on delivery.", recorded or not |
| W12 | The four new codes (`explain.test.ts`), and the words of `ORDER_CASH_COLLECTED` in the history of changes | A sentence for each, with no digit; words and a group |
| W13 | The page built as the server builds it (`addresses.test.ts`) | It asks only the API's addresses that it asked before |

## In a browser (`admin-deliver.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An order in cash, packed and shipped through the admin's addresses, is marked delivered on its page and its cash recorded, on a phone and a laptop | Each dialog names the order; after each the page says so; "The parcel" says delivered; the shopper's email "was delivered" is in the inbox; the shopper's page says delivered and paid in cash; `look()` passes on each page |
| B2 | Another tab recorded the cash while this page still offers it | `cash_collected_already`'s sentence; the page loads the order again, with who recorded it and no button |

## Seen failing

Every test above ran and passed on this laptop, one test class or file at a time.
Then 73 planted mistakes were tried one at a time in a throw-away copy of the branch: 40 in the API, in groups that ran only the test classes of their files, and 33 in the website.
67 made a test fail at once.

**Five were not noticed at first, and each now has a test:**

- **The parcel's moment not cut to the microsecond** (`Shipments.markDelivered`): the database driver rounds a finer moment to the nearest microsecond instead. T4 now marks a parcel with a moment of nanoseconds.
- **The cash's moment not cut to the microsecond** (`CashCollections.record`): this Mac's clock gives no finer moment, so no test could see it. C9 builds the service with a clock that does.
- **"Mark as delivered" for any shipped order, whatever the API allows:** W1 now has a shipped order whose `allowedMoves` lacks `DELIVERED`.
- **"The order is delivered." staying after the order moved on:** W3 now loads the page with the return asked for, and the news is gone.
- **One key for every dialog of the cash:** W7 now presses again after a refusal, and the second dialog has its own key.

**The first run of the whole backend on GitHub found an older test that broke the new rule:** `OrderMoveRulesTest` D1 showed the right to write a payment status by setting a confirmed cash order's to `COD_COLLECTED`, which `orders_cash_collected_as_recorded` now refuses. It writes the status that the order has (S6).

**The second run found an older test that failed by chance,** not from #150: `WebsiteNewsTest` could end while the website was still being told of its last change, and that late news then arrived inside the next test, which counts what the website heard. It was seen here too: the news of `itHearsNothingOfASaveWithoutAChange` was still on its way when the test ended. Each test of that class now waits until the website has heard the news of the test before it.

**The third run found two more older tests that failed by chance,** `CreditNotesTest` C7 (#157) and `InvoicesTest` I5 (#155). Each waited for the event of its last paper and took that to mean the events before it had arrived, but each event is heard on a thread of its own, in any order. Both failures were made to happen here by delaying the first paper's event. Each test now waits for every event it reads, and counts what was published for a repeat and for a failure, which is written with the paper and needs no waiting. A planted second event for a repeat is still noticed at once.
#178 fixed the same two tests the same way and merged first (#393), so its version is the one kept.

**One cannot be noticed,** because the page already makes it impossible: delivering always from `SHIPPED`, since the button stands only for a shipped order.
