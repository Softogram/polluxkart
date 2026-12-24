# Test plan: E13-08 Refunds

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).**
Ticket: #145 (E13-08).
Design: [../low-level/issue-145-refunds.md](../low-level/issue-145-refunds.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. In the API's tests it sends no message by itself, so a test posts each message to the shop when it wants.
- **Fault:** what a test tells the stand-in to do to the next requests of an address, such as answering 503, waiting longer than the shop waits, or dropping the connection.
- **The job:** `RefundReconciliation`, built in the test by `RefundJob` with a clock that the test moves and an adapter of Razorpay that counts its requests, and run by calling `run()`, because jobs never run by themselves in tests.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every refund of these tests belongs to an order that a shopper really paid at the stand-in (`Paying`), so its attempt is captured, and its money is really there to give back.
The job sees every refund of the shared test database, also those that other tests left, so each test runs it once first and then counts only its own refunds.
The stand-in keeps every refund it made with the key it came with (`RazorpayStandIn.refunds`), which is how a test sees "one refund at Razorpay".

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `RefundLimitTest` and `RefundWatchTest` in `api/payment/src/test/java/com/polluxkart/payment/internal/`, and `RazorpayEventsTest` in its folder `razorpay/` | `./mvnw -B verify` in `api/` |
| Adapter | `RazorpayGatewayTest` in `api/app/src/test/java/com/polluxkart/payment/internal/razorpay/`, and `RazorpayStandInTest` | the same |
| Integration | `RefundTest`, `RefundFailuresTest`, `RefundRacesTest`, `RefundMessagesTest` and `RefundJobTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with their helpers `Refunding` there and `RefundJob` in `.../payment/internal/`; `RefundTablesTest` in `.../payment/internal/` | the same |
| Shared rules | `OneWayToMoveAnOrderTest`, `AdminOrderSummaryTest`, `DataExportTest` (R11), `DataExportsTest` (R11), and `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `web/src/app/admin/orders/[number]/page.test.tsx` | `pnpm test` in `web/` |

## The rules (`RefundLimitTest`, `RefundWatchTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | ₹1,000 captured, no refunds | ₹1,000 left |
| U2 | Refunds requested, pending and processed | Each counts |
| U3 | Refunds failed and refused | Neither counts |
| U4 | Asked for exactly what is left, a paisa more, and ₹1 when 99 paise are left | Fits, too much, too much |
| U5 | Refunds that add up past the long range of Java | Refused with an exception, never a wrong sum |
| U6 | Heard processed, failed or refused | Never looked at again |
| U7 | Heard pending, at ages of 10 minutes, 4 hours and 3 days | Next after 15 minutes, 1 hour and 6 hours |
| U8 | No answer | 15 minutes on |
| U9 | Every outcome at every hour from 0 to 200 | Every next moment is after the look's start |
| U10 | A refund asked 2 days ago, a second before, and a second after | Waiting only after |

## Razorpay's words (`RazorpayEventsTest`, `RazorpayGatewayTest`, `RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | `refund.processed` and `refund.failed` of the stand-in | A refund, with its id, its payment and its Razorpay order |
| E2 | One of them without a refund id, or with one of another form | Unreadable |
| E3 | `refund.created` and `refund.speed_changed` | Kept, nothing else |
| A1 | A refund asked of the stand-in | The body has the amount, `speed: normal` and the receipt, and the header the key; Razorpay's refund read back with its status, amount, payment and receipt |
| A2 | The same refund asked again with the same key | The same refund, and the stand-in has one |
| A3 | `409` from Razorpay | Busy, never refused |
| A4 | `400` from Razorpay | Refused |
| A5 | A refund with a field of a form that the shop does not read, such as a status it does not know | Unexpected |
| A6 | The refunds of a payment, and one refund by its id | Read, with `count=100` |
| A7 | Asked inside an open transaction | Refused before anything is sent |
| S1 | The stand-in gets a second refund of one payment with a receipt that it had, without the same key | 400 "Duplicate receipt", nothing made |

## The table (`RefundTablesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | Refunds written straight into the table past the attempt's amount, also two at once in two transactions | The second refused (`refunds_within_the_capture`) |
| T2 | A refund of an attempt that is not captured | Refused (`refunds_within_the_capture`) |
| T3 | A refund naming another order than its attempt's | Refused by the reference to the attempt |
| T4 | Every pair of statuses | The six moves pass, every other is refused (`refunds_only_move_on`) |
| T5 | A change of the amount, the key, the reason, the attempt, the moment of the request, or Razorpay's id once set | Refused |
| T6 | `pk_app` deletes a refund | Refused |
| T7 | A refund below ₹1, in another currency, or two of one attempt with one key | Refused |

## A refund (`RefundTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | The whole amount of a cancelled paid order, processed at once | `PROCESSED` with Razorpay's id; one refund at the stand-in with the refund's id as key and receipt; order `REFUND_PENDING` then `REFUNDED`; one email with the amount; `RefundRequested` and `RefundProcessed` once each |
| R2 | The same, pending at Razorpay, then `refund.processed` arrives | `PENDING`, order `REFUND_PENDING`, no email; then `PROCESSED`, `REFUNDED`, one email |
| R3 | The same request again | The same refund answered, nothing sent to Razorpay |
| R4 | The same key with another amount or reason | `KEY_USED`, nothing written |
| R5 | ₹600 then ₹500 of an order of ₹1,000 | The second `TOO_MUCH`; then ₹400 fits; the order `REFUNDED` only after both are processed |
| R6 | An attempt that is not captured, of another order, or unknown | `NOT_CAPTURED`, nothing written |
| R7 | A refund of a paid order that goes on (`CONFIRMED`) | Its payment stays `CAPTURED`; the email still comes |
| R8 | After a full refund | `moneyOf` answers `TAKEN` and asks Razorpay nothing; a repeated `payment.captured` changes nothing |
| R9 | `taken(order)` | The captured attempts, oldest first, with their amounts; none for an order that was not paid |
| R10 | The page of the order in admin | Its refunds, with amount, reason, status, moments and Razorpay's id; refused to a shopper and a stranger |
| R11 | The shopper's copy of their data | The part `refunds` holds this shopper's refunds and none of another shopper |

## Failures (`RefundFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | Razorpay makes the refund, and the shop's wait ends first | `REQUESTED`; after the lease, the job finds it by its receipt, writes `PROCESSED`, and sends no second refund; the stand-in has one |
| F2 | The program stopped after writing the row, before asking | The job finds no refund with the receipt and asks once, with the same key; one refund |
| F3 | Razorpay busy at each of the adapter's three tries | `REQUESTED`, `refund_not_checked` with `BUSY`; the job asks again after the lease, and one refund is made |
| F4 | Razorpay refuses | `REFUSED`, `refund_refused`; the order stays `REFUND_PENDING`; the amount can be asked again with a new key |
| F5 | A pending refund fails (`refund.failed`) | `FAILED`, `refund_failed`; the order stays `REFUND_PENDING`; no email |
| F6 | The refund asked inside an open transaction | Refused, nothing written |
| F7 | Razorpay answers a refund of the shop's receipt with another amount | `refund_differs`, nothing written, looked at again |
| F8 | A refund written and never asked for, of a payment that has an earlier refund | The job lists both, takes neither for this one, asks once, and the stand-in has two |

## Races (`RefundRacesTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | The same request ten times at once, five rounds | One row and one refund at the stand-in each round, every answer naming it |
| C2 | Ten keys at once, each for the whole amount, five rounds | One row; nine `TOO_MUCH`; one refund |
| C3 | Two refunds of one order processed at the same moment | `REFUNDED` once, after both |
| C4 | The job and a request at the same refund | Razorpay asked once |

## Razorpay's messages (`RefundMessagesTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | `refund.processed` posted twice, ten times at once, and ten copies with other bytes and ids | One `PROCESSED`, one `RefundProcessed`, one email, `REFUNDED`; every copy `SETTLED` |
| M2 | `refund.processed` of a refund whose request timed out | Found by its receipt and written |
| M3 | `refund.processed` of Razorpay's auto-refund of an authorized payment (#143) | `KEPT`, `razorpay_refund_not_ours`, nothing else |
| M4 | Razorpay does not answer about the refund that a message names | The message waits, and is settled when handed again |

## The job (`RefundJobTest`)

| Id | Case | Expected |
|---|---|---|
| J1 | A refund within its lease, and one after it | Only the second looked at |
| J2 | A pending refund, looked at until processed | Asked at the times of `RefundWatch`, then never again |
| J3 | A refund that waits more than 2 days | `refunds_waiting` with its count at each run |
| J4 | A look that breaks off, as a bug would, in a run as the schedule makes it | The run ends with `job_failed`, the refund keeps its lease, and the next run after the lease finishes it with one refund |
| J5 | The scheduled job in the shop | Runs as `refund_reconciliation` and writes `job_succeeded` |

A next look that is not after the run's start ends the run as well, before anything is written.
No test reaches that line through the shop, because `RefundWatch` never gives such a moment, which U9 shows at every hour; it is a second door, and the planted mistakes below show what each door catches.

## By hand, in the running shop

1. `make up`, an order paid online at the stand-in, its order moved to `CANCELLED` and a refund asked through `PaymentApi`, by a throw-away test, as the callers will.
2. The stand-in sends `refund.processed` by itself; the order's page shows "Paid online, and refunded", the admin's page shows the refund, and the fake inbox has one email.

## Seen failing

Written once the planted mistakes have run.
