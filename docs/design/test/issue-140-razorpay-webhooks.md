# Test plan: E13-03 Razorpay's messages to the shop (webhooks)

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #140.**
Ticket: #140 (E13-03).
Design: [../low-level/issue-140-razorpay-webhooks.md](../low-level/issue-140-razorpay-webhooks.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a stranger on the internet would, through every filter.
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. Its messages are held: a test reads each one's exact bytes, signature and id, and posts them to the shop itself, as often and in the order it wants.
- **Message:** one webhook, what Razorpay calls an event.
- **Report:** what Razorpay's window hands to the page after a payment, which the page sends to the shop (#139).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

"Nothing changed" below means: the order's status, payment status, version and history, its reservation, the emails in the outbox, and its attempt are as before.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `RazorpaySignatureTest` and `RazorpayEventsTest` in `api/payment/src/test/java/com/polluxkart/payment/internal/razorpay/` | `./mvnw -B test -pl app -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/RazorpayMessagesTest.java` and `RazorpayMessageFailuresTest.java`, and the changed `PaymentTablesTest`, `SettingsTest`, `DataExportTest` and `WhoMayCallWhatTest` | the same |
| Contract | `ServiceContractsTest` sends `PaymentDataApi.messagesOf` and its record through JSON and back | the same |
| Stack | `infra/compose/test_stack.py`: the stand-in's own messages in the local shop | `make ci` |
| Website | `web/tests/addresses.test.ts`: no page of the website calls Razorpay's door | `pnpm test` in `web/` |
| Browser | `web/e2e/pay.spec.ts`: from now on each payment there is settled twice, by the page and by the stand-in's messages, and B1 below | `make ci-e2e` |

## The signature (`RazorpaySignatureTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | Razorpay's published example of a webhook: the body `{"a":1,"b":2,"c":{"d":3}}`, the secret `123456` and its signature | Fits |
| S2 | The same body with each of its bytes changed in turn, and with a space added | Never fits |
| S3 | The same JSON written again with another order of keys, or with spaces | Never fits |
| S4 | Another secret by one character | Never fits |

## Reading a message (`RazorpayEventsTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Razorpay's documented `payment.authorized`, `payment.captured`, `payment.failed` and `order.paid` | Their kind, the payment's id and its Razorpay order |
| R2 | `refund.processed`, `settlement.processed` | Nothing to do, with their names |
| R3 | A payment without a Razorpay order | A payment with no Razorpay order, so nobody's |
| R4 | Not JSON, a JSON array, no `event`, an `event` of another form, a payment id of another form | Unreadable |

## Razorpay's messages (`RazorpayMessagesTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | A shopper pays in the window and closes the browser: no report. The stand-in's three messages are posted | 200 each, with no body; the order `CONFIRMED` with everything of #139's V1: payment status `CAPTURED`, one move by `SYSTEM`, the reservation `COMMITTED`, one `PaymentCaptured`, one email; the attempt `CAPTURED` with the payment's id; three rows in `payment.payment_events`, each with its event id, its event, its exact bytes and `SETTLED` |
| M2 | One message ten times at the same moment, in 5 rounds with a new order each | Ten 200 in each round; one row; one move, one event, one email |
| M3 | The messages first, then the page's report | The report gets 200 `PAID` |
| M4 | The page's report first, then the messages | Each message 200 and `SETTLED`. The rows of order, history, reservation, attempt and email of M3 and M4 are the same, apart from ids and moments |
| M5 | The report and the three messages at the same moment, in 5 rounds | One move, one event, one email in each round |
| M6 | A signature with one digit changed; signed with the key secret, or with another secret; in capital letters; empty; none | 400 `webhook_signature_invalid` each; no row with those bytes; nothing changed; a line `webhook_signature_failed` at `WARN` for each, without the body, the signature, the event id or the payment's id |
| M7 | The same JSON written again with spaces; one space more; one byte of the body changed; each with the signature as it came | The same as M6 |
| M8 | The payment took 1 paisa less, or USD, and its message is posted | 200; the attempt `MISMATCHED` with what was wrong; one line `payment_mismatch`; the order still waits. The message again: nothing more |
| M9 | The payment is only authorized, and its `payment.authorized` is posted | 200 and `SETTLED`; the attempt `AUTHORIZED` with the payment's id; the order still waits. Then the stand-in captures it, and its `payment.captured` confirms the order as in M1 |
| M10 | The bank declines the payment, and its `payment.failed` is posted | 200 and `SETTLED`; the attempt still `CREATED`; nothing changed. A second payment in the same window is then captured, and its messages confirm the order |
| M11 | A refund's `refund.processed`; a signed `settlement.processed` | 200 and `KEPT`; nothing changed |
| M12 | The messages of a payment of a Razorpay order that the shop never made | 200 and `NOT_OURS`; no attempt changed |
| M13 | `payment.authorized` arrives after the capture, and `payment.captured` of a first payment after a second one paid the order | Nothing changes; a line `payment_captured_twice` for the first payment |
| M14 | A message without `X-Razorpay-Event-Id`; then the same bytes with an id, and with an id of another form | 200 each; one row, kept under the hash of its bytes; the order confirmed; one line `webhook_unexpected` |
| M15 | A signed body that is not JSON, twice | 200 both; one row `UNREADABLE`; one line `webhook_unexpected` |
| M16 | The same bytes with two different event ids | One row |
| M17 | A signed message with no cookie, no CSRF token and no `Content-Type`; and `WhoMayCallWhatTest` | 200 and kept; `POST /api/v1/webhooks/razorpay` is for everybody; every other change still needs a session and the token (`RequestRulesTest`) |
| M18 | No log line of any test in this class or in `RazorpayMessageFailuresTest` | holds the webhook secret, the key secret, a signature, a body, the shopper's email address or phone number |

## When Razorpay fails (`RazorpayMessageFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| X1 | Razorpay answers 503 to every question about the payment, and `payment.captured` is posted | 200 within a second; the row without an outcome; the attempt `AUTHORIZED`; one line `payment_not_checked`. Razorpay answers again, the listener is handed the message once more, and the order is confirmed. 101 older failed events of others stand in the database meanwhile, because the library reads only the oldest 100 by default, and the first full check of #140 failed on that |
| X2 | The attempt is captured by this payment already, and Razorpay answers nothing | `SETTLED`, without a question to Razorpay |
| X3 | The listener is handed one row twice at the same moment; and a run broke off after the capture, before it wrote the outcome | One capture, one move, one email; the second asks Razorpay nothing |
| X4 | While the listener asks Razorpay, which waits a second | No session of `pk_app` is `idle in transaction` |

## The table, the job and the settings

| Id | Case | Expected |
|---|---|---|
| T11 | `pk_app` adds a row, reads it, and writes its outcome once | Allowed |
| T12 | `pk_app` changes the body, the event id, the event, the moment or the ids; writes an outcome twice; an outcome without its moment | Refused by `payment_events_keep_what_came` or its own rule |
| T13 | Two rows with one event id; two rows with the same bytes; an event id, a payment id, an order id or an event of another form; a body over 128 KB | Refused, each by its own rule |
| T14 | `pk_app` deletes a row of 10 days, and one of 91 days | The first refused by `payment_events_forget_late`, the second deleted |
| C1 | `payment_event_cleanup` runs with rows of 89 and 91 days | Only the one of 91 days is gone |
| P1 | No `POLLUXKART_RAZORPAY_WEBHOOK_SECRET`, a blank one, one of 15 characters, the key secret itself | The shop does not start, and names the setting without its value |
| P2 | `RazorpaySettings` printed | `[secret]` for the webhook secret |

## The shopper's copy and the local shop

| Id | Case | Expected |
|---|---|---|
| D1 | Each of two shoppers has a message about their attempt, and one message names no attempt of the shop | Each copy's part `paymentMessages` holds its own message exactly as it came, and nothing of the other's or of the stranger's. `PaymentDataApi.messagesOf` asked about one order gives that order's message alone, so the copy's own filter is not the only guard |
| K1 | In the local shop, the stand-in sends its messages by itself | Each first try answered 200, and kept as `NOT_OURS`, because that order was made at the stand-in alone |
| A8 | `addresses.test.ts`: the website's calls of the API, page by page | None of them goes to `/api/v1/webhooks/` |
| B1 | In a real browser, a shopper pays and the page's report is changed on its way (E5 of #139) | The report is refused and the page says not to pay again, and the stand-in's own signed message confirms the order all the same, because the money was taken |

## What is not covered, and why

- **Razorpay's real servers.** Staging tries them in test mode (E18-08); the stand-in follows Razorpay's documentation and signs as Razorpay does, which `RazorpayStandInTest` checks against Razorpay's published examples.
- **Razorpay's 24 hours of trying again, and switching the webhook off.** They happen at Razorpay; the runbook says what to do.

## Planted mistakes

The planted mistakes of the API are in `build/m140*.py`, one file for each group of tests that can notice them, on this laptop outside the repository.
Each must be noticed by at least one test above, or be named here with the reason that no test can notice it.
The results are in the description of the pull request.
