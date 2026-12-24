# E13-08 Refunds: giving a shopper's online payment back through Razorpay

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24), in `api/payment/`, `api/order/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #145 (E13-08), part of epic #23.
Test plan: [../test/issue-145-refunds.md](../test/issue-145-refunds.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Attempt:** one try to pay one order, a row of `payment.payments` (#138). An attempt is **captured** when Razorpay took exactly the order's total for it (#139).
- **Refund:** money that the shop sends back to the shopper for a captured attempt, all of it or a part. Razorpay sends it to the card, bank account or UPI ID that the shopper paid with.
- **Normal refund:** Razorpay's refund without a fee, which reaches the shopper's bank in 5 to 7 working days. An **instant refund** arrives within minutes and may cost a fee; the shop does not use it.
- **Idempotency key:** a name that a request carries, so that sending it twice does it once.
- **Receipt:** the shop's own name for a refund, which Razorpay keeps on it. Razorpay refuses a second refund of one payment with the same receipt.
- **Lease:** a time until which one request or one run of the job has a claim on a refund, so that nobody else asks Razorpay about it meanwhile.
- **Job:** something the program does by itself again and again (#67). `JobRunner` makes sure that one server runs it at a time, and writes `job_succeeded` or `job_failed` for each run.
- **Webhook, message:** what Razorpay sends to the shop by itself when something happens, such as "refund processed" (#140).
- **Caller:** the later ticket that decides that money goes back: a cancel (#137, #153), a parcel that came back (#152), a return (#151), or a payment that came late or twice (#144).

## What was already decided before this document

- **Online payments go back to the original payment method through Razorpay** ([compliance.md](../../product/compliance.md), section 7).
- **The owner's answer of 2026-12-22 on #169:** a refund of an online payment is started within 2 working days of receiving a returned item, or of cancelling an order paid online. Cash on delivery orders are refunded to a UPI ID or bank account that the shopper gives, within 7 working days ([decisions.md](../../platform/decisions.md), "Refunds", owner decision 2026-12-22).
- **No call to Razorpay while a transaction is open** (`ServiceCallGuard`, and the adapter refuses it).
- **Payment never calls order.** It publishes events, and order listens (Rule 7 of `service-boundaries.md`).
- **An order's payment status changes only through `OrderBook`, in statements that `OneWayToMoveAnOrderTest` names** (#139, #142).
- **When a refund starts is not this ticket's.** The callers decide it, and call what this ticket builds.

## Why

A shop that takes money must be able to give it back, once, and never more than it took.
A refund is money that leaves the shop, so the dangers are the opposite of a payment's: paying back twice, paying back more than was paid, or losing a refund that the shopper is owed.
Each of them can come from an ordinary failure: a request sent twice, a time-out after Razorpay already made the refund, or Razorpay's message that never arrives.

## What Razorpay does with refunds

From Razorpay's documentation, read on 2026-12-24 (Sources, below):

| What | Razorpay's rule |
|---|---|
| Which payments | Only a payment in the status `captured` can be refunded |
| How much | At least ₹1. Several partial refunds of one payment are allowed, "as long as their total does not exceed the captured payment amount" |
| `X-Refund-Idempotency` | At least 10 letters, digits, `-` or `_`. The same key with the same body gives back the same refund; with another body it is refused; while the first request is still at work, the answer is `409 Conflict`, and "you may retry" |
| How long a key is kept | Not documented |
| `receipt` | "A unique identifier provided by you". Razorpay treats it as a second idempotency key: a receipt used before for a refund of the same payment is refused with 400 "Duplicate receipt found" |
| Statuses | `pending` (created, being processed), `processed` ("the final state of the refund"), `failed` |
| How long | A normal refund reaches the shopper "within 5-7 working days". How long a refund can stay `pending` is not documented |
| Why one fails | A normal refund of a payment older than 6 months is not possible |
| Messages | `refund.created`, `refund.processed`, `refund.failed` and `refund.speed_changed`, with the refund at `payload.refund.entity` and its payment at `payload.payment.entity` |
| The list of a payment's refunds | `GET /v1/payments/{id}/refunds`, the last 10 by default, up to 100 with `count` |

So a refund needs two guards of the shop's own: the shop must not ask for more than is left, and must never ask a second time for a refund that Razorpay may have made already.
Razorpay's idempotency key alone is not enough, because nobody says how long Razorpay keeps it.

## The refund, step by step

`PaymentApi.refund(RefundPayment)` gives back money of one captured attempt.
A caller names the order, the attempt (`payment`, its id as `PaymentCaptured` names it), the amount, the reason and an idempotency key of its own.
`PaymentApi.taken(order)` lists the order's captured attempts with their amounts, so a caller that only knows the order can name each, with one query and no question to Razorpay.

1. **The row first,** in one short transaction (`Refunds.request`):
   - Hold the attempt's row (`SELECT ... FOR UPDATE`). Every refund of one attempt passes this one lock, so two requests at once are taken one after the other.
   - An attempt that is not this order's, or not captured, gets `NOT_CAPTURED`, and nothing is written.
   - A refund with this key exists already: the same amount and reason is the same refund, which is answered as it stands. Another amount or reason gets `KEY_USED`, and nothing is written.
   - Otherwise the amount must fit into what is left: the attempt's amount, less every refund of it that is not failed or refused (`RefundLimit`). More gets `TOO_MUCH` and the line `refund_too_much`, and nothing is written.
   - The row is written as `REQUESTED`, with a lease of 5 minutes for this request, and the event `RefundRequested` in the same transaction.
2. **Razorpay is asked once,** with no transaction open, and only by the request that wrote the row: `POST /v1/payments/{payment}/refund` with the amount, `speed: normal` and the receipt, and the refund's id as both `X-Refund-Idempotency` and `receipt`. The body is made from the row alone, so it is the same every time.
3. **The answer is written** in a second short transaction (`RazorpayRefunds.write`): `PENDING`, `PROCESSED` or `FAILED` with Razorpay's refund id, or `REFUSED` when Razorpay refused to make it. A refund that becomes `PROCESSED` publishes `RefundProcessed` in the same transaction.
4. **No answer** (a time-out, no connection, Razorpay busy, `409`, or an answer that the shop cannot read): the row stays `REQUESTED`, and the job finishes it after the lease. The request answers `REQUESTED`.

The answer (`RefundAnswer`) has one of four outcomes: `ASKED` with the refund, or `NOT_CAPTURED`, `TOO_MUCH` or `KEY_USED` with none.
Every answer that names a refund says how it stands: `REQUESTED`, `PENDING`, `PROCESSED`, `FAILED` or `REFUSED`.
So **a caller never needs to ask again:** once it has any of these, the shop owns the rest.
A repeat of the same request answers the row as it stands, and never asks Razorpay itself.
Two requests at once with the same key write one row, and only the first asks Razorpay.
Ten requests at once with ten keys for the whole amount write one row, and the nine others get `TOO_MUCH`.

### Finding a refund before making another

A row that stays `REQUESTED` is one whose request may or may not have reached Razorpay.
The job looks at it after its lease (below), and **asks Razorpay for the attempt's refunds first** (`GET /v1/payments/{payment}/refunds?count=100`).
A refund whose receipt is the row's id is the one: it is written, and nothing is sent.
Only when none has it is the refund asked for again, with the same key and the same body.
So a refund that Razorpay made after the shop stopped waiting is found, and never made twice, also when Razorpay has forgotten the key; then its receipt would refuse a second one anyway.

### Never more than was captured

`RefundLimit` (pure, with its own unit test) says what is left: the attempt's amount less the refunds that count, which are those `REQUESTED`, `PENDING` or `PROCESSED`.
A failed or refused refund gave nothing back, so it counts no more.
`Refunds.request` asks it under the lock of the attempt.
**The database checks it again,** as a second door: the trigger `refunds_within_the_capture` holds the attempt's row, adds up the refunds that count, and refuses a row that takes them past the amount, or a refund of an attempt that is not captured.
It runs before the row is written.
After the write, the row's reference to its attempt has already taken a shared lock of the attempt's row, and two writers at once that each hold one and wait for the other's to go deadlock; a planted mistake run showed it, and T1 now writes two at once ten times.
So also a mistake in the Java code can never write refunds of more than was taken.

## The table `payment.refunds`

| Column | What it holds |
|---|---|
| `id` | The refund, also Razorpay's receipt and idempotency key |
| `payment_id`, `order_id` | The attempt, and its order. Both together refer to the attempt, so a refund never names another order's attempt |
| `idempotency_key` | The caller's key, once for each attempt |
| `amount_paise`, `currency` | At least ₹1, in rupees |
| `reason` | `CANCELLED`, `SENT_BACK`, `RETURNED`, `PAID_LATE` or `PAID_TWICE` |
| `status` | `REQUESTED`, `PENDING`, `PROCESSED`, `FAILED` or `REFUSED` |
| `razorpay_refund_id` | Razorpay's id, `rfnd_` and 14 letters or digits, once known, and never another |
| `requested_at`, `ended_at` | When the row was written, and when it became `PROCESSED`, `FAILED` or `REFUSED` |
| `next_check_at` | When the job looks at it next, or the end of a lease. Infinity once it has ended |

The trigger `refunds_only_move_on` allows six moves, from `REQUESTED` to each of the four others and from `PENDING` to `PROCESSED` or `FAILED`, and no other change but `next_check_at` while a refund is open.
`pk_app` may not delete a refund.

## Razorpay's messages

`RazorpayEvents.read` names `refund.processed` and `refund.failed` as refunds, with the refund's id from `payload.refund.entity.id`.
They are kept like every message, with Razorpay's refund id in the new column `razorpay_refund_id` of `payment.payment_events`, and the listener `payment.settle_razorpay_event` gets a step for them:

1. It asks Razorpay for the refund (`GET /v1/refunds/{id}`), as it asks for a payment (#140): a message may be old, and only Razorpay's answer counts.
2. It finds the shop's row by Razorpay's refund id, or else by the receipt, which is how a row whose request timed out is found.
3. It writes what Razorpay said, as the job does, and marks the message `SETTLED`.

A refund that the shop did not make, such as Razorpay's auto-refund of an authorized payment (#143) or one made by hand in Razorpay's dashboard, changes nothing: the message is `KEPT`, with the line `razorpay_refund_not_ours`.
`refund.created` and `refund.speed_changed` stay `KEPT`, as before.
A repeated `refund.processed` changes nothing: the row moves on only from an open status, and the event is published only by that move.

## The watch: the job `refund_reconciliation`

`RefundReconciliation` in `payment.internal`, every 5 minutes, at most 5 minutes.
It takes one due refund at a time from `payment.refunds`, with `FOR UPDATE SKIP LOCKED` and a lease of 5 minutes, as `payment_reconciliation` of #143 does, and asks Razorpay with nothing held.

| The refund is | The job |
|---|---|
| `REQUESTED`, after its lease | Finds it among the attempt's refunds by its receipt, or asks for it again with the same key, as above |
| `PENDING` | Asks Razorpay for it by its id |

What follows (`RefundWatch`, a pure rule with its own unit test):

| Heard | Next look |
|---|---|
| `PROCESSED`, `FAILED` or `REFUSED` | Never: infinity |
| `PENDING` | After a quarter of the refund's age, from 15 minutes to 6 hours |
| No answer | In 15 minutes. A refund never ends without an answer |

**A next look that is not after the run's start ends the run with `job_failed`,** before it is written, as in #143: so a mistake in the rule can never make one run ask Razorpay about one refund again and again.
At every run while any refund has waited more than 2 days without being processed, the job logs `refunds_waiting` with a `count`, for the alarm of #177. Two days, because the owner promises that a refund starts within 2 working days.

## What order does with it

Payment publishes two events, and order listens:

| Event | When | Order's listener |
|---|---|---|
| `RefundRequested` | With the row | `order.note_refund_requested`: writes the refund into `orders.refunds_heard`. An order that is `CANCELLED`, `RTO` or `RETURNED`, paid online, with its payment `CAPTURED`, `FAILED` or `REFUNDED`, gets `REFUND_PENDING` |
| `RefundProcessed` | With the move to `PROCESSED` | `order.note_refund_processed`: writes when the refund was processed. When every refund that order heard of is processed, its payment becomes `REFUNDED`. And `order.refund_processed_email` writes one email for each refund |

- **A refund of an order that goes on,** such as the second of two payments of a confirmed order (#144), leaves its payment `CAPTURED`: the order is still paid. Its shopper still gets the email of the refund.
- **So a caller moves the order first, then asks for the refund,** as the lifecycle's table says.
- **Order keeps its own record of the refunds it heard of,** the table `orders.refunds_heard`: the refund's id, its amount, and when it was processed. Both listeners hold the order's row (`SELECT ... FOR UPDATE`) first, write what they heard, and then work out the payment status from that table alone. So the events may arrive in any order, twice, or at the same moment: two refunds of one order that end together are taken one after the other, and the second sees the first. A `RefundProcessed` that comes before its `RefundRequested` writes the refund as processed at once, and the late `RefundRequested` changes nothing.
- **A failed or refused refund leaves the order `REFUND_PENDING`:** the shop still owes the money. The line `refund_failed` or `refund_refused` at `ERROR` tells a person, and the runbook's section "A refund failed" says what to do. Payment publishes no event for it, so it stays open in `orders.refunds_heard` until a later ticket says how it ends (What later tickets must do, below).
- `OrderBook.markRefundPending` and `OrderBook.markRefunded` are the third and fourth statements that change an order, each only its payment status, and `OneWayToMoveAnOrderTest` names them.

### The email

"Your refund for order PK2612-00042 is on its way": the amount, that it goes back to the card, account or UPI ID that the shopper paid with, that banks usually show it within 5 to 7 working days, and the order's page.
Its key is `order.refund_processed/<refund id>`, so a repeated event writes one email.
There is no separate "refund started" email: the callers' own emails (a cancel, a return) say that a refund starts, and a normal refund is usually processed within minutes, so two emails would come together.

### What `Captures.settle` and `moneyOf` read of a refunded payment

Nothing: a refund is only made of a captured attempt, and neither ever asks Razorpay again about one.
`moneyOf` answers `TAKEN` from the row, and a repeated `payment.captured` message stops at the captured attempt (#140).
Should Razorpay be asked anyway, a refunded payment of a captured attempt changes nothing: `Captures` writes a mismatch only from `CREATED` or `AUTHORIZED`.
A test pins both.

## What admins see

The page of an order in admin (`/admin/orders/<number>`, #147) gets a section "Refunds" under "Payments" when the order has any: for each, what it is (requested, waiting at Razorpay, processed, failed, refused), the amount, why, when it was asked and when it ended, and Razorpay's refund id, by which a person finds it in Razorpay's dashboard.
`GET /api/v1/admin/orders/{number}` gives it as `refunds`, from `PaymentDataApi.refundsOf`, so the admin door of #147 covers it: a shopper or a stranger is refused.
There is no button to refund: who may refund in admin, and when, is the callers' question (E20-11 for staff roles).

## The shopper's copy of their data

The copy of #166 gets the part `refunds`, from `PaymentDataApi.refundsOf`: every refund of the shopper's orders, with its amount, reason, status, moments and Razorpay's id.

## Logs

| Event | Level | When |
|---|---|---|
| `refund_requested` | INFO | A row was written, with the order's id, the attempt's number, the amount and the reason |
| `refund_too_much` | WARN | A caller asked for more than is left of the attempt. Nothing is written. A caller of the shop's own never should, so it is a mistake to look at |
| `refund_processed` | INFO | Razorpay processed it |
| `refund_not_checked` | WARN | Razorpay did not answer about a refund, with the failure's kind |
| `refund_failed` | ERROR | Razorpay says that it failed: the money is still the shop's, and the shopper is owed it |
| `refund_refused` | ERROR | Razorpay refused to make it, with its `code` and `reason` from the adapter's line |
| `refund_differs` | ERROR | Razorpay names a refund of the shop's with another payment, amount or currency, or ended in another way than the row says. Nothing is written |
| `refunds_waiting` | WARN | Each run while any refund waits more than 2 days, with `count` |
| `razorpay_refund_not_ours` | INFO | A refund message about a refund that the shop did not make |

## Edge cases

| Situation | What happens |
|---|---|
| The same request twice, or ten at once | One row, one refund at Razorpay; every answer names the same refund |
| The same key with another amount | `KEY_USED`, nothing written |
| Ten keys at once, each for the whole amount | One row; nine `TOO_MUCH` |
| ₹600 and then ₹500 of ₹1,000 | The second is `TOO_MUCH`; ₹400 fits |
| A refund failed, and the whole amount is asked again with a new key | Allowed: the failed one gave nothing back |
| Razorpay made the refund, and the answer timed out | `REQUESTED`; the job finds it by its receipt and sends nothing; or `refund.processed` arrives first and is written by its receipt |
| The program stopped after the row, before asking Razorpay | The job finds no refund with the receipt, and asks once, with the same key |
| Razorpay answers `409`, another request with the key is at work | `REQUESTED`, and the job looks after the lease |
| Razorpay refuses (another `4xx`) | `REFUSED`, `refund_refused`; the order stays `REFUND_PENDING` for a person |
| `refund.failed` | `FAILED`, `refund_failed`; the order stays `REFUND_PENDING` |
| `refund.processed` ten times at once | One `PROCESSED`, one `RefundProcessed`, one email, `REFUNDED` once |
| A refund of an attempt that is not captured, or of another order | `NOT_CAPTURED` |
| Asked inside an open transaction | Refused: `ServiceCallGuard` and the adapter |
| A refund made by hand in Razorpay's dashboard | Not known to the shop; Razorpay itself refuses refunds past the captured amount, so a later refund of the shop's can never take more |

## Questions on the ticket, and how they were settled

The ticket's seven questions, with the recommended option each ([decisions.md](../../platform/decisions.md), "Refunds of online payments", 2026-12-24).
Only the fourth costs money, and it is asked on #145; nobody waits for it.

1. **Full or partial?** The amount is a parameter, never more than was captured less what was refunded. The callers ask for the full amount until the owner says otherwise.
2. **Automatic, or a button?** The callers' question. This ticket offers the method that both would call.
3. **The delivery fee?** The callers' question, because it depends on why the money goes back.
4. **Normal or instant?** Normal: no fee. Instant refunds may cost a fee, which is money: **asked on #145**, with normal recommended.
5. **The emails' words and the time they promise?** One email when Razorpay processed the refund, promising what Razorpay documents, 5 to 7 working days. The review of #174 reads it before launch.
6. **Who may refund in admin?** Nobody presses a button at launch; admins see refunds only. Staff roles are E20-11.
7. **Cash on delivery?** The owner answered on #169: to a UPI ID or bank account that the shopper gives, within 7 working days. Recording such a refund on the site needs a form for admins and keeps a shopper's bank details, which is not small, so it stays out of this ticket; a comment on #145 says so.

Settled while building it, also delegated:

8. **A refund names one captured attempt,** not an order, because an order can have two captured attempts (#144).
9. **Its id is Razorpay's receipt and idempotency key,** and the shop looks for it among the payment's refunds before it asks again.
10. **Only the request that wrote the row asks Razorpay;** every later look is the job's. A caller never needs to ask again.
11. **A failed or refused refund is not tried again by itself,** because something is wrong that a person has to see. It gave nothing back, so a new refund with a new key may be asked.
12. **The order's payment status follows payment's events:** `REFUND_PENDING` when a refund of an ended order is requested, `REFUNDED` once every refund of the order is processed. Order works it out from its own table `orders.refunds_heard` under the hold of the order's row, and not from a flag in the event, so the order in which the events arrive never matters.
13. **The stand-in reads a request whole before a fault makes it wait,** so a refund whose answer comes too late is still made, as at Razorpay. A test needs that to show that the shop finds such a refund and never makes it twice.

## What later tickets must do

- **#137 and #153 (cancels), #151 (returns), #152 (parcels that came back):** move the order first, then, in a listener of the move's event with no transaction open, call `PaymentApi.taken(order)` and `PaymentApi.refund` for each captured attempt, with a key made from the move's id and the attempt's id (for example a name-based UUID of both), and the full amount. Say in the order's own email that a refund starts.
- **#144 (late and double payments):** refund the attempt of the `PaymentCaptured` that cannot confirm an order, with `PAID_LATE` or `PAID_TWICE`, and the attempt's id as the key.
- **#177 (alarms):** `refund_failed`, `refund_refused`, `refund_differs`, `refunds_waiting` (its `count`), and a heartbeat alarm for `refund_reconciliation`. The runbook's section "A refund failed" is the alarm's link.
- **#174 (the review before launch):** read the email of a refund.
- **E18-08 (staging):** ask Razorpay's test mode for a refund once, and look at its messages: their `receipt`, and whether `pending` comes first on the new account.
- **E20-11 (staff roles):** a button "Refund again" for a failed or refused refund, if the owner wants one. Order hears only that a refund was asked for and that it was processed, so a failed or refused refund stays open in `orders.refunds_heard`, and the order stays `REFUND_PENDING` even after a new refund that replaces it is processed. That ticket must also tell order that the failed one ended, for example with an event of payment's that order writes into `orders.refunds_heard`, and test that the order then becomes `REFUNDED`.

## What is cut

- **Deciding when a refund starts,** and any caller: those are the callers' tickets.
- **Instant refunds,** until the owner answers.
- **Recording a refund of cash on delivery** made to a UPI ID or bank account.
- **A credit note** for a refund of an invoiced order: E15-04.
- **Refunds made by hand in Razorpay's dashboard:** the shop does not adopt them; their messages are kept.
- **Trying a failed or refused refund again by itself.**

## Sources

- Razorpay, [Create a normal refund](https://razorpay.com/docs/api/refunds/create-normal/): the body, `X-Refund-Idempotency` ("at least 10 characters long and can contain alphabets, numbers, hyphens and underscores only"), the `409` while a request is at work, `receipt` "treated as an idempotency key", the least amount of ₹1.
- Razorpay, [Refunds](https://razorpay.com/docs/payments/refunds/): only captured payments, several partial refunds up to the captured amount, the statuses, 5 to 7 working days, why a refund fails.
- Razorpay, [Refunds API](https://razorpay.com/docs/api/refunds/) and [Fetch multiple refunds of a payment](https://razorpay.com/docs/api/refunds/fetch-multiple-refund-payment/): the last 10 by default, `count` up to 100.
- Razorpay, [Refund webhooks](https://razorpay.com/docs/webhooks/payloads/refunds/): the four events, and where the refund and its payment stand.
