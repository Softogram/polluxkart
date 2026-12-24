# E13-05 Payments that run out: the job that cancels unpaid online orders

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24), in `api/order/`, `api/payment/` and `api/notification/`.**
Ticket: #142 (E13-05), part of epic #23.
Test plan: [../test/issue-142-payment-expiry-job.md](../test/issue-142-payment-expiry-job.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Attempt:** one try to pay one order, a row of `payment.payments` with at most one Razorpay order (#138).
- **Razorpay order:** Razorpay's record of an amount to be paid, which the shop creates for an attempt. A shopper can pay it more than once, and each try is a payment of it.
- **Authorized:** the bank has set the shopper's money aside for the shop, and it is not the shop's yet.
- **Captured:** the money is taken. Only a capture of exactly the order's total counts as paid (#139).
- **Stock hold:** the 30 minutes for which an order paid online holds its units (#133).
- **Time to pay:** the first 25 minutes after placing, in which Razorpay's window may be open (#138).
- **Sweeper:** inventory's job `reservation_expiry`, which gives back a reservation that is still active 15 minutes after its hold ended (#124).
- **Job:** something the program does by itself again and again (#67). `JobRunner` makes sure that one server runs it at a time, with a lock in the database (ShedLock), and writes `job_succeeded` or `job_failed` for each run.
- **Lease:** a time until which one run of the job has a claim on an order, so that another run leaves it alone.
- **Listener:** code that runs after an event is saved, and again until it succeeds.

## What was already decided before this document

- **The stock hold is 30 minutes, counted from placing** (delegated choice, 2026-12-21, #123 and #133).
- **The time to pay is 25 minutes, and "Pay now" stops 2 minutes before its end** (#138, #141).
- **The sweeper gives a reservation back 15 minutes after its hold, and the order service's job must act first** (#124).
- **Only a payment that Razorpay captured, for exactly the order's total in INR, confirms an order** (#139). `PaidOrders.confirm` is the one way to confirm, and it keeps the stock first.
- **An order's status changes only through `OrderStates.move`**, with a key so that a repeat changes nothing (#146). The transition table allows the shop to move `PENDING_PAYMENT` to `CANCELLED`.
- **The job lives in order,** because only order knows which orders wait for their payment, **and payment never calls order** (Rule 7 of `service-boundaries.md`).
- **No call to another service, or to Razorpay, while a transaction is open** (`ServiceCallGuard`).

## Why

An online order holds its units from the moment it is placed.
When the shopper never pays, those units stay held, and nobody else can buy them.
The first version of the shop never ended such holds, and a phone could look sold out for good (audit, section 3.2).
Since #124 the sweeper gives the units back, but it knows nothing of the order: the order would still say "Waiting for payment" for ever.

A shopper may also have paid in the last seconds, and the shop may not have heard of it yet: the window was closed before it reported, and Razorpay's message is late.
So the job never cancels an order without first asking Razorpay what became of its money.

## The times of one online order

All counted from the moment it was placed:

| Minute | What happens |
|---|---|
| 0 | The order is placed and holds its units |
| 23 | "Pay now" stops (`OrderPayments.LEAST_TIME_LEFT`) |
| 25 | Razorpay's window closes itself (`payBefore`) |
| 30 | The stock hold ends (`Placements.HOLD_MINUTES`) |
| after 30 | **This job asks payment, and confirms or cancels** |
| 45 | The sweeper gives back a reservation that is still active |

The job never acts at minute 30 itself: an order placed exactly 30 minutes ago is left for the next run.
It runs every minute, so an unpaid order is cancelled between 30 and 31 minutes after it was placed, unless Razorpay is away.

## The job

`PaymentExpiry` in `order.internal` is a `Job` called `payment_expiry`.

| | Value | Why |
|---|---|---|
| Name | `payment_expiry` | The alarm of #177 looks for its `job_succeeded` |
| Every | 1 minute | An order is cancelled within a minute of its hold, well inside the sweeper's 15 minutes |
| At most | 5 minutes | After this long another server may begin a run |

### Which orders

An order is due when it is `PENDING_PAYMENT` with its payment `AWAITING`, and it was placed more than 30 minutes ago.
Only online orders can be `AWAITING` (`orders_status_fits_payment`), so a cash order is never due.
The index `orders_by_status` (status, placed at) finds them.

### One order at a time, with a lease

Asking Razorpay can take seconds, and no transaction may stay open meanwhile.
So the job cannot hold the order's row while it asks.
Instead it keeps a table of its own, `orders.payment_expiry_checks`, with one row for each order that was due: when the job looks at it next.
Each statement commits by itself, so no lock outlives it.

1. **At the start of a run**, every due order that has no row gets one, at minus infinity, so that it is looked at first.
   Two runs at once write each row once (`ON CONFLICT DO NOTHING`).
2. **The claim** takes one row, as a queue of rows in PostgreSQL is taken:

```sql
UPDATE orders.payment_expiry_checks SET next_check_at = :leaseEnds
 WHERE order_id = (
       SELECT c.order_id FROM orders.payment_expiry_checks c JOIN orders.orders o ON o.id = c.order_id
        WHERE o.status = 'PENDING_PAYMENT' AND o.payment_status = 'AWAITING' AND o.placed_at < :placedBefore
          AND c.next_check_at <= :runStarted
        ORDER BY c.next_check_at, o.placed_at, o.id
        LIMIT 1
          FOR UPDATE OF c SKIP LOCKED)
RETURNING order_id
```

- **`FOR UPDATE ... SKIP LOCKED`** passes over a row that another run is taking at this very moment, instead of waiting for it.
  A row that another run took a moment before is read again with its new moment, and left.
- **The lease** is 5 minutes, longer than the most that asking about one order can take (10 attempts, each one request of at most 25 seconds).
  Until it ends, every other run leaves the order alone.
  When a run dies on its way, the first run after the lease takes the order again.
- **Orders never looked at come first, then the one looked at longest ago.** So an order whose Razorpay order keeps failing never stands in front of the others.
- **A run looks at each order at most once.** An order that it leaves waiting gets its next check 30 seconds after the run began, so only the next run, a minute later, takes it again.
- **A look that breaks off ends the run,** and `JobRunner` writes `job_failed` with why, as for every job. The order keeps its lease, so the runs meanwhile take every other order, and the first run after the lease takes it again.

A run claims and looks until no order is left, then logs what it did.

### What payment is asked

`PaymentApi.moneyOf(order)` is new.
Payment reads the order's attempts and asks Razorpay about every attempt that has a Razorpay order: `CREATED`, `AUTHORIZED` and `MISMATCHED`.
An attempt that is `CREATING` or `NOT_CREATED` never had a Razorpay order that a browser saw, so nobody can have paid it; one that is `CAPTURED` is paid, and Razorpay need not be asked.

For each such attempt, payment asks Razorpay for **every payment of its Razorpay order** (`GET /v1/orders/{id}/payments`), with no transaction open.
One question covers both the payment that the shop knows and any that it never heard of, such as one paid in the last seconds whose report never came.
Payment then writes what it heard, through the methods of #139:

| What Razorpay says of a payment | What payment writes |
|---|---|
| Captured, or refunded | `Captures.settle`, as for the page's report: `CAPTURED` with `PaymentCaptured` for exactly the amount, `MISMATCHED` for another one |
| Authorized, for exactly the amount | The attempt becomes `AUTHORIZED` with the payment's id, if it was `CREATED` |
| Authorized, for another amount | `Captures.settle`: `MISMATCHED` |
| Created (still at work, such as a UPI request waiting in the shopper's app) | Nothing |
| Failed | Nothing |

The payments are written in the order in which Razorpay names them, and the first capture of exactly the amount ends the question: a capture may follow an authorization or a mismatch of the same attempt, and the conditional writes of #139 let it.

And it answers with `MoneyOfOrder`, in this order of rules:

| Answer | When |
|---|---|
| `TAKEN` | An attempt is `CAPTURED`, now or before. The answer carries its `PaymentCaptured` |
| `UNKNOWN` | Razorpay gave no answer about an attempt, and none is captured |
| `ON_ITS_WAY` | Razorpay has a payment of exactly the amount that is authorized or still at work, and none is captured |
| `NONE` | Everything else: no attempt, none paid, or only payments that failed or are not what was asked |

The answer also says how many attempts the order has, for the email below.
The adapter asks Razorpay again, at most twice more, when the connection failed or Razorpay was busy, as `fetchPayment` does (#139).

### What the job does with the answer

| Answer | The job | Next check |
|---|---|---|
| `TAKEN` | `PaidOrders.confirm`: the stock is kept and the order confirmed, once, as for the page's report | None needed: the order is confirmed |
| `TAKEN`, and the order cannot be confirmed | Nothing more. `PaidOrders.confirm` has logged `captured_payment_without_order`. The order is never cancelled | Never again: #144 brings the stock back or the money |
| `ON_ITS_WAY` | Nothing: the money may be taken in a moment | At the next run |
| `UNKNOWN` | Nothing, and the run counts it | At the next run |
| `NONE` | Cancels the order | None needed: the order is cancelled |

**The job never cancels while money of the exact amount is with Razorpay,** captured, authorized or still at work.
An authorized payment that stays so for long is #143's to resolve; until then the order waits, and the shopper's page says "We have a payment for this order and are checking it" (#141).

**An order whose money is taken but whose stock went back** is the one that the sweeper reached first, because Razorpay was away for more than 15 minutes.
`PaidOrders.confirm` then finds the reservation released, keeps nothing, and logs `captured_payment_without_order` with "its stock was given back".
The order waits with its money in, and the job does not look at it again (its next check is `infinity`).
The late-capture path of #144 reserves again or refunds.

### Cancelling

In one transaction:

1. The payment status `AWAITING` becomes `FAILED`, as `order-lifecycle.md` says of an expired online order.
2. `OrderStates.move` takes the order from `PENDING_PAYMENT` to `CANCELLED`, by the shop, with the note "The time to pay ran out." for the history that admins read.
   The key of the move is made from the order's id (a name-based UUID of `order.payment_expiry/<order id>`), so every run that cancels the same order makes the same move once.
3. The order's own event `PaymentRanOut` is published, with whether the shopper had started paying.

The first write takes the payment status from `AWAITING` to `FAILED` only while the order is `PENDING_PAYMENT`, and holds the order's row until the transaction ends.
When a payment confirmed the order a moment before, that write changes nothing, and the job cancels nothing.
When a payment comes a moment after, it waits for the row, then finds the order cancelled.
So the move itself is never refused.

The move itself publishes `OrderCancelled` and its audit entry (#146).
The stock and the email follow from `PaymentRanOut`, each through its own listener, after the commit:

- **`order.release_expired_order`** gives the reservation back with `InventoryApi.release`.
  A release that is repeated changes nothing, so the listener may run twice.
  When the program dies after the commit, the event is still there, and the listener runs after the restart.
- **`order.payment_ran_out_email`** writes the email below, only when the order had an attempt.

The order's money is decided before the move, and the stock is given back after it.
If the stock went back first, a capture arriving in between would find the order still waiting and its stock gone, and the order would wait for ever.

### The email

Only when the shopper had started paying, that is when the order has an attempt, also one that Razorpay never created (`order-lifecycle.md`).
A shopper who placed an order and never pressed "Pay" gets no email about it.

Its key is `order.payment_ran_out/<order id>`, so it is written once however often its listener runs.

> Subject: Your order PK2612-00042 is cancelled
>
> We did not receive the payment for order PK2612-00042 within its time to pay, so we have cancelled it.
>
> If money left your account for this order, it goes back to you, and you need to do nothing.
>
> See your order: https://polluxkart.com/account/orders/PK2612-00042

It names no amount, no product and no address: the order's page has them, and an email that lists what was ordered reads like an offer to buy it again.
The order stays in the shopper's history as "Cancelled", with "Online, the payment did not go through." (#136).

### Logs

All lines carry the field `job` (#67), and name orders only by their id.

| Event | Level | When |
|---|---|---|
| `job_succeeded` | INFO | Each run, with `count`: the orders cancelled or confirmed |
| `payments_expired` | INFO | A run that looked at any order, with `cancelled`, `confirmed`, `waiting`, `unchecked` and `leftAlone` |
| `payment_expiry_unchecked` | WARN | A run in which Razorpay gave no answer about some orders, with `count` |
| `payment_not_checked` | WARN | Payment's line for each attempt that Razorpay did not answer about, with the order's id and the failure's kind |
| `captured_payment_without_order` | ERROR | `PaidOrders.confirm`'s line, as before |
| `expired_order_stock_kept` | ERROR | The release of a cancelled order's stock that inventory refuses, which should never happen |
| `job_failed` | ERROR | A run that broke off: the next run carries on |

The alarm of #177 counts `payment_expiry_unchecked` and `job_failed`, and misses a `job_succeeded`.

## Edge cases

| Situation | What happens |
|---|---|
| An unpaid order 30 minutes and 1 second after placing | Cancelled, `FAILED`, its reservation released, one move by the shop |
| Exactly 30 minutes after placing, or 1 second before | Left alone |
| A cash order, a confirmed one, a cancelled one, however old | Never due |
| Paid in the last seconds, and the shop never heard | Razorpay names the capture: `CAPTURED`, the order confirmed with its stock, one email "We have your payment" |
| The shopper's money is authorized | The attempt becomes `AUTHORIZED`, the order waits, asked again each run until Razorpay captures it |
| A UPI payment still waits in the shopper's app | The order waits; when Razorpay says it failed, the next run cancels |
| Razorpay is away | The order stays as it is, and the next run asks again |
| Razorpay is away for more than 15 minutes | The sweeper gives the stock back. Unpaid: the job cancels later, and the release changes nothing. Paid: the order waits for #144, and is never cancelled |
| A capture arrives just after the job's question | The cancel wins at the order's row: the order is cancelled, and the capture logs `captured_payment_without_order` for #144 |
| A capture is confirmed just before the cancel | The cancel's first write finds the order confirmed and changes nothing; the order stays confirmed, and the job never looks at it again |
| Two runs at once | Each order is claimed by one; the same cancel is one move, one release and one email |
| A run dies after claiming, or in the middle | The lease ends after 5 minutes, and a later run takes the order again; the cancel and the release change nothing twice |
| The program dies after the cancel, before the release | `PaymentRanOut` is saved with the move, and its listener releases after the restart |
| A payment of another amount | `MISMATCHED` (an error line for a person), and the order, which it does not pay, is cancelled |
| A payment that Razorpay refunded in full | `MISMATCHED` with `REFUNDED`, and the order is cancelled |
| Ten attempts, all dismissed | Ten questions to Razorpay, then the cancel |

## Questions on the ticket, and how they were settled

None of the five touches money, the law or the owner's accounts in a way that the decisions so far do not settle, so each took the recommended option ([decisions.md](../../platform/decisions.md), "Payments that run out (2026-12-24)").

1. **When is an unpaid order cancelled?** After its stock hold of 30 minutes, and never before: Razorpay's window closes at 25 minutes, so a payment that began in the window has 5 more minutes to reach the shop.
2. **How often does the job run?** Every minute.
3. **When Razorpay cannot be reached?** The order is left for the next run, with `payment_expiry_unchecked` for the alarm of #177. The owner is alerted when it lasts (#177 decides how long), not by an email of this job.
4. **Is the shopper emailed?** Only when they had started paying.
5. **Does a cancelled order stay in the shopper's history?** Yes, as "Cancelled", like any other order.

Settled while building it, also delegated:

6. **No listener of `ReservationExpired`.** #124 asked order to listen to it. The job does not need it: an order whose reservation the sweeper gave back is due already, and the job treats it as one without stock. Cancelling it releases nothing twice, and confirming it is refused by inventory, which keeps no released units.
7. **A payment that is not what was asked does not stop the cancel.** It does not pay the order (#139), a person sees it on the order's page in admin, and leaving the order waiting would leave it so for ever.
8. **The job waits while a payment of the right amount is authorized or still at work,** and never cancels then. #143 resolves payments that stay so.
9. **The payment status of a cancelled unpaid order is `FAILED`**, as `order-lifecycle.md` has it, so that its pages say "the payment did not go through" and not "not paid yet".
10. **The claim and the next check stand in a table of their own**, because `pk_app` may change nothing of an order but its status, and a lease must outlast a transaction.

## What later tickets must do

- **#143 (payments that hang):** an order whose attempt stays `AUTHORIZED`, or whose Razorpay payment stays created, waits, and the job asks about it every minute. Decide when such a payment counts as stuck, and mark the attempt so that `moneyOf` answers `NONE`.
- **#144 (late and double payments):** begin where `captured_payment_without_order` is logged.
  Two cases come from this job: a capture after the cancel (the order is `CANCELLED`, its payment `FAILED`, and its reservation released), and a capture of an order whose stock the sweeper gave back (the order still `PENDING_PAYMENT` with `AWAITING`, its check at `infinity`). After #144 has handled the second, give its check back a time, or cancel it.
- **#137 (a shopper cancels):** the same move from `PENDING_PAYMENT`, by the shopper; give the stock back as `order.release_expired_order` does, or widen that listener to every cancel.
- **#177 (alarms):** a heartbeat alarm for `payment_expiry`, and alarms on `payment_expiry_unchecked` and `captured_payment_without_order`.
- **#174 (the review before launch):** read the email's sentence about money that left the account.

## What is cut

- **Re-reserving stock for a late capture,** and refunds (#144, #145).
- **Resolving payments that stay authorized** (#143).
- **A sentence on the order's page about why it was cancelled:** the badge "Cancelled" and the payment's words say it.
- **An email for an order that the shopper never tried to pay.**
- **The time limits as settings:** they are constants, like the sweeper's, so that two copies of the program never disagree.

## Sources

- Razorpay, [Fetch payments for an order](https://razorpay.com/docs/api/orders/fetch-payments/): `GET /v1/orders/:id/payments` answers a collection of the order's payments.
- Razorpay, [Payment states](https://razorpay.com/docs/payments/payments/#payment-life-cycle): created, authorized, captured, refunded and failed; a failed payment can still be authorized late.
</content>
</invoke>
