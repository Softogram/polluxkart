# Test plan: E14-09 Returns: accepting a returned order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29).**
Ticket: #401 (E14-09).
Design: [../low-level/issue-401-accept-returns.md](../low-level/issue-401-accept-returns.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Stand-in for Razorpay:** the shop's own copy of Razorpay's interface for tests (#78), which really keeps payments and refunds.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock, paid through the stand-in for Razorpay when it is paid online, shipped and delivered over HTTP as the admin's page does it, with a real invoice and a consumed reservation (`Delivering`, #150), and asked to return over HTTP (`Returning`, #151).
An admin accepts the return over HTTP, as the page does, with an admin who has the code (`Accepting`).
A test of many requests at once sends them from a pool of threads behind one gate, in several rounds, as #152's do.
The listeners run after the move is saved, so every check of what follows waits for them.
An order that an older test needs at `RETURNED` without what follows is walked there by `OrderWalk.acceptQuietly`, which records the cash of an order in cash first, then writes the move, the record of its check and the cash owed, in one transaction, and publishes no event.
A test of moves that writes the move to `RETURNED` itself writes the same rows with the helper `ReturnedRows`.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `UnitsCheckTest` (renamed from `SentBackCheckTest`) and `MayAcceptTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `make ci-heavy` |
| Integration | `ReturnAcceptTest`, `ReturnAcceptFailuresTest` and `ReturnAcceptRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Accepting` there | the same |
| Tables | `ReturnAcceptTablesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, and `StockReturnedTest` in `api/app/src/test/java/com/polluxkart/inventory/` | the same |
| Shared rules | `AdminOrdersTest` (the fields of the answer), `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `EmailTemplatesTest` in `api/notification/`, `ServiceContractsTest` (the email crosses a service's edge), `OneWayToMoveAnOrderTest` (the statements that write an order), `LeavingShoppersTest`, `ReservationRulesTest` and `ReservationsTest`, and the older tests that walk an order to `RETURNED` | the same |
| Website | `AdminAcceptReturn.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `web/src/lib/orders.test.ts`, `web/src/lib/api/explain.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-accept-return.spec.ts`, with the steps that it shares in `web/e2e/orders.ts` | `make ci-heavy` |

## The rules (unit)

| Id | Where | Case | Expected |
|---|---|---|---|
| U1 | `UnitsCheckTest` | Every unit of two lines back | Accepted; nothing written off; a note is allowed and not needed |
| U2 | `UnitsCheckTest` | One unit of a line of two back, the other line none | Accepted with 1 and 0 back, 1 and the whole quantity written off, with a note |
| U3 | `UnitsCheckTest` | The same without a note, and with a note of spaces | `write_off_note_needed` |
| U4 | `UnitsCheckTest` | One number fewer than lines, one more, none | `units_back_invalid` |
| U5 | `UnitsCheckTest` | A number below 0, one above its line's quantity, and none at all | `units_back_invalid` |
| U6 | `MayAcceptTest` | Each way to pay with each payment status | Online always; in cash only with its cash collected |

## Accepting (integration, `ReturnAcceptTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | A delivered order paid online, asked to return, every unit back | `200` with the number and the moment; `RETURNED`, one history row by the admin, one audit entry naming the admin; one credit note `RETURNED` of the order's invoice; the reservation `RETURNED`, one movement `RETURN` of the units, `on_hand` back to what it was before the sale; one refund of the whole total, delivery included, with the reason `RETURNED`; the payment `REFUND_PENDING` and then `REFUNDED`; one email "We have accepted the return" naming the amount; the parcel stays `DELIVERED` |
| A2 | A delivered order in cash, its cash recorded | `RETURNED`; the payment `REFUND_PENDING` at once, in the move's transaction; the credit note and the units as in A1; no refund through Razorpay; the email names the total in cash and says it is paid back to a UPI ID or bank account within 7 working days |
| A3 | A delivered order in cash, its cash not recorded | `409 cash_not_recorded`; nothing changed: still `RETURN_REQUESTED` and `COD_PENDING`, no record of the check, no event; `allowedMoves` has no `RETURNED`; once the cash is recorded, the same key is accepted |
| A4 | A line of two units with one written off, and a note | One movement `RETURN` of 1; the record says 1 back and 1 written off; the move carries the note; the admin's answer shows both |
| A5 | Every unit written off | No movement; the reservation `RETURNED`; the stock as after the sale |
| A6 | Each status but `RETURN_REQUESTED` as `from`, also for a number that no order has | `409 illegal_transition`; nothing changed |
| A7 | A return declined since the page showed it, with `from` `RETURN_REQUESTED` | `409 order_status_changed`; nothing changed |
| A8 | No `from`, no `unitsBack`, an unknown `from`, a note of 501 characters, no key | `400`; nothing changed |
| A9 | Too few numbers, a number above the quantity, a write-off without a note | `400 units_back_invalid`, `400 units_back_invalid`, `400 write_off_note_needed`; nothing changed |
| A10 | No such number | `404 order_not_found` |
| A11 | A shopper, a stranger, an admin without the code | `403`, `401`, `403`; nothing changed |
| A12 | The same key again; the same key with other units; the same key with another note; the key that asked for the return | The first answer and everything once; `400 move_key_reused` three times, nothing changed |
| A13 | The admin's answer while the return waits and after it, online and in cash | `refundIfReturnedPaise` the total online and in cash while `RETURNED` is allowed, then null; `allowedMoves` empty after; `returned` with each line; `creditNoteNumber` once issued; the words of the payment |
| A14 | The shopper's answer of the returned order | `RETURNED`, the move in its history without its note and at the move's moment, the credit note's number |
| A15 | An order paid twice (#144) is accepted | Only the payment that the order kept is refunded, and the email names that amount |
| A16 | An order of two lines accepted with the first line all written off and the second all back, then the same press again, then the same key with the numbers swapped | The admin's answer names each line's own numbers in the order of the lines; the first answer again; `400 move_key_reused` |
| A17 | A return declined, asked for again, and accepted | One record of the check; one credit note, one refund and one email "accepted", beside the two emails of the requests and the one of the decline |

## When something fails (integration, `ReturnAcceptFailuresTest`)

Each listener is called on the test's own thread with the order's own event, so that no other listener of the shop takes part, and its publication stays open until the test hands it on.

| Id | Case | Expected |
|---|---|---|
| F1 | The credit note's listener meets an invoice service that fails | No credit note; the next try issues one |
| F2 | The listener of the units meets an inventory that fails | The reservation stays `CONSUMED`; the next try brings the units back once |
| F3 | The refund's listener meets a payment service that fails after it asked for the refund | One refund; the next try asks with the same key and makes no second one |
| F4 | Every listener gets the event twice | One credit note, one movement, one refund, one email |
| F5 | The listener of the units gets an order whose parcel came back undelivered (`SENT_BACK`) | Nothing written; an error line, and no failure that would be tried again for ever |
| F6 | The email's listener gets the event after the shopper deleted the account (#167), in `LeavingShoppersTest` A2 with every other listener that writes to a shopper | No email, and no failure that would be tried again for ever |
| F7 | The move fails after the record of the check and the cash were written | Nothing stays: no record, the payment `COD_COLLECTED`, no event |

## At the same moment (integration, `ReturnAcceptRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten presses with one key at once, five rounds | One move, one record of the check, one credit note, one movement, one refund, one email; every answer the same |
| R2 | Ten keys at once, five rounds | One move; nine `409 order_status_changed` |
| R3 | "Accept" and "Decline" at once, five rounds | Exactly one of the two wins; the other gets `409 order_status_changed`; only the winner's email |
| R4 | "Accept" of a cash order and "Record the cash" at once, five rounds | The cash is recorded each time; the accept either went on (`RETURNED`, `REFUND_PENDING`) or got `409 cash_not_recorded` (`RETURN_REQUESTED`, `COD_COLLECTED`); never `RETURNED` with cash that is not owed |
| R5 | An accept of a cash order that waits for the lock of "Record the cash", held by the test | It reads the cash after the lock, and goes on once the cash is committed |

## The tables (integration)

| Id | Where | Case | Expected |
|---|---|---|---|
| T1 | `ReturnAcceptTablesTest` | A row for an order that is not `RETURNED` | Refused, `returned_lines_of_an_order_returned` |
| T2 | `ReturnAcceptTablesTest` | Units below 0 or above the line's quantity, and a line that the order does not have | Refused, `returned_lines_within_the_line`, and by the foreign key |
| T3 | `ReturnAcceptTablesTest` | A move to `RETURNED` without a row for each line, and one that writes a unit off without a note | Refused when the transaction ends, `order_status_history_return_checked` |
| T4 | `ReturnAcceptTablesTest` | The running shop changes or deletes a row | Refused |
| T5 | `ReturnAcceptTablesTest` | A cash order moved to `RETURNED` with its payment `COD_COLLECTED`; a cash order `REFUND_PENDING` that is not `RETURNED`; `COD_PENDING` written to `REFUND_PENDING` | Refused, `orders_cash_owed_when_returned` for the first two, and `orders_cash_owed_as_collected` for the last and for `REFUNDED` before `REFUND_PENDING`; owed cash written back to `COD_COLLECTED` is refused by `orders_cash_collected_as_recorded` |
| T6 | `StockReturnedTest` | `takeBack` of a consumed reservation, twice | `DONE` both times; one movement `RETURN` for each version with units back |
| T7 | `ReservationsTest` | `takeBack` of an active, a committed, a released and a sent-back reservation; `sendBack` of a returned one | `NOT_ALLOWED` with its status; nothing written |
| T8 | `StockReturnedTest` | A list that leaves out a version, names another, or names more units than it holds | `IllegalArgumentException`; nothing written |
| T9 | `StockReturnedTest` | A movement `RETURN` written by hand for an order whose reservation is not `RETURNED`, or above its units; a movement `RTO` for a returned one | Refused, `stock_movements_back_as_sent` |
| T10 | `ReservationsTest` | A reservation `RETURNED` moved anywhere, and one that is not consumed moved to `RETURNED` | Refused, `stock_reservations_one_way` |

## Shared rules

| Id | Where | Expected |
|---|---|---|
| X1 | `WhoMayCallWhatTest`, `RequestRulesTest` | The new address is an admin's, with the code |
| X2 | `AdminOrdersTest` | The exact list of fields of the answer, with the two new ones |
| X3 | `EmailTemplatesTest` | The email in both forms, online and in cash |
| X4 | `ReservationRulesTest` | Every move of a reservation from `RETURNED`, and the new move from every status |
| X5 | `ReturnsTest` and every older test that reads the moves of a return asked for | `RETURNED` is offered beside `DELIVERED`, except for an order in cash whose cash is not recorded |
| X6 | `OrderMovesTest`, `OrderMoveRulesTest`, `CashCollectedTest`, `CashCollectionTablesTest` and every older test that walks an order to `RETURNED` | Still pass, with the quiet walk; a returned order in cash has its cash recorded, so no second record of it is allowed |

## The website (component, `pnpm test`)

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `AdminAcceptReturn.test.tsx` | An order waiting for its return whose `allowedMoves` holds `RETURNED`; one that does not; one that is not `RETURN_REQUESTED` | The button, then none, then none |
| W2 | `AdminAcceptReturn.test.tsx` | Open the dialog | Why the shopper asked; a field for each line, empty; the money of an online order and of a cash order |
| W3 | `AdminAcceptReturn.test.tsx` | An empty field; a number above the quantity; fewer units back without a note | Nothing sent; the field says what is missing; the message goes once it is filled |
| W4 | `AdminAcceptReturn.test.tsx` | Confirm | One request with the dialog's key, `from`, `unitsBack` in the order of the lines and the note; the page reloads; "The return is accepted." in the status region |
| W5 | `AdminAcceptReturn.test.tsx` | A second press after no answer, a new dialog | The same key, then a new one |
| W6 | `AdminAcceptReturn.test.tsx` | `order_status_changed`, `cash_not_recorded` | The dialog closes; both reload the page; each shows its sentence |
| W7 | `AdminAcceptReturn.test.tsx` | A cash order waiting for its return whose cash may still be recorded | No button, and the line that the cash is recorded first |
| W8 | `page.test.tsx` | A returned order | What came back of each line; the credit note beside the invoice; the cash line for a cash order |
| W9 | `words.test.ts`, `orders.test.ts` | Each sentence of a returned order | As the design says |
| W10 | `explain.test.ts`, `addresses.test.ts` | The new code; the fixture of the page | A sentence; the page builds |

## In a real browser (`admin-accept-return.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin delivers an order paid online, records a return asked for, and accepts it with one unit written off and a note | The page says the return is accepted, names the credit note, shows what came back; the shopper's page says "Returned" and that the refund started; the email is in the local inbox |
| B2 | The same with an order in cash: first without its cash recorded, then after "Record the cash" | No button and the line about the cash first; then accepted; the shopper's page says that the cash is paid back |
| B3 | Two admins: the second presses after the first declined | `order_status_changed`, and the page shows where the order stands |

Each page passes `look()`: no problem of axe, no line in the console, no text below the contrast floor, nothing too wide.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches.
Then 92 planted mistakes, one at a time in a throw-away copy of the branch: 62 in the API and 30 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.

- **83 made a test fail at once.** Among them: any status accepted, a new key for each press, the note not kept, a repeat with other units answered, the record of the check written twice, no cash owed, cash not recorded accepted, the cash read before the lock (R5), no credit note or one that says the courier brought it back, every unit back on sale, no refund, the payment paid twice refunded too, a new key for each refund or email, every rule of the two tables (T1 to T10), and each sentence of the email.
- **4 more failed once the test that guards them ran too,** which the first run of their group left out: the two conditions of the statement that owes the cash (`OneWayToMoveAnOrderTest` pins its text, and the database refuses the same), the credit note's reason (the first try named a reason that does not exist, so it did not compile), and an email to a shopper who deleted the account (F6, in `LeavingShoppersTest`).
- **2 failed after two new tests of the dialog:** a write-off with a note of spaces alone is sent, and the note has no limit (W2, W3).
- **1 showed a guard that repeats another's answer, and it is taken out:** the restock listener refused an empty record of the check, which the database never holds, and which the inventory refuses anyway.
- **3 cannot be noticed,** because they change nothing that can happen: the dialog sends `RETURN_REQUESTED` itself instead of the order's status, which the dialog shows only then; one refund key for every payment of an order, which gives back one payment at most, because a second one goes back by itself as paid twice (#144); and the email names the order's total instead of the sum given back, which is the same sum.

The browser tests ran on GitHub with the heavy checks.
They could not run on this laptop's own shop first, on 2026-12-29, because Docker's disk was full: the database of the shop did not start.
