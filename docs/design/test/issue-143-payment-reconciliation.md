# Test plan: E13-06 Payments that hang

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).**
Ticket: #143 (E13-06).
Design: [../low-level/issue-143-payment-reconciliation.md](../low-level/issue-143-payment-reconciliation.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. In the API's tests it sends no message by itself, so the shop hears of a payment only when a test or a job asks. That is a lost message, every time.
- **Fault:** what a test tells the stand-in to do to the next requests of an address, such as answering 500 or dropping the connection.
- **The job:** `PaymentReconciliation`, built in the test by `Reconciling` with a clock that the test moves, and run by calling `run()`, because jobs never run by themselves in tests.
- **Order's job:** `PaymentExpiry` of #142, built by `Expiring` in the same way.
- **Stuck, quiet, given up:** as the design defines them.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

The job sees every attempt of the shared test database, also those that other tests left.
So each test first runs it once to take what is due of others, and then counts only its own attempts.
`Reconciling` wraps the shop's adapter of Razorpay, to count how often the job asked about each Razorpay order, and to break a look on purpose.
`Hanging` makes an order that waits, with one payment at the stand-in that nobody reported to the shop.
The stand-in writes each payment's `created_at` with the real time, so a test that needs a payment 4 days old moves the job's clock 4 days on.
Every order of these tests holds real stock (`Paying.waiting`), so a confirm and a release can be seen.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `AttemptWatchTest` in `api/app/src/test/java/com/polluxkart/payment/internal/`, and `RazorpayGatewayTest` in its folder `razorpay/` | `./mvnw -B verify` in `api/` |
| Integration | `PaymentReconciliationTest`, `PaymentReconciliationFailuresTest` and `PaymentReconciliationRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, `PaymentReconciliationJobTest` in `api/app/src/test/java/com/polluxkart/`, `PaymentTablesTest` and `RazorpayStandInTest` | the same |

## The rule (`AttemptWatchTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | A capture was heard | Done, at infinity |
| U2 | Money on its way, a second before the watch's end, exactly at it, and a microsecond after | Stuck with the next look 15 minutes after the run's start twice, then given up at infinity |
| U3 | No answer, before the watch's end and a year after it | Stuck, 15 minutes on, both times |
| U4 | No money, at ages of 1 hour, 8 hours and 3 days | Quiet, next after 15 minutes, 2 hours and 12 hours |
| U5 | No money, at the watch's end, 10 minutes before it, and a microsecond after | Quiet a second after the end, quiet a second after the end, done |
| U6 | The watch's end | 4 days after the newest payment, or after the attempt's start when it has none or only older ones |
| U7 | Every outcome at every hour from 1 to 120 after the start | Every next moment is after the run's start, so no run looks twice |

## Razorpay's answer (`RazorpayGatewayTest`, `RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | A payment of the stand-in | Its `created_at` read as the moment of its creation |
| A2 | A payment without `created_at`, with it as text, or below zero | `UNEXPECTED`, as for any field the shop cannot read |
| C1 | The stand-in gives back an authorized payment (`settle` with `refunded`) | `refunded`, all of it refunded, never captured, one processed refund, and the messages `refund.created` and `refund.processed` |
| C2 | The same for a payment at work, failed or captured | Refused with 400 |

## The table (`PaymentTablesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | The shop deletes a row of `payment.attempt_checks` | Refused: the row says that the attempt was watched |
| T2 | A given-up row has its moment, its stuck time or its give-up changed | Refused (`attempt_checks_given_up_stays`) |
| T3 | A row given up without infinity, or still stuck | Refused (`attempt_checks_given_up_ends`) |

## Which attempts, and stuck ones (`PaymentReconciliationTest`)

| Id | Case | Expected |
|---|---|---|
| W1 | An attempt that began exactly an hour before the run, and the same a second later; an attempt `NOT_CREATED` of the same age | Not asked at the hour; asked once a second later. The one not created never gets a row |
| W2 | Authorized at the stand-in, an hour and a second after the attempt began | `AUTHORIZED`, its row stuck since the run's start with the next look 15 minutes on, and the order still waits after order's job looked at it; `payments_stuck` at `WARN` with a `count` that includes it, and no shopper's data in any line |
| W3 | A run 5 minutes after W2's | The attempt is not asked about, and `payments_stuck` is written again with it counted |
| W4 | W2, then the stand-in captures, its messages lost | The next look writes `CAPTURED` with one `PaymentCaptured`; the order is confirmed once; the row is at infinity, no longer stuck, and later runs never ask again |
| W5 | W2, then the stand-in gives the money back | `MISMATCHED` with `REFUNDED` and one `payment_mismatch`; the row is quiet; order's job then cancels the order once, with one email |
| W6 | A UPI payment at work, then failed at the stand-in | Stuck, then quiet with `stuck_since` cleared |
| W7 | An attempt that is captured already, with a row | The stuck count drops by one at the capture; done without asking Razorpay |
| W8 | An attempt made `MISMATCHED` by an authorized payment of another amount, then paid rightly at the stand-in, its messages lost | Watched and quiet, because money of another amount pays nothing; the next look writes `CAPTURED` and the order is confirmed |

## The end of a watch (`PaymentReconciliationTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | Still authorized at exactly 4 days after the payment was created, and at the next look, 15 minutes later | Stuck at the moment; given up at the next look: `given_up_at`, infinity, one `payment_given_up` at `ERROR` with the order's id, the attempt's number and its Razorpay order. The second after the end is U2's |
| G2 | Order's job after G1, twice | The order is cancelled once, with one move, one release and one email; payment says `NONE` |
| G3 | Captured at the stand-in a minute before the give-up | Taken, the order confirmed; never given up, never cancelled, also by order's job after it |
| G4 | Given up, and then captured at the stand-in after all | Order's job hears `TAKEN`, and the order is confirmed: a capture always wins |
| G5 | An order cancelled at 30 minutes with its payment failed; the bank confirms on day 2 and the stand-in captures, its messages lost | A quiet look finds the capture: `CAPTURED`, `captured_payment_without_order` for #144, the order stays `CANCELLED`, and the row is at infinity |
| G6 | A quiet attempt with no capture | Asked at growing times, never more than 25 times in all, and done after its watch: never asked again |
| G7 | A failed payment, and two seconds later an authorized one, looked at a second after the end of the first one's watch | Still stuck: the 4 days count from the newest payment |

## Order's job (`PaymentReconciliationTest`)

| Id | Case | Expected |
|---|---|---|
| O1 | An order that waits with money authorized, looked at exactly an hour after placing, and one looked at an hour and a second after | The next look of the first in 30 seconds, of the second in 15 minutes |

## Failures (`PaymentReconciliationFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | Razorpay answers 500 three times about an authorized attempt | Nothing written of it; stuck, `payment_not_checked` with `BUSY`, `payments_stuck`; the next look 15 minutes later hears the capture |
| F2 | Razorpay silent a year after the watch's end | Stuck, never given up |
| F3 | A look that breaks off | The run ends with the failure; the attempt keeps its lease; a later run takes the others; the first run after the lease takes it again |

## Races (`PaymentReconciliationRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Two runs at once over five attempts captured at the stand-in, three rounds | Each attempt asked once, one `CAPTURED` and one `PaymentCaptured` each, and each order confirmed once |
| R2 | An attempt that another run took | Left alone until its lease ends, then taken |
| R3 | A give-up of an attempt that the page captured meanwhile | Refused: no mark, and the order confirmed |

## In the running shop (`PaymentReconciliationJobTest`)

| Id | Case | Expected |
|---|---|---|
| J1 | The job among the shop's jobs | Named `payment_reconciliation`, every 5 minutes, at most 5 |
| J2 | A run by `JobRunner` with the shop's own clock, over an attempt written two hours ago with money authorized at the stand-in | `payments_reconciled` at `INFO`, `payments_stuck` at `WARN` with a positive `count`, and `job_succeeded`, with no shopper's data |
| J3 | A second run at once | No `payments_reconciled`: every attempt waits for its next moment |

## By hand, in the running shop

Once, before the merge: `make up` and a throw-away browser test.
A shopper places an order and closes Razorpay's window; the stand-in then makes an authorized payment for it, with its messages held, so nobody tells the shop.
The attempt's start and the order's placing are moved two hours back in the local database, and the job's next scheduled run is awaited.
Then the stand-in captures, its message held too, and the attempt's next look is moved to now.
Expected: the log line `payments_stuck` of the API with a count and no shopper's data, the order's page still "We have a payment for this order and are checking it", and after the capture the order confirmed once, with one email.

## Seen failing

Each planted mistake was planted alone in a throw-away copy of the branch, after a run without one passed.

- **54 planted, all 54 noticed**: in the rule of the watch (16), the job (7), its table and its claim (12), the shared question to Razorpay (6), what `moneyOf` reads of a give-up (2), order's slower looks (4), the migration (3), the adapter's moment of creation (2) and the stand-in's auto-refund (2).
- **Two of them first hung instead of failing:** a quiet attempt looked at again after its watch's end, and the last look at the end itself.
  Each gave a next look that was not after the run, so the claim took the same attempt again at once, and the job asked Razorpay in a loop until `mutate.py` stopped it after 400 seconds.
  U5 and U7 would have noticed both, but they share one run of Maven with the integration tests, which never ended.
  In the running shop the same mistake would have asked Razorpay without end.
  **So the job now checks every next look itself:** one that is not after the run's start ends the run with `job_failed`, and the attempt keeps its lease.
  Planted again with that check, both were noticed at once: the first by 5 tests, among them U7, W4 and G6, and the second by U5, U7 and G6.
- **The running shop, once:** the scheduled job's first run after the move wrote `payments_reconciled` with one attempt stuck and `payments_stuck` with `count` 1, naming nobody; order's job had left the order waiting.
  The order's page said "Waiting for payment" and "We have a payment for this order and are checking it. Please do not pay again."
  The job's next run heard the capture, and the order was confirmed once, with one email and "Paid online." on its page; its row was at infinity.
  The browser test was thrown away after, because a committed test cannot move the shop's clock.
- The check itself is reached by no test, because the right rule never trips it: it is a second door, there for the day the rule is wrong.
