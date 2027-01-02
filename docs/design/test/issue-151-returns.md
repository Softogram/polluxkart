# Test plan: E14-06 Returns: a return asked for, and declined

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-28).**
Ticket: #151 (E14-06).
Design: [../low-level/issue-151-returns.md](../low-level/issue-151-returns.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Return window:** the days after delivery in which a return may be asked for: 7, counted in days of India.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock, packed, shipped and delivered over HTTP as the admin's page does it (`Delivering`, #150).
An admin records a return and declines it over HTTP, as the page does, with an admin who has the code (`Returning`).
The shop's clock is fixed by each test, so a test can stand on the window's last second.
A test of many requests at once sends them with `Browser.atOnce`, in five rounds.
The emails are written by listeners after the move is saved, so every check of an email waits for them.
An order that an older test needs at `RETURN_REQUESTED` without its email is walked there by `OrderWalk`, which writes the move and its reason in one transaction and publishes no event (`ReturnRequestRows`).

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `ReturnWindowTest` and `TransitionsTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `make ci-heavy` |
| Integration | `ReturnsTest`, `ReturnsRacesTest` and `ReturnsFailuresTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Returning` there | the same |
| Tables and settings | `ReturnTablesTest` and `ReturnSettingsTest` there, and `SettingsTest` in `api/app/src/test/java/com/polluxkart/` | the same |
| Emails | `EmailTemplatesTest` in `api/notification/` | the same |
| Shared rules | `AdminOrdersTest` and `OrderConfirmationTest` (the fields of the answers), `DeliveredTest` D9 (a delivered order offers an admin the request), `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `ServiceContractsTest`, and the older tests that walk an order to `RETURN_REQUESTED` | the same |
| Website | `AdminAskReturn.test.tsx`, `AdminDeclineReturn.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `OrderDetail.test.tsx` of the shopper's order, `web/src/lib/orders.test.ts`, `web/src/lib/dates.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-return.spec.ts`, and `web/e2e/admin-deliver.spec.ts` for the buttons of a delivered order | `make ci-heavy` |

## The window (unit)

| Id | Where | Case | Expected |
|---|---|---|---|
| U1 | `ReturnWindowTest` | Delivered on 2 January, 7 days | The last day is 9 January; open at 23:59:59 IST that day, closed at 00:00:00 IST on 10 January |
| U2 | `ReturnWindowTest` | Delivered at midnight and at half past midnight IST, which are still the day before in UTC | The days are counted from the day in India |
| U3 | `ReturnWindowTest` | 1 day, 30 days, and 0 days | One day and thirty; 0 is refused |
| U4 | `ReturnWindowTest` | Each of the three reasons | Told to the shopper's email as itself |
| U5 | `ReturnSettingsTest`, `SettingsTest` | The setting at 1, 7 and 30; at -1, 0 and 31; `POLLUXKART_RETURNS_DAYS` far out of range | Accepted; refused; the server does not start |
| U6 | `TransitionsTest` | The table of moves | `DELIVERED` to `RETURN_REQUESTED` by an admin only; the events of both moves name the move |

## Asking and declining (integration, `ReturnsTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | An admin records a return of a delivered order in cash, with a note | `200` with the number and the moment; `RETURN_REQUESTED`, one history row by the admin with the note, one audit entry; one row of the reason; one email that names the reason and not the note; no money, no stock, no credit note moved |
| R2 | Each of the three reasons | Kept as itself; the email says it in the shopper's words |
| R3 | The same press again; the same key with another reason, with another note; the key of another move | The first answer and everything once; `400 move_key_reused` three times; nothing changed |
| R4 | Each status but `DELIVERED` as `from`; an order that is still shipped, with `from` `DELIVERED`; a number that no order has | `409 illegal_transition`; `409 order_status_changed`; `404 order_not_found`; nothing changed |
| R5 | No `from`, no reason, an unknown reason, a note of 501 characters, no key | `400`; nothing changed |
| R6 | A shopper, a stranger, an admin without the code, for both addresses | `403`, `401`, `403`; nothing changed |
| R7 | Delivered seven days ago just after midnight IST; delivered eight days ago just before midnight IST (since #455, delivered today and the shop moved forward to those moments, because a delivery is never written on a day before it left) | Recorded on its last day; `409 return_window_over`, and the admin's answer no longer offers the move |
| R8 | A key that asked within the window, sent again after it; a new key then; a shop with a setting of 1 day, today and the day after next | The first answer; `409 return_window_over`; open today, over the day after next |
| R9 | An admin declines with a reason | `200`; `DELIVERED` again, the move keeps the reason as its note; one email "Why: " with the reason; the window still counts from the first delivery |
| R10 | A decline without a reason, of spaces alone; from `DELIVERED`; the same press again | `400 move_note_needed`; `409 illegal_transition`; the first answer |
| R11 | Declined, then asked for again within the window | A second request with its own reason and its own email; the admin's answer names the newest |
| R12 | The shopper's answer before delivery, delivered, while the return waits, after the window | `returnLastDay` only while delivered and open; the history has each move |
| R13 | The shopper's copy of their data (#166) | The return's reason in the field `reason` of its history, beside an admin's cancel reason |
| R14 | An order paid online is asked to return and declined | The same as in cash; its payment stays `CAPTURED` |
| R15 | Delivered seven days ago, asked to return and declined today; asked again today, and tomorrow (since #455, delivered today, and the shop moved forward) | The admin's answer still names today as the last day; recorded today; `409 return_window_over` tomorrow, although the decline made it delivered again today |

## At the same moment (integration, `ReturnsRacesTest`)

| Id | Case | Expected |
|---|---|---|
| X1 | Ten requests with one key at once, five rounds | One move, one reason, one email; every answer the same |
| X2 | Ten requests with ten keys and different reasons at once, five rounds | One move; nine `409 order_status_changed`; the reason kept is the winner's |
| X3 | Ten declines with ten keys at once, five rounds | One decline; nine `409 order_status_changed`; one email |
| X4 | A decline and a new request at once, after a first request, five rounds | The decline always wins; the request is told the order moved, or asks again with its own email once it is delivered |

## When something fails (integration, `ReturnsFailuresTest`)

Each listener is called on the test's own thread, with moves written by `Returning`, so that no other listener of the shop takes part.

| Id | Case | Expected |
|---|---|---|
| F1 | The email of a request meets a notification service that fails | Nothing written; the next try writes the email once |
| F2 | The same for the email of a decline | The same, with the admin's reason |
| F3 | Each listener gets its event twice, the second time an hour later | One email each |
| F4 | The shopper deleted the account since (#167) | No email, and the listener succeeds |
| F5 | An event of a move that is no return asked for, or a decline without a reason | `IllegalStateException`; nothing written |

## The tables (integration, `ReturnTablesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | A move to `RETURN_REQUESTED` without a reason, with two, or with an unknown one | Refused when the transaction ends, `order_status_history_return_asked_why`; refused, by the primary key; refused, `return_requests_reason_known` |
| T2 | A reason for another move of the order, for another order's request, for a move that is not there | Refused, `return_requests_of_a_request`, and by the foreign key |
| T3 | A move to `RETURN_REQUESTED` by the shopper, written in the history by hand | Refused, `order_status_history_move_allowed` |
| T4 | The running shop changes or deletes a reason | Refused |

## The emails (`EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| W1 | The email of a return asked for, for each reason, in both forms | The subject, the reason in the shopper's words, the way back at the shop's cost, the order's lines |
| W2 | The email of a decline whose reason looks like HTML | The reason as text in both forms, escaped in the HTML |

## The website (component, `pnpm test`)

| Id | Where | Case | Expected |
|---|---|---|---|
| W3 | `dates.test.ts` | A day as the API names it | "9 January 2027", the same wherever the server is |
| W4 | `orders.test.ts` | The shopper's line with and without `returnLastDay` | The sentence of the design; nothing |
| W5 | `words.test.ts` | "The return" of a delivered order, open and closed; of a return asked for; of other statuses | The sentences of the design; nothing |
| W6 | `page.test.tsx` | The admin's page of a delivered order, open and closed; of a return asked for; of a packed order | "The return" with its sentence; the button that the API allows, and no other; no "Mark as delivered" for a return that waits; nothing of a return before delivery |
| W7 | `OrderDetail.test.tsx` | The shopper's page with and without `returnLastDay` | The line under where it stands; nothing |
| A1 | `AdminAskReturn.test.tsx` | An order whose `allowedMoves` holds `RETURN_REQUESTED`; delivered after its window; shipped; waiting for its return | The button, then nothing three times |
| A2 | `AdminAskReturn.test.tsx` | Open the dialog | The order's number, the last day, the email and the cost, the three reasons, a note of at most 500 characters |
| A3 | `AdminAskReturn.test.tsx` | Confirm without a reason | Nothing sent; the field says so; the message goes once a reason is chosen |
| A4 | `AdminAskReturn.test.tsx` | Confirm each reason, with and without a note | One request with the dialog's key, `from`, the reason and the note; the page reloads; "The return is recorded as asked for." until the order takes another step |
| A5 | `AdminAskReturn.test.tsx` | Two presses, a press after no answer, a new dialog after a refusal | One request; the same key and body; a new key and empty fields |
| A6 | `AdminAskReturn.test.tsx` | `return_window_over`, `order_status_changed`, `illegal_transition`, `move_key_reused` | The dialog closes; the first three reload the page; each shows its sentence once |
| D1 | `AdminDeclineReturn.test.tsx` | An order that waits for its return; delivered; shipped; returned | The button, then nothing three times |
| D2 | `AdminDeclineReturn.test.tsx` | Open the dialog | The order's number, that the shopper reads why, a field of at most 500 characters |
| D3 | `AdminDeclineReturn.test.tsx` | Confirm without a reason, and with spaces alone | Nothing sent; the field says so until something is written |
| D4 | `AdminDeclineReturn.test.tsx` | Confirm | One request with the key, `from` and the reason as the note; the page reloads; "The return is declined." until the order takes another step |
| D5 | `AdminDeclineReturn.test.tsx` | Two presses, a press after no answer, a new dialog after a refusal | One request; the same key and body; a new key and an empty field |
| D6 | `AdminDeclineReturn.test.tsx` | `order_status_changed`, `illegal_transition`, `move_note_needed` | The dialog closes; the first two reload the page; each shows its sentence once |

## In a real browser (`admin-return.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An order in cash is delivered; the shopper's page names the last day; an admin records a return without a reason, then with one and a note, then declines it without a reason, then with one that looks like HTML | The dialogs say what is missing; the page says each step, "The return" and "What happened" follow; the shopper gets both emails, the second with the reason as text; the shopper's page says the return waits, then that it was not accepted, and names the last day again |
| B2 | Another tab declines the return while this page still offers the decline | `order_status_changed`; the page shows the order delivered, with one decline in its history |

Each page passes `look()`: no problem of axe, no line in the console, no text below the contrast floor, nothing too wide.
`admin-deliver.spec.ts` sees "Record a return asked for" beside "Record the cash" once the order is delivered.

## Seen failing

Every test above ran and passed on this laptop, one test class or file at a time.
The browser tests of this ticket and of every page that it changed ran against the branch's own shop, one browser at a time: 33 passed, and the photos on a phone and a laptop showed each step right.
Then 104 planted mistakes were tried one at a time in a throw-away copy of the branch: 58 in the API, in groups that ran only the test classes of their files, and 46 in the website.
99 made a test fail at once, one of them only the type check.
Among them: a request or a decline with a new key, the reason written again on a repeat, the window counted in UTC, a day longer or a second shorter, the shop's setting not read, each email left out or keyed by the order, the reason of another move in the email, the reason as markup, a dialog that keeps the last one's fields, a message that stands for ever, and each rule of the table taken away.

**One was not noticed at first, and now has a test:**

- **The window counted from the newest move to `DELIVERED`,** which after a decline is the decline: R9 delivers and declines on the same fixed moment, so both windows were one. R15 delivers seven days before the decline, and the request of the next day is now refused.

**Two showed code that never changes what happens, which is taken out:**

- "Record a return asked for" asked for the status `DELIVERED` beside `allowedMoves`, but only a delivered order may move to `RETURN_REQUESTED`, so the API's list alone decides.
- "The return" asked for the status `RETURN_REQUESTED` beside `returnAsked`, which the API names only while the order waits for its return.

**The first run of the whole backend on GitHub found one older test out of date:** `DeliveredTest` D9 (#150) said that a delivered order offers an admin no move, because "only the shopper asks a return". It now expects the request, and passes here.

**Two cannot be noticed:**

- The request sent with the status `DELIVERED` written out, in place of the status that the page showed: the button stands only for a delivered order, so both are the same.
- "Decline the return" without its check of `allowedMoves`: the API allows a decline of every return asked for, so only its status decides today. The check stays, so that the page follows the API if #401 ever refuses a decline.
