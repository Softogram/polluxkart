# E13-03 Razorpay's messages to the shop (webhooks)

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23).**
Ticket: #140 (E13-03).
Test plan: [../test/issue-140-razorpay-webhooks.md](../test/issue-140-razorpay-webhooks.md)

## Words used below

- **Webhook:** a web request that Razorpay's servers send to ours by themselves, for example when a payment is captured. Razorpay calls each one an event; this page calls it a message, so that it is not mixed up with the shop's own events.
- **Signature:** the HMAC-SHA256 of the message's exact bytes with the webhook secret, as 64 hexadecimal digits, in the header `X-Razorpay-Signature`. Only somebody with the secret can make it.
- **HMAC-SHA256:** a code made from a message and a secret. Change one byte of the message, and the code is another.
- **Webhook secret:** a second secret, typed into Razorpay's dashboard when the webhook is made, and only for signing messages. It is not the key secret of #138.
- **Constant time:** a comparison that takes as long for a nearly right signature as for a wrong one, so that nobody can find it digit by digit with a stopwatch.
- **Raw bytes:** the body exactly as it arrived. Reading JSON and writing it again gives other bytes, and then the signature no longer fits.
- **Attempt:** one try to pay one order, a row of `payment.payments` with its own Razorpay order (#138).
- **Captured:** Razorpay took the money. Only this counts as paid (#139).
- **Listener:** code that runs after an event of the shop is saved, and again until it succeeds (`EventRetry`).
- **Settle:** `Captures.settle`, the one method of #139 that compares what Razorpay says about a payment with its attempt, and writes what follows.

## The problem

Since #139 the page that pays reports a payment, and the shop checks it.
A shopper who closes the browser right after paying sends no report, so the order waits although the money is taken.
Razorpay tells the shop itself, by a message to `POST /api/v1/webhooks/razorpay`, where nobody answered until now.
The first version checked the signature over JSON written again, so every real message failed, and skipped the check when the secret was missing (audit, section 1.6).

## In short

1. The message's signature is checked over its exact bytes, with the webhook secret, in constant time, before anything of it is read.
   A signature that does not fit: 400, a log line `webhook_signature_failed`, and nothing is kept.
2. A signed message is kept once, raw, under Razorpay's event id and under the hash of its bytes, and answered with 200 at once.
   The same message again is answered with 200 and changes nothing.
3. After the answer, a listener takes the payment that the message names, and asks Razorpay for it, as the check of #139 does.
4. What Razorpay answers goes to `Captures.settle`, the same method as the page's report.
   So the order ends the same, whichever comes first, and however often each comes.

```mermaid
sequenceDiagram
  participant R as Razorpay
  participant P as payment
  participant DB as payment_events
  participant O as order
  R->>P: POST /api/v1/webhooks/razorpay (raw bytes, signature, event id)
  P->>P: HMAC over the raw bytes, constant time
  P->>DB: keep once (event id, hash of the bytes) + RazorpayEventKept
  P-->>R: 200, within milliseconds
  Note over P: the listener payment.settle_razorpay_event, after the answer
  P->>P: the attempt of the message's Razorpay order
  P->>R: GET /v1/payments/{id}, no transaction open
  R-->>P: order, amount, currency, captured
  P->>P: Captures.settle: CAPTURED + PaymentCaptured, once
  P-->>O: PaymentCaptured (listener order.confirm_paid_order of #139)
  O->>O: stock committed, order CONFIRMED, one email
```

## Why the shop asks Razorpay, and only after the answer

A signed message proves that Razorpay sent it.
The shop still takes the state of the payment from Razorpay's API, as the check of #139 does, for four reasons:

1. **One truth for both ways in.** The page's report and the message reach `Captures.settle` with the same thing, Razorpay's answer about the payment now. They cannot disagree about one payment.
2. **Messages come out of order, and each says how it was then.** A `payment.authorized` sent after the capture still says "authorized". Razorpay's API says how the payment is now.
3. **A leaked webhook secret alone confirms nothing.** The question to Razorpay goes over HTTPS with the key secret, and Razorpay never says that money was taken when it was not.
4. **Razorpay wants a 2xx answer within 5 seconds,** or it tries again, for 24 hours, and then switches the webhook off. Asking Razorpay can take up to 10 seconds with its retries (#139). So the request only checks and keeps, and the question waits for the listener.

It costs one question to Razorpay for each message that names a payment.
None is asked when the attempt is already captured by the same payment, which is the case for most messages after the first.

## The address

`POST /api/v1/webhooks/razorpay`, for everybody: no session, no CSRF token (#64 opened `/api/v1/webhooks/**` for this), and the signature as the only proof.
`BodyLimitFilter` refuses a body over 128 KB, and the limit of requests for each address holds as for every request (600 a minute); Razorpay's messages are a few KB, from a few addresses.

| What came | Answer |
|---|---|
| A signed message, the first time | 200, no body |
| The same message again: the same event id, or the same bytes | 200, no body, nothing changes |
| No `X-Razorpay-Signature`, or one that does not fit the bytes with the webhook secret | 400 `webhook_signature_invalid`, nothing kept |
| The database cannot be reached | 503 as everywhere; Razorpay tries again later |

**No `Idempotency-Key` here:** Razorpay's event id and the hash of the bytes keep a repeat apart, under unique rules of the database.

## The signature

`PaymentGateway.signedByRazorpay(body, signature)` asks `RazorpaySignature.fits(webhookSecret, body, signature)` of #139, over the bytes as Spring hands them over (`@RequestBody byte[]`), before any JSON is read.
The secret stays in the adapter.
A signature that does not fit writes one line, `webhook_signature_failed`, at the level `WARN`, with the number of bytes and whether a signature came at all.
It never holds the body, the signature or the event id, because any of them may hold a shopper's data or help a forger.
The alarm of #177 counts these lines (the skill `polluxkart-observability`): one bad message can be a stranger, and many mean a wrong secret, which stops every confirmation by message.

## The table `payment.payment_events`

One row for each signed message, as it came.

| Column | What it holds |
|---|---|
| `id` | the row's own id, `uuidv7()` |
| `razorpay_event_id` | the header `X-Razorpay-Event-Id`, unique, such as `evt_IH4NVgf4Dreq1l`; `NULL` when the header was missing or of another form |
| `event` | Razorpay's name of the event, such as `payment.captured`; `NULL` when the body could not be read |
| `body` | the exact bytes, as `bytea`, never only as `jsonb`, which orders the keys anew and loses the signature |
| `body_sha256` | the SHA-256 of `body`, worked out by the database itself (`GENERATED ALWAYS AS (sha256(body))`), unique |
| `razorpay_payment_id`, `razorpay_order_id` | what the message names, when it names a payment |
| `received_at` | when it came |
| `outcome`, `handled_at` | what became of it, and when: empty until the listener is done |

- **Two unique rules keep a message once.** The event id is the one that Razorpay documents for repeats.
  It stands in a header that the signature does not cover, so the hash of the bytes keeps a repeat apart also when somebody in the middle changes the header.
- `INSERT ... ON CONFLICT DO NOTHING`: of ten copies at once, one row is written, and the others wait for its commit and write nothing.
- **The outcomes:**

| Outcome | When |
|---|---|
| empty | it names a payment of a Razorpay order, and the listener is at work or waits to try again |
| `SETTLED` | the payment went to `Captures.settle`, whatever it wrote |
| `NOT_OURS` | no attempt of the shop has its Razorpay order, or it names none: another use of the same Razorpay account, such as a payment link |
| `KEPT` | an event that the shop does not act on, such as `refund.processed` until #145 |
| `UNREADABLE` | signed, but not a JSON object with an event name, or a payment without an id of Razorpay's form; with an error line `webhook_unexpected` |

- `pk_app` may add rows, read them, and write `outcome` and `handled_at` once, from empty. The trigger `payment_events_keep_what_came` refuses every other change.
- A row may be deleted only when it is older than 90 days, by the database's own clock (the trigger `payment_events_forget_late`).
  That keeps a job with a wrong clock from deleting what is still needed.

## Which messages the shop acts on

The owner picks the events in Razorpay's dashboard (question 4 below).
The shop acts on four, and keeps every other one with 200:

| Event | What the shop does |
|---|---|
| `payment.authorized` | the attempt `AUTHORIZED` with the payment's id, if it was `CREATED`, then asks Razorpay and settles |
| `payment.captured` | the same |
| `order.paid` | the same: it holds the payment too |
| `payment.failed` | asks Razorpay and settles, without `AUTHORIZED`: a failed payment does not end the attempt, and the shopper may try another card in the same window, for the same Razorpay order |
| `refund.processed`, and any other | `KEPT`. No refund exists in the shop until #145, which acts on it |

`AUTHORIZED` is written as the page's report does in #139: a signed message about a payment of this Razorpay order is as good a proof that money is on its way.
So no second payment of the order starts meanwhile, and #143 knows which payment to ask about.

## The listener `payment.settle_razorpay_event`

`RazorpayEventKept` is published in the transaction that keeps the row, and only for a row that waits for it.
Its listener runs after the commit, with no transaction open (`Propagation.NOT_SUPPORTED`), because it asks Razorpay:

1. Read the row. One with an outcome is done already, by an earlier run.
2. Find the attempt by the message's Razorpay order (`payment.payments.razorpay_order_id` is unique). None: `NOT_OURS`, one line `razorpay_event_not_ours` at `INFO`, done.
3. The attempt is `CAPTURED` by this very payment: `SETTLED` without asking Razorpay.
4. For every event but `payment.failed`: `AUTHORIZED` with the payment's id, if the attempt is `CREATED`.
5. Ask Razorpay for the payment (`PaymentGateway.fetchPayment` of #139, at most three requests).
   When Razorpay gives no answer: one line `payment_not_checked` at `WARN`, and the listener fails, so `EventRetry` hands it the message again after 1, 2, 4 minutes and so on, eight times in about two hours, then `event_given_up` for the alarm.
6. `Captures.settle(attempt, payment)`, then `SETTLED`.

A crash between 6 and the outcome runs the listener again, which finds the attempt captured at step 3.
Every step can be done twice without harm, as the shop's jobs and listeners must.

## Edge cases

- **The page and the message at the same moment:** both reach `Captures.settle`; its conditional update lets one write `CAPTURED` and publish `PaymentCaptured`, and the other changes nothing. One move, one email.
- **The page's report was changed on its way, but the money was taken:** the report is refused, and the page tells the shopper not to pay again (#139). Razorpay's message then confirms the order, because the shop asks Razorpay itself (`pay.spec.ts`, B1).
- **The message first, the page after:** the page's check finds the attempt captured by its payment, and answers `PAID` without asking Razorpay (#139).
- **Ten copies of one message at once:** one row, one listener run, one capture.
- **`payment.authorized` after `payment.captured`:** step 3 or the conditional update; nothing changes.
- **Another amount or currency:** Razorpay's answer differs from the attempt, so `Captures.settle` writes `MISMATCHED`, one line `payment_mismatch`, and the order is never confirmed. A message cannot make a mismatch right, because the amount comes from Razorpay's API.
- **A message about a payment of an order that was cancelled meanwhile:** the attempt `CAPTURED`, and `captured_payment_without_order` from the order service, as in #139. The refund is #144's.
- **A message whose header has no event id:** kept under the hash of its bytes, and one line `webhook_unexpected`. Its repeats still change nothing.
- **A signed body that is not JSON:** kept as `UNREADABLE`, one error line, 200. With 400, Razorpay would try for 24 hours and then switch off every message, also the good ones.
- **Razorpay switched the webhook off after 24 hours of failures:** the owner switches it on in the dashboard (runbook). Meanwhile the page's check confirms what shoppers report, and #143 asks Razorpay about attempts that hang.
- **A message about a payment that the shop never asked for:** `NOT_OURS`, and nothing changes.
- **The API stops before the answer:** nothing was kept, and Razorpay sends the message again.

## Settings

`POLLUXKART_RAZORPAY_WEBHOOK_SECRET` joins `RazorpaySettings` as `webhookSecret`, a `Secret` that prints as `[secret]`.
The shop does not start without it, nor with one of fewer than 16 characters, nor with the key secret itself, which would let one leak open both doors.
The local shop and the tests use the stand-in's made-up `only-for-the-stand-in-webhooks`.
On a server it comes from the secrets store; the owner types the same value into Razorpay's dashboard (runbook, "Razorpay's messages fail or wait").

## Keeping the messages for 90 days

A message can hold the shopper's email address, phone number, UPI address and the last digits of a card.
The job `payment_event_cleanup` deletes messages older than 90 days, once a day, the time that the owner chose for logs (2026-12-22).
What matters of a payment for longer stays on its attempt: ids, amount, moments and mismatches, kept with the orders.
How long is asked on #140 (question 3), and the job is built meanwhile.

## The shopper's copy of their data

The part `paymentMessages` of the copy (#166) holds each kept message about the shopper's own attempts: its event, when it came, and its body as Razorpay sent it.
It is found through the attempt's Razorpay order, so a message that is not ours belongs to nobody's copy.
`PaymentDataApi.messagesOf(orders)` gives them.

## Questions on the ticket, and how they were settled

The first two are delegated choices ([decisions.md](../../platform/decisions.md), "Razorpay's messages (2026-12-23)").
The last two were asked on #140 on 2026-12-23, because one touches personal data and the law, and the other the owner's account; the recommended option is built meanwhile, and nobody waits.

1. **Who is told of a bad signature?** The log line `webhook_signature_failed`, which the alarm of #177 counts and sends to the owner by email and SMS. No email of the shop's own.
2. **Which events?** The five of the table above: `payment.authorized`, `payment.captured`, `payment.failed`, `order.paid` and `refund.processed`. Any other is kept, answered with 200, and changes nothing.
3. **How long are the raw messages kept?** Asked. Built: 90 days, then the job deletes them.
4. **The owner makes the webhook and its secret in Razorpay's dashboard:** for staging in test mode with E18-08, for the live shop with E19-02. Asked; nothing here needs it, because everything runs against the stand-in.

## What later tickets must do

- **#143 (payments that hang):** a row of `payment.payment_events` without an outcome after an hour is a message whose listener gave up. Ask Razorpay about its attempt as about any `AUTHORIZED` or `CREATED` one.
- **#144 (late and double payments):** begins where `payment_captured_twice` and `captured_payment_without_order` are logged, whichever way the payment came in.
- **#145 (refunds):** acts on `refund.processed` and `refund.failed`: change `RazorpayEvents.read` to name them, and give them a step of the listener. The refund's id stands in `payload.refund.entity.id`.
- **#177 (alarms):** `webhook_signature_failed`, `webhook_unexpected`, and `event_given_up` with the listener `payment.settle_razorpay_event`.
- **E18-08 and E19-02:** the webhook in Razorpay's dashboard with the five events, its secret in the secrets store, and the address of the shop with `/api/v1/webhooks/razorpay`. Razorpay sends only to the ports 80 and 443.

## What is cut

- Acting on refunds (#145), on disputes, and on settlements.
- An admin page of the messages: the attempt on the order's page in admin says what they did.
- Keeping messages whose signature did not fit: a stranger could fill the table, and the log line is enough for the alarm.
- A second webhook secret during a change of secrets: Razorpay signs with one at a time, so a change is a short gap that Razorpay's retries cover (runbook).

## Sources

Read on 2026-12-23:

- Razorpay, [Validate and test webhooks](https://razorpay.com/docs/webhooks/validate-test/): the signature over the raw body, the header `X-Razorpay-Signature`.
- Razorpay, [Webhooks best practices](https://razorpay.com/docs/webhooks/best-practices/): the header `x-razorpay-event-id` is unique for each event and the same on a repeat, events may come more than once and out of order, a 2xx answer within 5 seconds, retries for 24 hours, then the webhook is switched off.
- Razorpay, [Webhooks](https://razorpay.com/docs/webhooks/): webhook addresses use the ports 80 or 443 only.
- Razorpay, [Payments events](https://razorpay.com/docs/webhooks/payloads/payments/): what `payment.authorized`, `payment.captured` and `payment.failed` hold.
- Razorpay's library for Node.js, `test/utils/razorpay-utils.spec.js` in [razorpay-node](https://github.com/razorpay/razorpay-node): the published example of a webhook signature, which `RazorpaySignatureTest` checks.
