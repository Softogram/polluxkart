# Test plan: E14-07 A parcel that comes back to the shop undelivered (RTO, return to origin)

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-27).**
Ticket: #152 (E14-07).
Design: [../low-level/issue-152-returned-to-origin.md](../low-level/issue-152-returned-to-origin.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Stand-in for Razorpay:** the shop's own copy of Razorpay's interface for tests (#78), which really keeps payments and refunds.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock, paid through the stand-in for Razorpay when it is paid online, and shipped over HTTP as the admin's page ships it, with a real invoice, a real parcel and a consumed reservation (`Delivering`, #150).
An admin records that it came back over HTTP, as the page does, with an admin who has the code (`SendingBack`).
A test of many requests at once sends them with `Browser.atOnce`, in several rounds.
The listeners run after the move is saved, so every check of what follows waits for them.
An order that an older test needs at `RTO` without what follows is walked there by `OrderWalk.sendBackQuietly`, which writes the move and the record of its check in one transaction and publishes no event, because its made-up orders have no parcel, invoice or consumed stock.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `SentBackCheckTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `make ci-heavy` |
| Integration | `SentBackTest`, `SentBackFailuresTest` and `SentBackRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `SendingBack` there | the same |
| Tables | `SentBackTablesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, `ShipmentsTest` in `api/app/src/test/java/com/polluxkart/shipping/`, and `StockSentBackTest` in `api/app/src/test/java/com/polluxkart/inventory/` | the same |
| Shared rules | `AdminOrdersTest` (the fields of the answer), `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `DataExportTest`, `EmailTemplatesTest` in `api/notification/`, and the older tests that walk an order to `RTO` | the same |
| Website | `AdminSendBack.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `web/src/lib/orders.test.ts`, `web/src/lib/api/explain.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-send-back.spec.ts`, with the steps that it shares in `web/e2e/orders.ts` | `make ci-heavy` |

## The check (unit, `SentBackCheckTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | Every unit of two lines back | Accepted; nothing written off; a note is allowed and not needed |
| U2 | One unit of a line of two back, the other line none | Accepted with 1 and 0 back, 1 and the whole quantity written off, with a note |
| U3 | The same without a note, and with a note of spaces | `write_off_note_needed` |
| U4 | One number fewer than lines, one more, none | `units_back_invalid` |
| U5 | A number below 0, and one above its line's quantity | `units_back_invalid` |

## Coming back (integration, `SentBackTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | A shipped order paid online, every unit back | `200` with the number and the moment; `RTO`, one history row by the admin, one audit entry naming the admin; the parcel `SENT_BACK` at the move's moment; one credit note `SENT_BACK` of the order's invoice; the reservation `SENT_BACK`, one movement `RTO` of the units, `on_hand` back to what it was before the sale; one refund of the whole total, delivery included, with the reason `SENT_BACK`; the payment `REFUND_PENDING` and then `REFUNDED`; one email "came back to us" naming the amount |
| S2 | A shipped order in cash | `RTO`; the parcel, the credit note and the units as in S1; no refund; the payment stays `COD_PENDING`; the email says that there is nothing to pay; the cash may never be recorded (`409 order_not_delivered`); the shopper's open cash orders go down by one |
| S3 | A line of two units with one written off, and a note | One movement `RTO` of 1; the record says 1 back and 1 written off; the move carries the note; the admin's answer shows both |
| S4 | Every unit written off | No movement; the reservation `SENT_BACK`; the stock as after the sale |
| S5 | Each status but `SHIPPED` as `from`, also for a number that no order has | `409 illegal_transition`; nothing changed |
| S6 | A delivered order, with `from` `SHIPPED` | `409 order_status_changed`; nothing changed |
| S7 | No `from`, no `unitsBack`, an unknown `from`, a note of 501 characters, no key | `400`; nothing changed |
| S8 | Too few numbers, a number above the quantity, a write-off without a note | `400 units_back_invalid`, `400 units_back_invalid`, `400 write_off_note_needed`; nothing changed |
| S9 | No such number | `404 order_not_found` |
| S10 | A shopper, a stranger, an admin without the code | `403`, `401`, `403`; nothing changed |
| S11 | The same key again; the same key with other units; the same key with another note; the key that shipped the order | The first answer and everything once; `400 move_key_reused` three times, nothing changed |
| S12 | The admin's answer of a shipped and of a come-back order, online and in cash | `refundIfSentBackPaise` the total, or 0 in cash, while `RTO` is allowed, then null; `allowedMoves` empty after; `sentBack` with each line; `creditNoteNumber` once issued |
| S13 | The shopper's answer of the come-back order | `RTO`, the move in its history without its note and at the move's moment, the parcel as it left, the credit note's number |
| S14 | An order paid twice (#144) comes back | Only the payment that the order kept is refunded, and the email names that amount |
| S15 | An order of two lines comes back with the first line all back and the second all written off, then the same press again, then the same key with the numbers swapped | The admin's answer names each line's own numbers in the order of the lines; the first answer again; `400 move_key_reused` |

## When something fails (integration, `SentBackFailuresTest`)

Each listener is called on the test's own thread, with the move written by `OrderWalk.sendBackQuietly`-like steps that publish no event, so that no other listener of the shop takes part.

| Id | Case | Expected |
|---|---|---|
| F1 | The parcel's listener meets a shipping service that fails as if its database went away | The order stays `RTO`, the parcel on its way; the next try marks it at the move's moment |
| F2 | The credit note's listener meets an invoice service that fails | No credit note; the next try issues one |
| F3 | The listener of the units meets an inventory that fails | The reservation stays `CONSUMED`; the next try brings the units back once |
| F4 | The refund's listener meets a payment service that fails after it asked for the refund | One refund; the next try asks with the same key and makes no second one |
| F5 | Every listener gets the event twice | One parcel mark with the first moment, one credit note, one movement, one refund, one email |
| F6 | The parcel's listener gets an order whose parcel was delivered, or that has none | `IllegalStateException`; nothing written |
| F7 | The email's listener gets the event after the shopper deleted the account (#167), in `LeavingShoppersTest` A2 with every other listener that writes to a shopper | No email, and no failure that would be tried again for ever |

## At the same moment (integration, `SentBackRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten presses with one key at once, five rounds | One move, one record of the check, one credit note, one movement, one refund, one email; every answer the same |
| R2 | Ten keys at once, five rounds | One move; nine `409 order_status_changed` |
| R3 | "Came back" and "Mark as delivered" at once, five rounds | Exactly one of the two wins; the other gets `409 order_status_changed`; the parcel follows the winner |

## The tables (integration)

| Id | Where | Case | Expected |
|---|---|---|---|
| T1 | `SentBackTablesTest` | A row for an order that is not `RTO` | Refused, `sent_back_lines_of_an_order_back` |
| T2 | `SentBackTablesTest` | Units below 0 or above the line's quantity, and a line that the order does not have | Refused, `sent_back_lines_within_the_line`, and by the foreign key |
| T3 | `SentBackTablesTest` | A move to `RTO` without a row for each line, and one that writes a unit off without a note | Refused when the transaction ends, `order_status_history_sent_back_checked` |
| T4 | `SentBackTablesTest` | The running shop changes or deletes a row | Refused |
| T5 | `ShipmentsTest` | A parcel on its way comes back with its moment; then is delivered, comes back again, or changes another column | The first allowed; the others refused, `shipments_only_move_on` |
| T6 | `ShipmentsTest` | A delivered parcel comes back; a parcel `SENT_BACK` without a moment, or with one while on its way | Refused, `shipments_only_move_on` and `shipments_sent_back_when` |
| T7 | `StockSentBackTest` | `sendBack` of a consumed reservation, twice | `DONE` both times; one movement `RTO` for each version with units back |
| T8 | `StockSentBackTest` | `sendBack` of an active, a committed, a released reservation | `NOT_ALLOWED` with its status; nothing written |
| T9 | `StockSentBackTest` | A list that leaves out a version, names another, or names more units than it holds | `IllegalArgumentException`; nothing written |
| T10 | `StockSentBackTest` | A movement `RTO` written by hand for an order whose reservation is not `SENT_BACK`, or above its units | Refused, `stock_movements_back_as_sent` |
| T11 | `StockSentBackTest` | A reservation `SENT_BACK` moved anywhere, and one that is not consumed moved to `SENT_BACK` | Refused, `stock_reservations_one_way` |

## Shared rules

| Id | Where | Expected |
|---|---|---|
| X1 | `WhoMayCallWhatTest`, `RequestRulesTest` | The new address is an admin's, with the code |
| X2 | `AdminOrdersTest` | The exact list of fields of the answer, with the three new ones |
| X3 | `DataExportTest` | The shipments of the copy have `sentBackAt` |
| X4 | `EmailTemplatesTest` | The email in both forms, online and in cash |
| X5 | `OrderMovesTest`, `CashCollectedTest`, `CashCollectionTablesTest` and every older test that walks an order to `RTO` | Still pass, with the quiet walk |

## The website (component, `pnpm test`)

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `AdminSendBack.test.tsx` | A shipped order whose `allowedMoves` holds `RTO`; one that does not; one that is not `SHIPPED` | The button, then none, then none |
| W2 | `AdminSendBack.test.tsx` | Open the dialog | A field for each line, filled with its quantity; the money of an online order and of a cash order |
| W3 | `AdminSendBack.test.tsx` | Fewer units back without a note; a number above the quantity | Nothing sent; the field says what is missing; the message goes once it is filled |
| W4 | `AdminSendBack.test.tsx` | Confirm | One request with the dialog's key, `from`, `unitsBack` in the order of the lines and the note; the page reloads; "The parcel is recorded as come back." in the status region |
| W5 | `AdminSendBack.test.tsx` | A second press after no answer, a new dialog | The same key, then a new one |
| W6 | `AdminSendBack.test.tsx` | `order_status_changed`, `units_back_invalid` | The dialog closes; the first reloads the page; each shows its sentence |
| W7 | `page.test.tsx` | A come-back order | "Came back with ..." for the parcel; what came back of each line; the credit note beside the invoice; the cash line for a cash order |
| W8 | `words.test.ts`, `orders.test.ts` | Each sentence of a come-back order | As the design says |
| W9 | `explain.test.ts`, `addresses.test.ts` | The two new codes; the fixture of the page | A sentence each; the page builds |

## In a real browser (`admin-send-back.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin ships an order paid online, records it back with one unit written off and a note | The page says it came back, names the credit note, shows what came back; the shopper's page says "Back with us" and that the refund started; the email is in the local inbox |
| B2 | The same with an order in cash, every unit back | No money goes back; the shopper's page says there is nothing to pay |
| B3 | Two admins: the second presses after the first | `order_status_changed`, and the page shows where the order stands |

Each page passes `look()`: no problem of axe, no line in the console, no text below the contrast floor, nothing too wide.

## Seen failing

Every test above ran and passed on this laptop, one test class or file at a time.
The browser tests of this ticket and of every page that it changed ran against the branch's own shop, one browser at a time: 27 passed.
Then 86 planted mistakes were tried one at a time in a throw-away copy of the branch: 53 in the API, in groups that ran only the test classes of their files, and 33 in the website.
83 made a test fail at once.
Among them: the move with a new key, the rows written again on a repeat, each listener left out or given another moment, key or reason, a delivered parcel come back, every unit or no unit back on sale, a second payment refunded twice, and each rule of the three tables taken away.

**One was not noticed at first, and now has a test:**

- **What came back read in another order than the lines'** (`SentBackLines.of`, sorted by the units back): S3 sent one unit back of each line, so both orders were the same. S15 sends the first line all back and the second all written off, and the admin's answer and a repeat of the same press now see it.

**One showed code that never runs, which is taken out:** the news "The parcel is recorded as come back." was to go once the order moved on, but an order that came back never moves on (`RTO` is an end). The dialog now shows its news as long as the page.

**One cannot be noticed,** because the page makes it impossible: recording always from `SHIPPED`, since the button stands only for a shipped order.

**The first run of the whole backend on GitHub failed one older test, as it was built to:** `ReservationRulesTest` walks every move of a reservation from every status, generated from the two enums, so a new status fails there until somebody says what each move does from it. It had no answers for `SENT_BACK` and the move `SEND_BACK`. It was seen failing here too, and now has them, from the table of `issue-123-stock-reservations.md`, which has them too: commit and consume of a reservation that came back are repeats, a release is not allowed, and `sendBack` moves only from `CONSUMED`. No other test of the 3,098 failed.

**Taking in #167 (a shopper deletes their account, #395) found one more case:** since then `ShoppersApi.contactOf` answers nothing for a deleted account, and the email's listener would have failed on it and been tried again for ever. F7 was seen failing so, and the listener now writes nothing then, as the others do. The three database changes of #152 took numbers above #167's and then above #160's (`V20261227180000` to `V20261227182000`), so that none counts as out of order.

**The second run on GitHub failed two tests of #167, through the order of the test classes alone:** they share one database, and with the new classes `AccountDeletionTest` ran later than before, after classes that leave hundreds of failed events behind.
The job `event_retry` hands on 50 at once, the oldest first, so D9's email waited behind them; and the events that it gave up are `ABANDONED`, which `awaitEveryListener` waited for in vain.
It was seen failing here so, after a throw-away class that left 60 old failed events: D9 failed, and the three tests after it that wait for every listener timed out.
`AccountDeletionTest` now empties the table of events before each test, as `DurableEventsTest` does (#160 took the same lines into development first), and passes after the same class; the three waits on that table (`AccountDeletionTest`, `IdentityIntegrationTest`, `Paying`) count an `ABANDONED` event as finished, as it is.

**The third run on GitHub failed `HealthTest.whoIsSignedInLearnsThatTheShopIsDown`, which passed in the two before:** the request after `door.shut()` still reached the database and answered `unauthenticated`, not `service_unavailable`.
The test's `DatabaseDoor` closed the connections that it knew of and then cleared its list, which forgot those that came in meanwhile, while the pool of the program was opening new ones; such a connection stayed open through the next `shut`.
The new `DatabaseDoorTest` opens 300 connections through the door while it is opened again and again, then shuts it: 23 still answered, in each of three runs. Now each connection leaves the list only as the door closes it, and none answers, in three runs out of three; `HealthTest` passes too.
