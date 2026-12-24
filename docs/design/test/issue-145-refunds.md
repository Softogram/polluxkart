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
| T1 | Refunds written straight into the table past the attempt's amount, with the others requested, pending, processed or failed, also two at once in two transactions, ten rounds | Refused while the requested, pending and processed ones fill it, and the failed one counts no more (`refunds_within_the_capture`); of two at once the second refused, never a deadlock |
| T2 | A refund of an attempt that is not captured | Refused (`refunds_within_the_capture`) |
| T3 | A refund naming another order than its attempt's | Refused by the reference to the attempt |
| T4 | Every pair of statuses, each move writing what its new status needs | The six moves pass, every other is refused by `refunds_only_move_on` itself |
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
| F9 | Razorpay says that a pending refund was processed, and names another payment with it | `refund_differs`; the refund stays `PENDING` and the order `REFUND_PENDING` |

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
| M4 | Razorpay does not answer about the refund that a message names | The message waits, its listener's run stays open so that `event_retry` hands it again, and it is settled when handed again |

## The job (`RefundJobTest`)

| Id | Case | Expected |
|---|---|---|
| J1 | A refund within its lease, and one after it | Only the second looked at |
| J2 | A pending refund, looked at until processed | Asked at the times of `RefundWatch`, then never again |
| J3 | A refund that waits more than 2 days | `refunds_waiting` at each run, with exactly the count of refunds requested or pending 2 days before, this pending one among them |
| J4 | A look that breaks off, as a bug would, in a run as the schedule makes it | The run ends with `job_failed`, the refund keeps its lease, and the next run after the lease finishes it with one refund |
| J5 | The scheduled job in the shop | Runs as `refund_reconciliation` and writes `job_succeeded` |
| J6 | Two runs at the same moment over ten due refunds | Each refund taken once: Razorpay asked once about each, one refund each at the stand-in |

A next look that is not after the run's start ends the run as well, before anything is written.
No test reaches that line through the shop, because `RefundWatch` never gives such a moment, which U9 shows at every hour; it is a second door, and the planted mistakes below show what each door catches.

## By hand, in the running shop

No caller asks for a refund yet, and an order's status changes only through `OrderStates.move`, so the try in the running shop used an order that goes on, as #144 will refund a second payment.
A throw-away browser test, never committed, did it once on 2026-12-24 (`build/look145.sh` on the laptop that ran it):

1. `make up`; a shopper paid an order of ₹499 in Razorpay's window at the stand-in, and it was confirmed.
2. A refund of ₹500 written straight into `payment.refunds` was refused by `refunds_within_the_capture`.
3. A refund of ₹199 was written as a request leaves it when the program stops before asking Razorpay, due at once.
4. Within five minutes the shop's own scheduled job `refund_reconciliation` listed the payment's refunds, found none with the receipt, asked the stand-in once, and wrote `PROCESSED` with Razorpay's id: `refund_processed` and `refunds_reconciled` with `ended` 1 in the API's log.
5. The stand-in's own message `refund.processed` was kept with the refund's id and `SETTLED`, and the stand-in still had one refund.
6. The order stayed `CONFIRMED` and `CAPTURED`, and `orders.refunds_heard` had the refund as processed.
7. The fake inbox had one email, "Your refund for order PK2612-00001 is on its way".
8. The admin's page of the order showed "Refunds: Sent back to the shopper ₹199 of payment 1, because the order was paid twice", when it was asked and ended, and Razorpay's refund id, in the shop's own colours and fonts.

## Seen failing

Each mistake was planted alone in a throw-away copy of the branch, and the refund tests ran against it, after a run without a mistake passed.
62 were planted; 60 were noticed.

- **The rules (10 of 10):** a failed refund that counts, a paisa more left, a sum past the long range, a lease of a minute, no answer asked every minute, pending asked every minute, half its age, no longest wait, counted from the request, waiting after 3 days. U1 to U10, F1, J1, J2 and J3 noticed them.
- **The request (6 of 6):** another amount or reason with the same key, no limit, no hold of the attempt, no next look for a pending refund, no `RefundRequested`. R3 to R5, C1, C2, J2 and every test of the order's status noticed them.
- **The answer's write (9 of 9):** the receipt not compared, another amount or another payment written, `RefundProcessed` never or every time, a refusal or a busy Razorpay taken for the other, a refusal or a failure not written. F1, F3 to F5, F7 to F9, M1 and R1 noticed them.
- **The job and its claim (8 of 10):** no look for the receipt, a pending refund asked for again, no `refunds_waiting`, leased refunds taken, no lease taken, no lock, an ended refund written again, waiting counting only requested ones. F1, F2, F8, C4, J2 to J4, J6 and M1 noticed them.
- **The adapter (5 of 5), Razorpay's messages (4 of 4), the tables (9 of 9), order (6 of 6), admin and the copy of a shopper's data (2 of 2), the stand-in (1 of 1):** A1 to A6, E1, M2 to M4, T1 to T7, R1, R5, R7, R10, R11, C3, the email count of M1, `OneWayToMoveAnOrderTest` and S1 noticed them.

**The first run found a real fault.**
Its run without a mistake failed in T1: two writers at once deadlocked, because the database's check of the capture ran after the write, when the row's reference to its attempt already held a shared lock of the attempt's row.
It showed only beside the other refund tests, never alone or in the whole suite.
The check now runs before the write, T1 writes two at once ten times, and the old trigger, planted again exactly as first built, is noticed by T1.

**Six went unnoticed at first, and the tests were changed until they were noticed:**

- Another payment's refund written: F9 is new, with an adapter that names another payment.
- A message whose refund Razorpay did not answer about dropped: M4 now checks that the listener's run stays open for `event_retry`, instead of only handing the message again itself.
- Processed refunds left out of the database's sum: T1 now counts pending and processed refunds.
- A move back from processed: T4's statements now write what each status needs, so only `refunds_only_move_on` can refuse.
- No lock in the job's claim: J6, two runs at once, is new.
- Waiting counting only requested refunds: J3 now checks the exact count, which other tests' old refunds hid.

**Two cannot be noticed, because the code they change is never reached:**

- **The job's check that a next look comes after the run's start.** `RefundWatch` never gives such a moment, which U9 shows at every hour; the check is a second door against a later mistake in the rule.
- **The claim's `status IN ('REQUESTED', 'PENDING')`.** The table's check `refunds_ended_is_never_looked_at` keeps an ended refund's next look at infinity, so no ended refund is ever due. The condition stays, because it lets PostgreSQL use the partial index `refunds_due`.

The texts and results stay on the laptop that ran them, outside the repository.
