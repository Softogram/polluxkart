# Test plan: E14-08 An admin cancels an order, with a refund

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2026-12-25).**
Ticket: #153 (E14-08).
Design: [../low-level/issue-153-admin-cancels-with-refund.md](../low-level/issue-153-admin-cancels-with-refund.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78. In the API's tests it sends no message by itself, so a test posts each message to the shop when it wants.
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, with real stock: a cash order through the checkout, or an online order that holds a real reservation and is paid at the stand-in (`Cancelling`, `Paying`).
An admin cancels over HTTP, as the page does, with an admin who has the code.
A test of many requests at once sends them with `Browser.atOnce`.
The listeners run after the cancel is saved, so every check of what follows waits for them (`Paying.awaitListeners`).

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `TransitionsTest` and `CancellationsRuleTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `./mvnw -B verify` in `api/` |
| Integration | `AdminCancelsTest`, `AdminCancelRacesTest` and `AdminCancelFailuresTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Cancelling` there | the same |
| Shared rules | `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `OrderMovesTest` and `OrderMoveRulesTest` (the reason of a move), `AdminOrdersTest` (the fields of the answer), `ShopperCancelsTest` C17, `LatePaymentsTest` B5, `DataExportTest`, and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `AdminCancel.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-cancel.spec.ts` | `make ci-e2e` |

## The rule and the email (unit)

| Id | Case | Expected |
|---|---|---|
| U1 | Who must give a reason, for every move and mover (`TransitionsTest`) | Exactly an admin's move to `CANCELLED` |
| U2 | A `Move` with a reason for any other move (`TransitionsTest`) | Refused when it is built |
| U3 | What a person's cancel gives back (`CancellationsRuleTest`) | The taken attempts less those paid twice, in their order; none for none |
| U4 | What the shopper is told of each reason (`CancellationsRuleTest`) | One `Why` of the email for each reason; suspected fraud is `COULD_NOT_CONFIRM` |
| U5 | `byTheShop()` for each mover (`TransitionsTest`) | True for the shop's own cancel only |

## An admin cancels (integration, `AdminCancelsTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | A confirmed order paid online | `200` with the number and the moment; `CANCELLED`, one history row by the admin with the note and the reason, one audit entry naming the admin; the reservation `RELEASED`; one full refund with `keyOf(move, attempt)` and one at the stand-in; the order ends `REFUNDED`; one email with the reason's words and the amount, never the note |
| A2 | A packed order in cash | `CANCELLED`; the committed units back on the shelf; no refund; one email that says nothing is to be paid |
| A3 | Each status that an admin may not cancel from, as `from`, also for a number that no order has | `409 illegal_transition`; nothing changed, nothing read |
| A4 | A shipped order, with `from` `PACKED` | `409 order_status_changed`; nothing changed |
| A5 | No reason, an unknown reason, no note, a note of spaces, a note of 501 characters, no key, no `from` | `400`; nothing changed |
| A6 | No such number | `404 order_not_found` |
| A7 | A shopper, a stranger, an admin without the code | `403`, `401`, `403`; nothing changed |
| A8 | The same key with another reason, and with another note | `400 move_key_reused`; nothing changed |
| A9 | A repeat with the key, after the order was refunded | The first answer; still one move, one refund, one email |
| A10 | An order paid twice: the second payment went back by itself | One refund by the cancel, of the payment that the order kept; the email names one total |
| A11 | Each reason's email | The first line of the design's table; the note in none |
| A12 | The answer of one order for admins: confirmed online and paid, packed in cash, shipped, paid twice | `allowedMoves` as the table says; `refundIfCancelledPaise` the total, 0, 0 for shipped, and one total for paid twice; each history step with its reason |
| A13 | The coupon of a cancelled order | Its use is given back |

## At the same moment (integration, `AdminCancelRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten requests at once with one key, five rounds | One move, one release, one refund, one email; ten equal answers |
| R2 | Ten keys at once | One move; nine `409 order_status_changed` |
| R3 | A cancel and a ship of the same packed order at once, ten rounds | Exactly one of the two in each round: the other is `order_status_changed`; a cancelled order refunded once, a shipped one never |
| R4 | A cancel that waits for the order's row, held by another transaction that packs the order | It waits (`pg_stat_activity` shows a lock), and then reads what the other did: `409 order_status_changed` |

## When something fails (integration, `AdminCancelFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | The refund fails after the move is saved | The order stays `CANCELLED`, the listener's event stays open; handed to it again, the same key makes one refund at the stand-in |
| F2 | The refund listener runs twice, on the test's own thread | One refund; the second answer is the same refund |
| F3 | The release's event comes twice, on the test's own thread | The units go back once |
| F4 | The email's event comes twice, of a cancel for suspected fraud | One email in the outbox, which says only that the shop could not confirm the order |

## The tables (integration, `OrderMoveRulesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | A history row with an unknown reason | Refused by `order_status_history_reason_known` |
| T2 | An admin's cancel without a reason, a shopper's cancel with one, an admin's pack with one | Refused by `order_status_history_reason_of_an_admins_cancel` |

## The website

| Id | Case | Expected |
|---|---|---|
| W1 | An order whose `allowedMoves` holds `CANCELLED` | "Cancel this order" under the details; none for any other |
| W2 | The dialog of an order paid online, and of one in cash | Its title names the order; it says the amount that goes back, or that nothing goes back |
| W3 | "Cancel the order" without a reason or a note | Nothing sent; the dialog says what is missing |
| W4 | A reason and a note | One request with the dialog's key, the status that the page showed, the reason and the note; the page refreshes and says "The order is cancelled." |
| W5 | No answer, then a second press | The same key |
| W6 | `order_status_changed` and `illegal_transition` | The sentence of `explain.ts`, and the page refreshes |
| W7 | The history of an admin's cancel | "Why:" with the reason's words, and the note under it |
| W8 | The words of every reason (`words.test.ts`) | One for each, with no digit |
| W9 | The page is built as the server builds it (`addresses.test.ts`) | It asks only the API's two addresses |

## In a browser (`admin-cancel.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin cancels a paid order on a phone and a laptop | The dialog names the order and the amount; after "Cancel the order" the page says it is cancelled; the stand-in has exactly one refund of the payment; the shopper's email names the reason; `look()` passes on each page |
| B2 | Another tab cancelled the order while this page still shows it confirmed | `order_status_changed`'s sentence; the page loads the order again, with the other tab's reason and no button |

## Seen failing

Filled in when the planted mistakes have run.
