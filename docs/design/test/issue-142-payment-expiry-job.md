# Test plan: E13-05 Payments that run out

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).** Every test below passes, and each planted mistake made at least one fail.
Ticket: #142 (E13-05).
Design: [../low-level/issue-142-payment-expiry-job.md](../low-level/issue-142-payment-expiry-job.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. In the API's tests it sends no message by itself, so the shop hears of a payment only when a test or the job asks.
- **Fault:** what a test tells the stand-in to do to the next requests of an address, such as answering 500 or dropping the connection.
- **The job:** `PaymentExpiry`, built in the test by `Expiring` with a clock that the test moves, and run by calling `run()`, because jobs never run by themselves in tests.
- **Due:** placed more than 30 minutes before the job's clock.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

The job sees every order of the shared test database, also those that other tests left waiting.
So each test first runs the job once to take what is due of others, and then counts only its own orders.
`Expiring` also wraps the shop's payment, to count how often the job asked about each order, and to do something around an answer: fail, or let a capture arrive just after it.
Every order of these tests holds real stock (`Paying.waiting`), so a release can be seen in `inventory.stock_movements`.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `RazorpayGatewayTest` in `api/app/src/test/java/com/polluxkart/payment/internal/razorpay/` (with the stand-in and a small server of the test), and `EmailTemplatesTest` in `api/notification/src/test/` | `./mvnw -B verify` in `api/` |
| Integration | `PaymentExpiryTest`, `PaymentExpiryFailuresTest` and `PaymentExpiryRacesTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, and `PaymentExpiryJobTest` in `api/app/src/test/java/com/polluxkart/` | the same |

## Which orders (`PaymentExpiryTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | An order that waits, with no attempt, 30 minutes and 1 second after placing | `CANCELLED` and `FAILED`, version 1, one move `PENDING_PAYMENT CANCELLED SYSTEM` with the note "The time to pay ran out.", its reservation `RELEASED` with one `RELEASE` movement and its unit free again; payment asked once; no email of any kind |
| D2 | Two orders, one second apart, at exactly 30 minutes after the first and then a second at a time | Each left exactly as it was at 30:00 and before, and cancelled at 30:01 |
| D3 | A cash order, a confirmed online order and a cancelled one, each placed two hours before | Payment never asked, no row of the job's checks, and each order's trail unchanged |
| D4 | Two more runs after D1 | Payment still asked once; one release, and one event for the release |
| D5 | Five due orders | Each cancelled in one run, asked once each; the run counts 5 or more |
| D6 | An order left waiting by an earlier run, and one never looked at | The one never looked at is asked about first |

## What payment finds (`PaymentExpiryTest`)

| Id | Case | Expected |
|---|---|---|
| M1, E2 | Attempt 1 started and its window closed, nothing paid | Cancelled; attempt 1 still `CREATED`; one email to the shopper's address, "Your order <number> is cancelled", with the sentences of the design and the order's page, and no amount, product or address |
| M2 | Attempt 1 paid at the stand-in in the last seconds, and neither the report nor Razorpay's message reached the shop | Attempt 1 `CAPTURED`; the order confirmed exactly as by the page: `CONFIRMED`, `CAPTURED`, its reservation `COMMITTED`, one move, one "We have your payment"; one capture; no email of a cancel |
| M3 | Attempt 1 closed, attempt 2 paid at the stand-in and never reported | Confirmed by attempt 2; attempt 1 still `CREATED` |
| M4 | Attempt 1 paid with `authorized` at the stand-in | Attempt 1 `AUTHORIZED` with the payment's id; the order waits with its unit held, and its next check is later than the run; the next run asks again and it still waits; after the stand-in captures it, the next run confirms the order |
| M5 | A UPI payment still at work (`pending`) | The order waits; after the stand-in settles it as failed, the next run cancels it, with the email |
| M6 | A payment that failed | Cancelled, with the email |
| M7 | Attempt 1 `CAPTURED` already, and its order still waits | Confirmed, and Razorpay is not asked: a fault set for its payments still waits |
| M8 | Attempt 1 paid at the stand-in for another amount | Attempt 1 `MISMATCHED` (`AMOUNT`); the order cancelled |
| M9 | An attempt that Razorpay never created (`NOT_CREATED`), and nothing else | Cancelled, with the email, because the shopper started paying |
| M10 | Attempt 1 authorized at the stand-in for another amount | Attempt 1 `MISMATCHED` (`AMOUNT`); the order cancelled |
| M11 | A payment at work in another currency | The order cancelled: such a payment can never pay it |
| E3 | Both listeners of the cancel run once more for the same order | Still one email and one release |

## The stock and the sweeper (`PaymentExpiryTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | An unpaid order whose reservation went back before the job came, as the sweeper does | Cancelled; one `RELEASE` movement in all |
| S2 | The same, with attempt 1 paid at the stand-in and never reported | Attempt 1 `CAPTURED`; the order not cancelled: `PENDING_PAYMENT` and `AWAITING`, its reservation `RELEASED`; a line `captured_payment_without_order` with "its stock was given back"; payment says `BEING_CHECKED` for its page; no email |
| S3 | Two more runs after S2, the second a day later | Payment never asked again |
| S4 | A capture of the closed attempt after the job cancelled the order, checked by payment as the page's report is | Attempt `CAPTURED`; the order stays cancelled with one release; a line `captured_payment_without_order` names it, for #144 |

## When something fails (`PaymentExpiryFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | Razorpay answers 500 to all three tries for the order's payments | The order exactly as before; `payment_not_checked` (WARN, `BUSY`) names it, and `payment_expiry_unchecked` counts it; the next run, with the fault gone, cancels it |
| F2 | Razorpay drops the connection twice, then answers | Cancelled in the same run, asked about once; both faults were taken |
| F3 | Two due orders, the older one's payments failing | The younger cancelled in the same run, the older waits |
| F4 | Attempt 1 failing at Razorpay, attempt 2 captured | Confirmed: a capture outweighs an attempt that could not be asked |
| F5 | A crash after the cancel and before the release | The event is saved with the cancel, once for each listener; both listeners run again as after a restart, and still one release and one email |
| F6 | The look at the second order breaks off | The run fails; the first order cancelled; the second left alone by the next run, and cancelled by the first run after its lease of 5 minutes, with one release |
| F7 | The shopper's report confirms the order between payment's answer and the cancel | The cancel's first write finds the order confirmed and changes nothing: `CONFIRMED`, `CAPTURED`, `COMMITTED`, no release, no email of a cancel, and never asked again |

## Two runs at once (`PaymentExpiryRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Two runs started together over six due orders, each with an attempt, five rounds | Every order cancelled once: asked once, one release, one email, one event for the release |
| R2 | A run that took an order and died on its way | Runs at 1 minute and at 1 second before its lease ends leave it alone; the run at its lease's end cancels it |

## The job in the running shop (`PaymentExpiryJobTest`)

| Id | Case | Expected |
|---|---|---|
| J1 | The job's bean | Every minute, at most 5 minutes |
| J2 | A run through `JobRunner` that cancels an order placed two hours ago | `CANCELLED` and `FAILED`; `payments_expired` at INFO with `cancelled`; `job_succeeded` last, with the count of orders cancelled and confirmed; no line names the shopper, the name, the phone or the address |
| J3 | A run that finds nothing | Only `job_succeeded` with count 0 |

## Razorpay's answers and the email (`RazorpayGatewayTest`, `EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | Each status of a payment | `created` is `PENDING`, `authorized` `AUTHORIZED`, `failed` `FAILED`, `captured` `CAPTURED`, `refunded` `REFUNDED`; only the last two count as taken |
| G2 | The payments of an order: none, then three; and of another order | Each with its id, amount, currency and state; none for the other order |
| G3 | An item of another Razorpay order, an id of the wrong form, an amount as text, an unknown status, an item that is no object, `items` that is no list or is missing, no JSON, nothing | `UNEXPECTED` |
| G4 | 500 once and a dropped connection, then an answer; 503 three times | The answer, after three tries; then `BUSY` after three tries |
| G5, G6 | An id that is not of Razorpay's form; an open transaction | Refused before any request |
| E4 | The template | The subject, the text and the HTML as the design says, the page as a link and a button, and no amount |

## In the running shop, once

Tried on 2026-12-24 in this branch's own `make up`, with a browser test that was thrown away after, because a committed test cannot move the shop's clock:

1. A shopper placed an online order, and closed Razorpay's window on the pay page. The order waited, holding its unit.
2. Its placing was moved 20 minutes back in the database. Two runs of the scheduled job later, it still waited, with its unit held.
3. Its placing was moved 100 minutes further back. Within a minute the job had cancelled it: `CANCELLED` and `FAILED`, its reservation `RELEASED`, its unit free, the move `PENDING_PAYMENT CANCELLED SYSTEM` with "The time to pay ran out.".
4. The shopper's inbox had one "Your order ... is cancelled", with the sentences of the design and a link to the order's page.
5. The order's page said "Cancelled" and "Online, the payment did not go through.", with no "Pay now". A run a minute later changed nothing.

The job logged one `payments_expired` with `cancelled` 1, and no warning.

## What is not covered, and why

- **A real Razorpay.** Everything runs against the stand-in; staging tries Razorpay's test mode (E18-08).
- **A payment that stays authorized for days.** #143 decides what becomes of it.
- **Re-reserving or refunding after a late capture.** #144 and #145.
- **The website.** Nothing of it changes: a cancelled order's page shows its badge and "Online, the payment did not go through.", which #136 tests.
- **Ten cancels of one order with one key at once.** The key of a move counts once by the tests of #146; here R1 has two runs at each order.

## Planted mistakes

Each must make at least one test above fail.

- The claim: `<` becomes `<=` for the hold; a hold of 29 or 31 minutes; `AWAITING` left out; the lease not set; the check of the next moment left out; orders taken newest first.
- Payment: a `CREATED` attempt not asked; `CAPTURED` not read before Razorpay is asked; `UNKNOWN` lost; an authorized or pending payment of another amount counted as on its way; a pending payment counted as none; an authorized payment not written.
- The job: `ON_ITS_WAY` or `UNKNOWN` cancels; the next check of a waiting order not after the run's start; the check after a failed confirm not set to never; `startedPaying` always true or always false.
- The cancel: `FAILED` not written; the event not published.
- The listeners: the release left out; the email for an order never tried.
- The gateway: `authorized` read as captured; the order of an item not compared.

## Seen failing

Each mistake was planted alone in a throw-away copy of the branch, after a run without one passed, and the five test classes of the job and the adapter were run.
33 were planted, and all 33 were noticed:

| Group | Planted | Noticed | The tests that noticed, for example |
|---|---|---|---|
| The claim | 6 | 6 | D2 (`<=` for the hold), D3 (the status), D6 (newest first), R1 (no lock), R2 and F6 (no lease) |
| The job | 12 | 12 | D2 (29 and 31 minutes), M4 and M5 (waiting cancels, or skips a run), F1 and F3 (no answer cancels), S2 and S3 (a taken payment cancelled, or asked again), D1 and M6 (who gets the email), D4 and F5 (no `FAILED`, no event) |
| The listeners | 2 | 2 | D1 (an email for an order never tried), D4 and F5 (no release) |
| Payment | 10 | 10 | M3 and F4 (a `CREATED` attempt not asked), M7 (a kept capture not read first), F1 (`UNKNOWN` lost), M10 and M11 (another amount on its way), M4 (an authorization not written), M5 (a payment at work counted as none) |
| The adapter | 3 | 3 | G1 and M4 (`authorized` read as captured), G1 and M5 (`created` read as failed), G3 (a payment of another order) |

The texts of the mistakes and their results stay on the laptop that ran them, outside the repository.
