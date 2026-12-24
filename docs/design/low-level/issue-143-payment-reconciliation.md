# E13-06 Payments that hang: the job that watches money which Razorpay has not taken

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24), in `api/payment/` and `api/order/`.**
Ticket: #143 (E13-06), part of epic #23.
Test plan: [../test/issue-143-payment-reconciliation.md](../test/issue-143-payment-reconciliation.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Attempt:** one try to pay one order, a row of `payment.payments` with at most one Razorpay order (#138).
- **Razorpay order:** Razorpay's record of an amount to be paid, which the shop creates for an attempt. A shopper can pay it more than once, and each try is a payment of it.
- **Authorized:** the bank has set the shopper's money aside for the shop, and it is not the shop's yet.
- **At work:** Razorpay calls the payment `created`: it waits for the bank or the shopper, such as a UPI request in the shopper's app.
- **Captured:** the money is taken. Only a capture of exactly the order's total counts as paid (#139).
- **Automatic capture:** Razorpay captures an authorized payment by itself. The shop never captures: no code of it asks Razorpay to.
- **Late authorization:** a payment that Razorpay first marked failed, and that the bank confirms later. Razorpay asks the bank about it for 3 days.
- **Auto-refund:** Razorpay gives back an authorized payment that nobody captured in time.
- **Stuck:** an attempt whose money Razorpay holds and has not taken, or about which Razorpay gives no answer, an hour after the attempt began.
- **Job:** something the program does by itself again and again (#67). `JobRunner` makes sure that one server runs it at a time, with a lock in the database (ShedLock), and writes `job_succeeded` or `job_failed` for each run.
- **Lease:** a time until which one run of the job has a claim on an attempt, so that another run leaves it alone.

## What was already decided before this document

- **Only a payment that Razorpay captured, for exactly the order's total in INR, confirms an order** (#139). `Captures.settle` is the one place that writes a capture, and `PaidOrders.confirm` the one way to confirm.
- **An online order is cancelled only after its stock hold of 30 minutes, and never while money of exactly its total is captured, authorized or at work at Razorpay** (#142). Order's job `payment_expiry` asks `PaymentApi.moneyOf` and acts on its answer.
- **Payment never calls order** (Rule 7 of `service-boundaries.md`). A capture reaches order as the event `PaymentCaptured`, whose listener `order.confirm_paid_order` confirms.
- **No call to Razorpay while a transaction is open** (`ServiceCallGuard`).
- **A late capture after the cancel, and a capture whose stock went back, are #144's.** Refunds are #145's.

## Why

Since #142 an order whose money Razorpay holds and has not taken waits, and `payment_expiry` asks about it every minute.
When the money stays so, the order waits for ever, Razorpay is asked 1,440 times a day, and nobody is told that a shopper's money is held.
And once an order is cancelled, nobody asks Razorpay about its attempts again.
A payment that the bank confirms late, which Razorpay then captures by itself, reaches the shop only through Razorpay's message.
When that message is lost too, the shop has the shopper's money for a cancelled order and does not know it.

## What Razorpay does with money that waits

From Razorpay's documentation, read on 2026-12-24 (Sources, below):

| What | Razorpay's rule |
|---|---|
| Who captures | Automatic capture is "the default setting for all customers". It captures payments authorized within its window |
| The window of automatic capture | Set in Razorpay's dashboard, from 12 minutes to 3 days after the payment was created. 3 days is the default and the most |
| An authorized payment nobody captures | Given back to the shopper (auto-refund). With manual capture, after the manual window, also at most 3 days |
| A payment at work with no answer from the bank | Marked failed after 10 minutes |
| A failed payment | Razorpay asks the bank for 3 days after the payment was created, and may then call it authorized (late authorization) |
| Capturing after an auto-refund | Not possible. Refunds need a captured payment, and no way to release an authorized one is documented |
| A Razorpay order | Has no end of its own. It is `paid` once a payment of it is captured, and takes no more payments then |

So **3 days after a payment was created, Razorpay can no longer capture it by itself:** its longest window is over, and it has stopped asking the bank.
Before that moment, any payment of the attempt, authorized, at work or failed, may still become the shop's money.

## The times of one attempt

All counted from the moment the attempt began, which is at most 23 minutes after the order was placed (#141):

| When | What happens |
|---|---|
| 0 to 1 hour | The page's report (#139), Razorpay's messages (#140) and, from 30 minutes after placing, order's job `payment_expiry` (#142) |
| 1 hour | **This job's first look.** An hour after the attempt began is at least 30 minutes after the order's stock hold ended |
| Then, while stuck | Asked again every 15 minutes, and counted in `payments_stuck` |
| Then, while quiet | Asked again after a quarter of the attempt's age: from 15 minutes up to 12 hours |
| 3 days after a payment was created | Razorpay can no longer capture that payment by itself |
| 4 days after the attempt's newest payment, or after its start when it has none | **The watch ends.** A day more than Razorpay's 3, so that a capture of the last moment is never missed |

**Quiet** means that Razorpay holds no money of the attempt that it has not taken: its payments failed, or are not what was asked, or there are none.
A quiet attempt is still watched, because a failed payment can still be authorized late and captured.

## The job

`PaymentReconciliation` in `payment.internal` is a `Job` called `payment_reconciliation`.

| | Value | Why |
|---|---|---|
| Name | `payment_reconciliation` | The alarm of #177 looks for its `job_succeeded` |
| Every | 5 minutes | The shortest time between two looks at one attempt is 15 minutes, so a run every 5 minutes finds each attempt soon after it is due |
| At most | 5 minutes | After this long another server may begin a run |

It lives in payment, because only payment knows the attempts and talks to Razorpay.
It asks about every attempt that Razorpay could still pay, also those whose orders are cancelled or confirmed, because order never asks about those again.

### Which attempts

An attempt is watched when it has a Razorpay order and is not captured, that is `CREATED`, `AUTHORIZED` or `MISMATCHED`, and it began more than an hour ago.
`CREATING` and `NOT_CREATED` never had a Razorpay order that a browser saw, so nobody can have paid them.
An attempt that began exactly an hour ago waits for the next run.

### One attempt at a time, with a lease

As in order's job (#142), Razorpay is asked with no transaction open, so the job keeps a table of its own: `payment.attempt_checks`, one row for each watched attempt.

| Column | What it holds |
|---|---|
| `attempt_id` | The attempt, once |
| `next_check_at` | When the job looks at it next. Minus infinity before its first look, and infinity once the watch has ended |
| `stuck_since` | The first look of the present stuck spell, or nothing |
| `given_up_at` | When the job gave the attempt up, or nothing. It never changes again |

1. **At the start of a run**, every watched attempt that has no row gets one, at minus infinity, so it is looked at first. Two runs at once write each row once (`ON CONFLICT DO NOTHING`).
2. **The claim** takes the row with the earliest `next_check_at` that is due, with `FOR UPDATE SKIP LOCKED`, and moves it to the end of its lease, 5 minutes on. Until then every other run leaves the attempt alone. When a run dies on its way, the first run after the lease takes it again.
3. **The look** asks Razorpay and writes what it hears, then sets the row's next moment, which is always after the start of the run: so a run looks at each attempt at most once.
   The job checks this itself: a next moment that is not after the start of the run ends the run with `job_failed` before that moment is written, so the attempt keeps its lease.
   So a mistake in the rule can never make a run ask Razorpay about one attempt again and again, in a loop that nothing stops.

Each statement commits by itself, so no lock outlives it.
A look that breaks off ends the run, and `JobRunner` writes `job_failed` with why. The attempt keeps its lease, so the next runs take every other attempt first.

### The look

The job reads the attempt again first. One that is captured now, by the page, a message or order's job, is done: its row gets infinity, and Razorpay is not asked.

Otherwise the job asks Razorpay for **every payment of the attempt's Razorpay order**, and writes what it hears, exactly as `moneyOf` does since #142 (both call `RazorpayMoney.ask`):

| What Razorpay says of a payment | What is written |
|---|---|
| Captured, or refunded | `Captures.settle`: `CAPTURED` with `PaymentCaptured` for exactly the amount, `MISMATCHED` for anything else |
| Authorized, for exactly the amount | The attempt becomes `AUTHORIZED` with the payment's id, if it was `CREATED` |
| Authorized, for another amount | `Captures.settle`: `MISMATCHED` |
| At work, or failed | Nothing |

A capture publishes `PaymentCaptured` in the same transaction as it is written.
Its listener in order confirms the order, or, when the order was cancelled or its stock went back, logs `captured_payment_without_order` for #144.
So the job confirms nothing itself, and payment calls nobody.

What follows, by what the look heard (`AttemptWatch`, a pure rule with its own unit test):

| Heard | And | The attempt is | Its row |
|---|---|---|---|
| A capture of exactly the amount | | Done | Infinity |
| Money of exactly the amount, authorized or at work | Before the watch's end | **Stuck** | `stuck_since` kept or set, next in 15 minutes |
| No answer from Razorpay | | **Stuck** | The same. The job never ends a watch without an answer |
| Money of exactly the amount, authorized or at work | After the watch's end | **Given up** | `given_up_at`, infinity, and the line `payment_given_up` |
| No money that Razorpay holds | Before the watch's end | Quiet | `stuck_since` cleared, next after a quarter of the attempt's age, from 15 minutes to 12 hours, and never later than a second after the watch's end |
| No money that Razorpay holds | After the watch's end | Done | Infinity |

"After the watch's end" means later than the moment itself: a look at exactly 4 days after the newest payment still waits.

**A capture always wins.** The job gives up only when Razorpay can no longer capture by itself, and an attempt that is captured after all, at any time and by any path, is `CAPTURED` with its event as usual.

### The end of a stuck payment

In the usual case Razorpay ends it within its 3 days:

- **It captures the money** (automatic capture, or a person in Razorpay's dashboard). The job, a message or order's job hears it, and the order is confirmed if its stock is still held, or waits for #144.
- **It gives the money back** (auto-refund). The payment is then refunded, `Captures.settle` writes `MISMATCHED` with `REFUNDED` and logs `payment_mismatch` for a person, as #139 does for every refunded payment, and order's job cancels the order, which no money pays now.

When neither has happened 4 days after the attempt's newest payment, something at Razorpay is not as documented.
The job then gives the attempt up, and logs `payment_given_up` at `ERROR` for a person, who checks in Razorpay's dashboard that the money goes back.

### What `moneyOf` reads of it

`PaymentApi.moneyOf` keeps asking Razorpay about every attempt, as in #142, with one change.
**Money of an attempt that the job gave up does not count as on its way.**
So when Razorpay still calls it authorized after the watch, `moneyOf` answers `NONE`, and order's job cancels the order once, as for any order whose money did not come, with its email.
A capture of a given-up attempt still answers `TAKEN`.

The mark is read with one query of `payment.attempt_checks` for the order's attempts.
Only the job decides it, from Razorpay's own answer and its own clock, so `moneyOf` and the job never disagree about when a watch ends.

### What changes in order's job

**An order that still waits an hour after it was placed is looked at every 15 minutes,** not every minute.
Its stock went back at minute 45 (the sweeper of #124), and payment's job watches its money and publishes a capture as soon as it hears one.
Order's job only needs to notice an end that is no capture: a refund, or an attempt given up.
Before an hour, it looks every minute, as in #142.
The claim of `orders.payment_expiry_checks` now also gives back when the order was placed.

## Logs

All lines carry the field `job` (#67), and name orders and attempts only by their ids.

| Event | Level | When |
|---|---|---|
| `job_succeeded` | INFO | Each run, with `count`: the attempts whose watch ended in it, captured, done or given up |
| `payments_reconciled` | INFO | A run that looked at any attempt, with `looked`, `captured`, `stuck`, `quiet`, `done` and `givenUp` |
| `payments_stuck` | WARN | **Each run while any attempt is stuck**, with `count`: every stuck attempt that is not captured, also those that this run did not look at. No personal data |
| `payment_not_checked` | WARN | Each attempt that Razorpay did not answer about, with the order's id, the attempt's number and the failure's kind |
| `payment_given_up` | ERROR | An attempt given up, with the order's id, the attempt's number and its Razorpay order, by which a person finds it in Razorpay's dashboard |
| `payment_mismatch`, `payment_captured_twice`, `captured_payment_without_order` | ERROR | As before, from #139 and #142 |

`payments_stuck` counts from the table, not from the run's looks, so the alarm of #177 sees the same number at every run until the payment ends.
A run with nothing stuck writes no such line.

## Edge cases

| Situation | What happens |
|---|---|
| An attempt that began exactly an hour ago | Not looked at; the next run takes it |
| Authorized, and Razorpay captures it a day later; its message lost | The job hears the capture: `CAPTURED`, `PaymentCaptured`, and the order confirmed, or `captured_payment_without_order` when its stock went back |
| Authorized, and Razorpay gives it back on day 3 | `MISMATCHED` with `REFUNDED`, one `payment_mismatch`, and the order cancelled once with its email |
| Still authorized at exactly 4 days after the payment was created | Still stuck, asked again in 15 minutes |
| Still authorized at the first look after that, up to 15 minutes later | Given up, one `payment_given_up`, never looked at again; order's job cancels the order once |
| Captured in the last minute before the give-up | Taken, confirmed, never given up and never cancelled |
| Captured after the give-up, which Razorpay says cannot happen | `CAPTURED` all the same, and the order confirmed or named for #144 |
| A UPI request still at work after an hour | Stuck until Razorpay says it failed, which it does after 10 minutes without the bank's answer; then quiet |
| The order was cancelled at 30 minutes, its payment failed; the bank confirms it on day 2 and Razorpay captures; the message is lost | A quiet look after a quarter of the attempt's age finds the capture: `CAPTURED`, and `captured_payment_without_order` for #144 |
| Razorpay is away | Every attempt looked at is stuck for as long, `payment_not_checked` for each, and asked again in 15 minutes. No watch ends without an answer |
| Two runs at once, or one after a lease ended | Each attempt is claimed by one run; a capture is written once, with one event |
| A message and the job hear the same capture | One `CAPTURED`, one event: `Captures.settle` writes only from an open status |
| An attempt of ten, all quiet, the order cancelled | Each watched on its own, until 4 days after its newest payment |
| Many abandoned windows | Each is asked about 23 times in its 4 days, 15 of them in its first day |

## Questions on the ticket, and how they were settled

The ticket's five questions, with the recommended option each ([decisions.md](../../platform/decisions.md), "Payments that hang (2026-12-24)").
Only the last touches the owner's account, and it waits for nobody.

1. **When does a payment count as stuck?** An hour after its attempt began, which is at least 30 minutes after the order's stock hold. Before that the page, Razorpay's message and order's job are still at it.
2. **How often does the job run?** Every 5 minutes. A stuck attempt is asked about every 15 minutes, a quiet one less often as it ages.
3. **Who gets the alarm, and how?** #177's. This job logs `payments_stuck` with a count at every run while anything is stuck.
4. **Should the job check refunds that Razorpay never confirms?** Not here: refunds do not exist before #145, which watches its own.
5. **What does the runbook tell the family?** The section "Payments stuck" of [runbook.md](../../platform/runbook.md), drafted here for the owner to read at the review. It says never to capture by hand.

Settled while building it, also delegated:

6. **A stuck payment is never given up while Razorpay can still capture it by itself,** which is up to 3 days after it was created; the job waits a day more. Before that, the order waits.
7. **The shop never captures and never refunds a stuck payment by itself.** Both are money, and a capture whose stock went back needs #144 anyway.
8. **The job watches attempts whose orders no longer wait,** until their watch ends, so that a late capture is found when Razorpay's message about it is lost.
9. **The give-up is a mark of the job, which `moneyOf` reads,** not a new status of the attempt: an attempt only moves on along the moves of #139, and a capture after the give-up must still be written.
10. **Order's job looks every 15 minutes at an order that waits more than an hour.**
11. **The shop relies on Razorpay's automatic capture, the default.** With manual capture every payment would hang until Razorpay gives it back. The question of #139 ("does Razorpay capture by itself?") is answered by Razorpay's documentation; the runbook asks the owner to keep it on, and a comment on #143 says so.

## What later tickets must do

- **#144 (late payments):** a capture that this job finds after the cancel reaches `PaidOrders.confirm` like any other, and is logged as `captured_payment_without_order`. Begin there.
- **#145 (refunds):** a refund that Razorpay does not confirm needs its own watch. `RazorpayMoney` and `AttemptWatch` show the shape.
- **#177 (alarms):** a heartbeat alarm for `payment_reconciliation`, and alarms on `payments_stuck` (its `count`) and `payment_given_up`. The runbook's section "Payments stuck" is the alarm's link.
- **E18-08 and E19-02 (Razorpay's account):** keep automatic capture on, with its window at the default of 3 days.
- **#147's page of an order in admin:** may show that an attempt is stuck or given up, from `payment.attempt_checks`.

## What is cut

- **Capturing or refunding a stuck payment,** by the shop or by a button for admins: money, and #144 and #145.
- **An email to the shopper while their payment is stuck.** Their order's page says "We have a payment for this order and are checking it" (#141), and the email of the cancel says that money which left their account goes back.
- **Reading the rows of `payment.payment_events` without an outcome** (#140's hint): the job asks about every attempt that is not captured anyway, also those whose message's listener gave up.
- **The times as settings:** they are constants, like the sweeper's and order's job's, so that two copies of the program never disagree.

## Sources

- Razorpay, [Payments](https://razorpay.com/docs/payments/payments/): the states of a payment; an authorized payment "is auto-refunded to the customer if not captured within 3 days of creation".
- Razorpay, [Capture settings](https://razorpay.com/docs/payments/payments/capture-settings/): automatic capture is "the default setting for all customers"; its window and the manual one go from 12 minutes to 3 days, "the maximum value (default)".
- Razorpay, [Late authorisation](https://razorpay.com/docs/payments/payments/late-authorisation/): a payment with no answer for 10 minutes is marked failed, and Razorpay asks the bank about it for 3 days after its creation.
- Razorpay, [Auto-refunds](https://razorpay.com/docs/payments/refunds/auto-refunds/): only authorized payments are given back so, and an auto-refund is a refund like any other.
- Razorpay, [Capture a payment](https://razorpay.com/docs/api/payments/capture/) and [Refunds](https://razorpay.com/docs/api/refunds/): refunds need a captured payment.
- Razorpay, [Orders](https://razorpay.com/docs/payments/orders/): `created`, `attempted` and `paid`; a paid order takes no more payments.
