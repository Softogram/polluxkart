# E13-04 Trying again to pay an order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-24), in `api/payment/`, `api/order/` and `web/src/components/orders/PayNow.tsx`.**
Ticket: #141 (E13-04), part of epic #23.
Test plan: [../test/issue-141-retry-payment.md](../test/issue-141-retry-payment.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Razorpay's window:** the payment form that Razorpay's script opens over the shop's page `/orders/<number>/pay` (#138).
- **Attempt:** one try to take the money of one order: a row of `payment.payments`, with at most one Razorpay order (#138).
  An order has at most 10.
- **Razorpay order:** Razorpay's record of an amount to be paid, which the shop's server creates for an attempt. An unpaid one costs nothing.
- **Idempotency key:** a random id that the page sends in the header `Idempotency-Key`, so that the same request sent twice does it once.
- **Stock hold:** the 30 minutes for which an order paid online holds its units (#133).
- **Time to pay:** the 25 minutes after placing in which Razorpay's window may be open, 5 minutes before the stock hold ends (#138).
- **Being checked:** an attempt of the order is `AUTHORIZED`, `CAPTURED` or `MISMATCHED`, so money of the shopper is with Razorpay, or was, and the shop is finding out what became of it (#139).

## What was already decided before this document

- **An attempt starts at `POST /api/v1/orders/{number}/payments` with a new `Idempotency-Key`,** for exactly the order's stored total, and the same key again answers with the same attempt (#138).
- **Each visit of the pay page sends one key**, and so starts one attempt; closing the window and pressing "Pay" again on the same page opens it for the same attempt (#138, delegated choice 7).
- **At most 10 attempts for one order**, numbered 1 to 10 in the order they began (#138, delegated choice 6).
- **No payment starts with less than 2 minutes of the time to pay left,** and none while an attempt is being checked (#138, #139).
- **The stock hold is fixed when the order is placed** (#133), and the pay page and its refusals are #138's and #139's.
- **A shopper sees only their own orders, and "not yours" answers exactly like "does not exist"** (#135).

## Why

A payment can fail, or the shopper closes Razorpay's window before paying.
Since #138 the shopper can go back to the pay page and start the next attempt, but nothing in the shop leads there.
The order's own page `/account/orders/<number>`, where "See your order" on the pay page leads, says "Online, not paid yet." and offers nothing to pay with.
So this ticket puts "Pay now" on the order's pages, only while the shop would start a payment, and says plainly why not when it would not.

## The change

### One try is one visit of the pay page

"Pay now" is a link to `payPageOf(number)`, the pay page of #138.
The pay page sends one new key for each visit, so each "Pay now" starts the order's next attempt, with a Razorpay order of its own.
The earlier attempts stay exactly as they were: their rows change only by their own Razorpay order, and an attempt is never reused for another try.

Within one visit, closing the window and pressing "Pay ₹29,999" opens it again for the same attempt, as #138 built it.
That attempt's Razorpay order is still open and payable, and a new one would only spend one of the 10 attempts.

### The order's answer says whether it can be paid now

`GET /api/v1/orders/{number}` gets two fields, for the pay page, the confirmation page and the order's page:

```json
{ "payNow": "YES", "payBefore": "2026-12-24T10:40:00Z" }
```

- `payBefore` is when the time to pay ends: 25 minutes after `placedAt`, the same moment that `POST .../payments` answers.
  It is there only while the order waits for an online payment (`PENDING_PAYMENT`, `ONLINE`, `AWAITING`), and null otherwise.
- `payNow` says whether "Pay now" would start a payment, and if not, why:

| `payNow` | When | What the order's pages say |
|---|---|---|
| `NOT_WAITING` | The order does not wait for an online payment: cash, confirmed, cancelled, or paid and about to move | Nothing more than today |
| `BEING_CHECKED` | An attempt of the order is being checked | "We have a payment for this order and are checking it. Please do not pay again." |
| `TOO_LATE` | Less than 2 minutes of the time to pay are left | "The time to pay for this order is over. Unless a payment reached us in time, we cancel the order, and nothing is charged." |
| `ATTEMPTS_USED_UP` | The order has 10 attempts | "This order was tried too often to be paid again. Unless a payment reached us in time, we cancel the order when its time to pay is over." |
| `YES` | Otherwise | "Your order waits for its payment until 10:40 am." and the button "Pay now" |

The rules are checked in the order of the table.
`BEING_CHECKED` comes before `TOO_LATE`, because a shopper who paid in the last minutes should read that the payment is being checked, not that the time is over.

### One rule for the answer and for starting

`OrderPayments` in `order.internal` decides both:

1. **The order waits for an online payment,** or `NOT_WAITING`, and payment is asked nothing.
2. **payment is asked,** with `PaymentApi.nextAttempt(order)`, which reads the order's attempts and answers `CAN_START`, `ATTEMPTS_USED_UP` or `BEING_CHECKED`. `BEING_CHECKED` is the answer then.
3. **The time to pay has at least 2 minutes left,** or `TOO_LATE`.
4. **Fewer than 10 attempts,** or `ATTEMPTS_USED_UP`; otherwise `YES`.

`POST .../payments` keeps its own order of #138 (the time before payment), so a refusal that order can make alone asks payment nothing.
`Payments.claim` in payment, which starts an attempt under the hold of the order's row, takes its answer from the same rule as `nextAttempt`, `NextAttempt.of(made, attempts)`.
So the page never offers "Pay now" for an order that the endpoint would refuse at that moment, apart from the time that passes in between.

`nextAttempt` asks Razorpay nothing and writes nothing.
It is one query in the schema `payment`, asked only for an order that waits for an online payment, which an order does for at most 30 minutes.
The order's read opens no transaction, so the call to payment is allowed there (`ServiceCallGuard`).

### "Pay now" on the order's pages

`PayNow` in `web/src/components/orders/PayNow.tsx` shows the sentence and the button of the table above, from `payNow` and `payBefore` alone.
It works out nothing: the time is `readableUntil(payBefore)` of `web/src/lib/payments.ts`, the same words as the pay page, in India's time.

- **On the order's page** `/account/orders/<number>`, in the part "Order PK2612-00042", below the sentence about the payment, so that what the order costs, how it is paid and how to pay it stand together.
  "Buy again" stays below that part.
- **On the confirmation page** `/orders/<number>/confirmation`, below "When your payment is through, we send you an email."
  Since #138 the checkout leads an online order to the pay page, so the confirmation page waits for a payment only when somebody opens it from the history or by its address.

"Pay now" is a link that looks like a button, so it works without JavaScript and opens the pay page anew, which loads Razorpay's script.
The list of orders keeps only its badge "Waiting for payment", and leads to the order's page.

### The pay page

Nothing of #138 and #139 changes there.
Its refusals already read: `order_not_awaiting_payment`, `payment_too_late`, `payment_attempts_used_up` with "This order cannot be paid here" and "See your order", and `payment_being_checked` with "We are checking your payment".
A shopper who opens "Pay now" from a page that was shown a while ago, when the time has run out meanwhile, reads one of those.

### Refusals of `POST .../payments`, as they stand

| Status and code | When |
|---|---|
| 404 `order_not_found` | No order has this number, or it is another shopper's |
| 409 `order_not_awaiting_payment` | The order is not `PENDING_PAYMENT` with `AWAITING` |
| 409 `payment_too_late` | Less than 2 minutes are left before `payBefore` |
| 409 `payment_being_checked` | An attempt is being checked |
| 409 `payment_attempts_used_up` | The order has 10 attempts |
| 409 `payment_being_created` | The same key is still at work |
| 503 `payment_unavailable` | Razorpay did not create its order; the attempt is closed, and a new key starts the next |

None of the 409 answers writes an attempt or asks Razorpay.

## Edge cases

- **Two tabs, each with "Pay now":** two visits, two keys, two attempts with their own numbers and Razorpay orders; ten at once take the numbers 1 to 10.
  Either can be paid. The first capture confirms the order; a capture of the other is a second payment of a confirmed order (#144).
- **A capture of attempt 1 after attempt 2 confirmed the order,** such as a window left open in another tab: attempt 1 becomes `CAPTURED`, `PaidOrders.confirm` finds that the order does not wait, nothing of the order changes, and the error line `captured_payment_without_order` names it for #144.
  The order is confirmed once, with one email.
- **A double press of "Pay now":** a link leads to one page; a pay page sent twice by a double press sends one key each, and the endpoint gives each key one attempt.
- **A repeat of one key, also ten at once:** one attempt (#138).
- **The shopper goes back to an order's page that the browser kept:** it may still show "Pay now"; the pay page then gives the refusal of that moment.
- **Attempt 10 is open in another tab:** the order's page says that it was tried too often, while that window can still be paid; a capture there confirms the order as any other.
- **Razorpay could not create an attempt's order:** that attempt is `NOT_CREATED`, the next "Pay now" or the pay page's "Try again" starts the next one, and the order's page says `YES` while attempts and time are left.
- **Trying again does not lengthen the stock hold or the time to pay:** both are counted from the moment the order was placed.

## Questions on the ticket, and how they were settled

None touches money, the law or the owner's accounts, so each took the recommended option ([decisions.md](../../platform/decisions.md), "Trying again to pay (2026-12-24)").

1. **How often may a shopper try again?** As often as the 10 attempts of #138 allow, while the time to pay lasts.
2. **Does trying again lengthen the stock hold?** No. The hold of #133 is fixed when the order is placed, and so is the time to pay.
3. **Where does "Pay now" appear?** On the order's page and on the confirmation page, shown only when the API says `YES`. Not in an email.
4. **A reminder email for an unpaid order?** Not at launch. An email about an unpaid order 10 minutes later would come while the hold still lasts, and urge the shopper; #174 reviews such nudges before launch.
5. **What does the page say when the time is over?** That the time to pay is over, and that unless a payment reached us in time, we cancel the order and nothing is charged (`TOO_LATE` above).

Settled while building it, also delegated:

6. **Reopening a closed window keeps the attempt** within one visit of the pay page, as #138 built it, and only a new visit starts a new attempt.
7. **The order's page asks payment whether a payment is being checked,** so that a shopper whose payment is with Razorpay reads "Please do not pay again" there, and not "Pay now".

## What later tickets must do

- **#142 (payments that run out):** cancels an order that waits past its stock hold after asking payment, which also tells `nextAttempt` apart from the question it needs: whether money was taken. A cancelled order's page says `NOT_WAITING`, and the badge "Cancelled".
- **#143 (payments that hang):** an `AUTHORIZED` attempt that nobody settles keeps the order's page at `BEING_CHECKED` until #143 asks Razorpay about it.
- **#144 (late and double payments):** begins where `captured_payment_without_order` is logged for the second capture of two tries.
- **#137 (a shopper cancels):** its button joins the order's page; an order that waits for its payment may be cancelled there too, which ends its "Pay now".

## What is cut

- **A reminder email** about an unpaid order, until the owner asks for one.
- **"Pay now" in the list of orders** and in emails: the order's page is one press away.
- **A new attempt for each opening of the window** on the pay page: see choice 6.
- **A longer hold for a shopper who tries again:** see choice 2.
- **Cancelling an order whose time is over** (#142), and **refunding a second capture** (#144).
