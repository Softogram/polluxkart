# Test plan: E14-10 Returns: paying back the cash of a returned order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29).**
Ticket: #402 (E14-10).
Design: [../low-level/issue-402-cash-paid-back.md](../low-level/issue-402-cash-paid-back.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test of one part of a page in a made-up browser (jsdom), with a stand-in for the API.
- **Browser test:** Playwright drives real Chrome and Safari on a phone and a laptop against the whole shop in containers (`make up`).
- **Payback:** the cash of a returned order sent back to its shopper from the shop's bank, by hand, and recorded by an admin.
- **Listener:** code that acts on an event after the change that published it is saved, and is tried again until it succeeds.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order of the integration tests is placed as a shopper places one, paid in cash, shipped and delivered over HTTP as the admin's page does it, its cash recorded, asked to return and accepted over HTTP (`Accepting`, #401).
Its payment is then `REFUND_PENDING`: the cash is owed.
An admin records the payback over HTTP, as the page does, with an admin who has the code (`PayingBack`).
A test of many requests at once sends them from a pool of threads behind one gate, in several rounds, as #401's do.
The listeners run after the payback is saved, so every check of what follows waits for them.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `CashPaybackRulesTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `make ci-heavy` |
| Integration | `CashPaybackTest`, `CashPaybackFailuresTest` and `CashPaybackRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helpers `PayingBack` and `FailingAtTheEnd` there | the same |
| Tables | `CashPaybackTablesTest` in `api/app/src/test/java/com/polluxkart/order/internal/` | the same |
| Shared rules | `AdminOrdersTest` (the fields of the answer), `WhoMayCallWhatTest` and `RequestRulesTest` (the admin sweep), `EmailTemplatesTest` in `api/notification/`, `OneWayToMoveAnOrderTest` (the statements that write an order), `ReturnAcceptTablesTest`, `LeavingShoppersTest`, `AccountDeletionTest`, `DataExportTest` and `DataExportsTest` | the same |
| Website | `AdminCashPayback.test.tsx` and `page.test.tsx` in `web/src/app/admin/orders/[number]/`, `web/src/app/admin/orders/words.test.ts`, `web/src/lib/api/explain.test.ts`, `web/src/app/(shop)/(account)/account/delete/page.test.tsx`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-accept-return.spec.ts`, with the steps that it shares in `web/e2e/orders.ts` | `make ci-heavy` |

## The rules (unit, `CashPaybackRulesTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | Every way to pay with every payment status and every status of an order | Only a returned order in cash at `REFUND_PENDING` may have a payback |
| U2 | Details typed with spaces at their ends and the codes in small letters | Kept trimmed; the IFSC and the reference in capitals; the UPI ID as typed |
| U3 | An amount of 0; a field that the way needs and lacks; one of the other way; one out of its form | Refused, and no refusal names what was typed |
| U4 | A second press with the same details after trimming; with another amount, UPI ID, reference or way; the same after the details were forgotten | The same press, then four other presses; once forgotten, the same amount, way and reference are the same press |
| U5 | A record forgotten that still holds a UPI ID; one kept that holds none | Refused |

## Paying back (integration, `CashPaybackTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | The whole cash of a returned order paid back by UPI | `200` with the number and the moment; one payback with where it went; the payment `REFUNDED`; one audit entry `ORDER_CASH_PAID_BACK` by the admin, with one change of the payment from `REFUND_PENDING` to `REFUNDED`; one email that names the amount, "by UPI" and the bank's reference; the UPI ID in no event, audit entry, email or log line |
| P2 | A bank transfer, typed with spaces at the ends and in small letters | Kept trimmed, the IFSC and the reference in capitals; the email says "by bank transfer" and names neither the account nor the IFSC |
| P3 | An order in cash that is placed, delivered with its cash recorded, asked to return, came back undelivered or was cancelled; an order paid online and returned | `409 cash_not_owed` five times, then `409 not_paid_in_cash`; nothing changed |
| P4 | A paisa less, a rupee more, a tenth of the total, and one paisa | `400 payback_amount_wrong` each time; nothing changed; the same key then records the whole total |
| P5 | The same key again, also with spaces at the ends of the UPI ID; the same key with another amount, way, UPI ID or reference, or for another order; another key | The first answer and everything once; `400 payback_key_reused` five times; `409 cash_paid_back_already` |
| P6 | Each field missing, out of its form or of the other way; a way that does not exist; no key; a key that is not a UUID | `400 validation_failed` with the field, or `400`; nothing changed |
| P7 | No such number | `404 order_not_found` |
| P8 | A shopper, a stranger, an admin without the code | `403`, `401`, `403`; nothing changed |
| P9 | The shopper deletes the account while the cash is owed, and again after the payback | Refused first, with the money coming back; allowed after; the UPI ID, account number and IFSC forgotten at the deletion's moment; the amount, the way, the reference, the admin and the moment stay; another shopper's payback keeps its details; the admin's answer says when they were forgotten; a log line names how many |
| P10 | The shopper's copy of their data (#166) | The payback in `cashPaybacks` with where it went; another shopper's copy holds nothing of it |
| P11 | The admin's answer before and after the payback, and of an order paid online | `mayRecordPayback` true while the cash is owed, then false; `cashPayback` with its exact fields once recorded; one more query for that order alone |
| P12 | The shopper's own order after the payback | `REFUNDED`, and nothing of where the money went |

## When something fails (integration)

Each listener is called on the test's own thread with the order's own event, so that no other listener of the shop takes part.

| Id | Where | Case | Expected |
|---|---|---|---|
| F1 | `CashPaybackFailuresTest` | The email's listener meets a notification service that fails | No email; the payback and `REFUNDED` stay; the next try writes one email, and a third writes none |
| F2 | `CashPaybackFailuresTest` | The email's listener gets the event twice; the forgetting's listener gets the deletion twice | One email; the details forgotten once, at the first moment |
| F3 | `LeavingShoppersTest` A2 | The email's listener gets the event after the shopper deleted the account (#167), with every other listener that writes to a shopper | No email, and no failure that would be tried again for ever |
| F4 | `CashPaybackFailuresTest` | The transaction of the payback fails at its end, after everything was written | Nothing stays: no payback, the payment `REFUND_PENDING`, no audit entry, no event; the same key records it afterwards |

## At the same moment (integration, `CashPaybackRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Ten presses with one key at once, five rounds | One payback, one change of the payment, one audit entry, one email; every answer the same |
| R2 | Ten admins at once, each with their own key and their own UPI ID, five rounds | One payback; nine `409 cash_paid_back_already`; the payback holds the winner's UPI ID |
| R3 | Two presses that arrive while a payback of the same order holds its lock, one with that payback's key and one with another | Both wait for the lock; the first gets the payback that it waited for, and the second `409 cash_paid_back_already` |

## The tables (integration, `CashPaybackTablesTest`)

Each statement is sent as `pk_app`, the login of the running shop, straight to the database, and breaks one rule only.
T4b is sent as the tables' owner (`TableOwner`), to reach the rule that stands behind the shop's rights.

| Id | Case | Expected |
|---|---|---|
| T1 | A payback of an order paid online, or in cash that is delivered, waits for its return or was cancelled; an amount other than the total | Refused, `cash_paybacks_of_owed_cash`, then `cash_paybacks_of_the_whole_cash` |
| T2 | A payback by UPI without its UPI ID or with an account; a bank transfer without its IFSC or with a UPI ID; another way; each field out of its form | Refused, `cash_paybacks_go_somewhere`, `cash_paybacks_way_known` and `cash_paybacks_in_form` |
| T3 | A second payback of an order; a key used twice; the running shop changes what was sent or deletes a row | Refused, by the primary key, `cash_paybacks_key_once`, and for want of the right |
| T4 | One detail forgotten alone; the moment alone; another place; a second forgetting; a detail brought back | Refused, `cash_paybacks_only_forget`; forgetting all together once is allowed, and the rest stays |
| T4b | As the tables' owner, which may change every column: a change of what was sent, in the same statement as the forgetting | Refused, `cash_paybacks_only_forget`; the forgetting alone is allowed |
| T5 | A cash order written to `REFUNDED` without its payback, and with it | Refused, `orders_cash_paid_back_as_recorded`; then allowed |

## Shared rules

| Id | Where | Expected |
|---|---|---|
| X1 | `WhoMayCallWhatTest`, `RequestRulesTest` | The new address is an admin's, with the code |
| X2 | `AdminOrdersTest` | The exact list of fields of the answer, with the two new ones |
| X3 | `EmailTemplatesTest` | The email in both forms, by UPI and by bank transfer; the email of a deleted account names the details among what goes |
| X4 | `OneWayToMoveAnOrderTest` | Eight statements write an order; the new one sets only the payment, and only for an owed cash order |
| X5 | `ReturnAcceptTablesTest` T5 | Owed cash written to `REFUNDED` by hand is refused without its payback |
| X6 | `DataExportTest`, `DataExportsTest` | The copy of an account's data has the part `cashPaybacks`, empty for an account without one |
| X7 | `AccountDeletionTest` | The account's `deleted_at` is the moment of the event `AccountDeleted`, which the forgetting writes too |

## The website (component, `pnpm test`)

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `AdminCashPayback.test.tsx` | An order with `mayRecordPayback` true; one with it false | The button, then none |
| W2 | `AdminCashPayback.test.tsx` | Open the dialog | The amount owed and what to do first; the fields empty; "UPI ID" for UPI, "Account number" and "IFSC" for a bank transfer |
| W3 | `AdminCashPayback.test.tsx` | Each field empty or out of its form; an amount in rupees with more than two decimals | Nothing sent; the field says what is wrong; the message goes once it is right |
| W4 | `AdminCashPayback.test.tsx` | Confirm by UPI, and by bank transfer | One request with the dialog's key, the amount in paise, the way, only the fields of that way and the reference; the page reloads; "The cash paid back is recorded." in the status region |
| W5 | `AdminCashPayback.test.tsx` | A second press after no answer; a new dialog | The same key, then a new one |
| W6 | `AdminCashPayback.test.tsx` | `cash_paid_back_already`, `cash_not_owed`, `not_paid_in_cash`; `payback_amount_wrong` | The dialog closes and the page reloads for the first three; each shows its sentence |
| W7 | `page.test.tsx` | A cash order paid back, kept and forgotten, recorded by an admin who did nothing else on the order | The payback's line with where it went, then without it and with why; who recorded it, asked for by name, and when; the payment's line |
| W8 | `words.test.ts`, `explain.test.ts` | Each sentence of a payback; the four new codes | As the design says; a sentence for each |
| W9 | `delete/page.test.tsx`, `addresses.test.ts` | The page that deletes an account; the fixture of the order's page | The details are named among what goes; the page builds |

## In a real browser (`admin-accept-return.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin accepts the return of an order in cash, then records the payback by UPI | The page says that the cash paid back is recorded, shows the payback's line, and offers no button any more; the shopper's page says that it is refunded; the email is in the local inbox |

Each page passes `look()`: no problem of axe, no line in the console, no text below the contrast floor, nothing too wide.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches.
The API's first group and the website's run began with a run without a mistake, and nothing failed in it.
Then 84 planted mistakes, one at a time in a throw-away copy of the branch: 53 in the API and 31 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.

- **81 made a test fail at once.** Among them: any status, payment or amount accepted, the payment left owed, the key read before the lock, no lock (R1 to R3), the same key with other details answered, a key of another order answered, no audit entry, no email or a new key for each email, the UPI ID in a log line, details out of their form or of the other way at each of the three doors (page, API and database), a forgotten record that keeps the place, every account's paybacks forgotten, another shopper's paybacks in the copy, an email to a shopper who left, every rule of the table but one, and each sentence of the email, the dialog and the page.
- **2 failed after a closer test of the API:** the audit entry naming the move the other way, because P1 looked for the two words anywhere in the entry and now reads its one change in order; and a change of what was sent in the same statement as the forgetting, which the running shop's rights already refuse, so the new T4b sends it as the tables' owner, which may change every column, and meets the rule behind them.
- **1 failed after a closer test of the page:** the admin who recorded the payback not asked for by name, because both lines of the fixture were recorded by the same admin; W7 now has another admin record the payback.
- **None was left that cannot be noticed.**

The browser test B1 runs on GitHub with the heavy checks.
It was not tried on this laptop's own shop first, to keep the laptop cool after the owner said on 2026-12-29 that it was heating.
