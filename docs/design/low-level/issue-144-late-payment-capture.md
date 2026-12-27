# E13-07 Payments that come late, and payments that come twice

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/order/`, `api/notification/` and `web/`.**
Ticket: #144 (E13-07), part of epic #23.
Test plan: [../test/issue-144-late-payment-capture.md](../test/issue-144-late-payment-capture.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Attempt:** one try to pay one order online, a row of `payment.payments` (#138). It is **captured** when Razorpay took exactly the order's total for it (#139), and then payment publishes the event `PaymentCaptured` once.
- **Late payment:** an attempt that is captured when its order can no longer take it: the order was cancelled, or its stock went back on the shelf, or another attempt paid it already.
- **Reservation:** the units of stock that an order holds (#123). `ACTIVE` while the order waits for its payment, `COMMITTED` once it is confirmed, `RELEASED` when the units are back on the shelf. A released reservation never holds again; a new one is needed.
- **Sweeper:** inventory's job that gives back a reservation still active 15 minutes after its hold ended (#124).
- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of its history, its event and an audit entry.
- **Refund:** money that the shop sends back for a captured attempt, through Razorpay, at most once and never more than was taken (#145).
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it afterwards and is tried again until it succeeds (#68).
- **Idempotency key:** a name that a request carries, so that the same request made twice is done once.
- **Lease:** a short time in which one delivery of an event has the claim on a late payment, so that a second delivery at the same moment leaves it alone.

## What was already decided before this document

- **Only a capture of exactly the order's total confirms an order, and `PaidOrders.confirm` is the one way to confirm it; it keeps the stock first** (#139).
- **The shop's own cancel of an unpaid order happens only after asking Razorpay** (#142), so a late payment is one that Razorpay confirms after that question.
- **What follows a shopper's cancel acts on the shopper's cancel only** (#137, delegated). #137 left a payment taken after the shopper's cancel to this ticket.
- **A refund names one captured attempt, with a key of the caller's own, and the caller moves the order first and then asks with no transaction open** (#145). The reasons `PAID_LATE` and `PAID_TWICE` exist for this ticket.
- **An order's amounts and lines never change after it is placed, and its status changes only through `OrderStates.move`** (#133, #146).
- **No call to another service while a transaction is open, and payment never calls order** (`ServiceCallGuard`, Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).
- **Inventory lets an order hold stock again once its reservation is released** (#123: the index `stock_reservations_one_per_order` leaves released ones out, "so that an order whose payment came late can hold stock again").

## Why

Since #139 a payment that arrives too late is kept by the shop, and only the error line `captured_payment_without_order` tells a person.
The shopper then has paid and has no order, or has paid twice for one order.
That is money the shop must not keep, and nobody should have to notice it by hand.

So every late payment ends in exactly one of two ways, by itself and once:

- **kept:** the order is confirmed with it, holding real stock, or
- **given back:** a full refund of that attempt.

Never both, never neither, and never stock below zero, also when the same event comes ten times at once, when another shopper buys the last unit at the same moment, or when the server stops in the middle.

## Where a late payment comes from

Every capture publishes `PaymentCaptured` once (#139), whoever heard of it: the shopper's page, Razorpay's message (#140), the expiry job (#142) or the reconciliation (#143).
Its listener `order.confirm_paid_order` calls `PaidOrders.confirm`, which confirms an order that waits with its stock held.
When that answers no, the same listener now hands the payment to `LatePayments.settle`.
The shopper's request and the expiry job also call `PaidOrders.confirm`, but leave a "no" to the listener, which is tried again until it succeeds; so a late payment is settled exactly once, by one path.

| The order, when the payment comes | How it got there | What #144 does |
|---|---|---|
| `PENDING_PAYMENT`, its reservation released | Razorpay was away for more than 15 minutes, and the sweeper gave the stock back first (#142) | Holds the stock again and confirms the order, or, with no stock, cancels it and refunds |
| `CANCELLED` by the shop, payment `FAILED` | The time to pay ran out (#142) | Brings the order back with new stock, or refunds |
| `CANCELLED` by the shopper or an admin | They cancelled it (#137, later #153) | Refunds; never brings it back |
| `CANCELLED` by the shop after a refund of a late payment | A late payment found no stock (below) | Refunds |
| `CONFIRMED` or any later status | Another attempt paid it, such as in a second browser tab (#141) | Refunds this second payment; the order stays as it is |

## The decision

`LateRule.decide` (pure, with its own unit test) gives one of six decisions:

| Decision | When | Keeps or gives back | The order |
|---|---|---|---|
| `HELD_AGAIN` | The order waits for its payment, and new stock is held | Keeps | `PENDING_PAYMENT` to `CONFIRMED`, as for any payment |
| `CAME_BACK` | The shop cancelled it because the time to pay ran out, it took no coupon, and new stock is held | Keeps | `CANCELLED` to `CONFIRMED`, the new move |
| `OUT_OF_STOCK` | As one of the two above, and no stock could be held | Gives back, `PAID_LATE` | A waiting order is cancelled by the shop; a cancelled one stays so |
| `COUPON_GIVEN_BACK` | The shop cancelled it when its time ran out, and it took a coupon | Gives back, `PAID_LATE` | Stays cancelled |
| `CANCELLED_FIRST` | Any other cancelled order: by its shopper, an admin, or by the shop for want of stock | Gives back, `PAID_LATE` | Stays cancelled |
| `PAID_ALREADY` | Confirmed or later: another attempt paid it | Gives back, `PAID_TWICE` | Stays as it is |

Since #167 there is a seventh, `ACCOUNT_DELETED`: the order would come back, but its shopper deleted the account.
The payment goes back with `PAID_LATE`, the order stays cancelled, and nobody gets an email ([issue-167-account-deletion.md](issue-167-account-deletion.md)).

Three rules sit around the table:

- **An order with a coupon is never brought back from a cancel.** The cancel gave the coupon's use back (#162), and it may be used up since, so a revived order could take one discount twice. A waiting order whose stock went back kept its coupon's use, so it may be held again.
- **The attempt that confirmed the order is never refunded here.** Under the lock, a move of the order made with this attempt's id as its key means that this payment is the one that paid it: nothing is decided.
- **Another amount than the order's total is never kept.** `PaidOrders.confirm` stops it, and payment never captures one (#139); should it come, `late_payment_does_not_fit` at `ERROR` names it for a person, and nothing else happens.

**Why the amount that was paid.**
The order is kept exactly as it was placed: its lines, prices, discount and total never change (#133).
The shopper paid that total, so the price stands, also when the product's price has changed since.

## Step by step

`LatePayments.settle(PaymentCaptured)` in `order.internal`, with no transaction open, because it calls inventory, payment, identity and notification.
Each step can be repeated, and a repeat changes nothing that was done.

### 1. The claim

The table `orders.late_payments` has one row for each late payment, by the attempt's id.

- The row is written once (`ON CONFLICT DO NOTHING`), then claimed for 5 minutes: `UPDATE ... SET leased_until = now + 5 minutes WHERE payment_id = ? AND decision IS NULL AND leased_until <= now`.
- **A row that is decided already** is followed: go to step 5. That is how a repeat of the event ends up where the first one did.
- **A row that another delivery holds now** ends this one with an exception: its event is tried again by `EventRetry` a minute later, when the first has decided.
- So only one delivery at a time holds stock for one payment. The lease outlasts the longest settle, and ends by itself when a server stops in the middle.
- **A delivery that fails before the decision gives its claim back** (`leased_until` set to the distant past again, only while it is still its own claim and undecided), so that `EventRetry` a minute later finds the row free, and does not wait out the 5 minutes.

### 2. Stock, only for an order that may be kept

The order is read once without a lock (`OrderBook.lateOrderOf`).
Only an order that waits for its payment, or one that the shop cancelled when its time ran out and that took no coupon, tries for stock:

1. For the cancelled one, its old reservation is released first (`InventoryApi.release`), as the expiry's own listener does (#142).
   Otherwise the old reservation, still active for a moment after the cancel, would keep the new one out.
2. `InventoryApi.reserve` holds every line of the order, all or none, with a key made from the attempt (a name-based UUID of `order.late_payment.stock/<attempt id>`), and a hold of 60 minutes.
   The same key always gets the same reservation, so a repeat holds nothing twice.
3. A reservation that was made is written into the row at once, before anything else (`reservation_id`, once).
   So whatever happens next, the shop knows which units this payment holds, and step 5 gives them back if the payment is not kept.
4. `InventoryApi.commit` keeps them past the hold.
   A reservation that the sweeper gave back meanwhile, after a stop of more than 75 minutes, counts as no stock.

Inventory decides who gets the last unit, with its own lock (#123): a late payment and another shopper's order at the same moment never both get it, and the stock never goes below zero.
When another attempt of the same order holds stock at this moment (inventory answers `order_holds_stock`), this delivery ends with an exception and is tried again: by then the other attempt has decided, and this one is a second payment.

### 3. The decision, in one transaction

1. The order's row is held (`SELECT ... FOR UPDATE`), and read again: its status, its payment status, whether it took a coupon, and who made the move that cancelled it.
   Every other move of the order waits for this lock, and so does every other late payment of it.
2. A move of the order with this attempt's id as its key means that this payment confirmed it: nothing more.
3. `LateRule.decide` gives the decision, from the order as it is now and whether step 2 holds stock.
   An order that tries for stock now, while step 2 did not try, ends the delivery with an exception, to be tried again, so that `OUT_OF_STOCK` is said only after a real try.
4. The decision is written into the row, once (`decision IS NULL` in the statement, and a trigger refuses any change of it after).
5. For a decision that keeps the payment: `OrderBook.revive` writes the new reservation into the order and its payment status `CAPTURED`, then `OrderStates.move` confirms it, from `PENDING_PAYMENT` or from `CANCELLED`, by the shop.
6. For `OUT_OF_STOCK` of a waiting order: `OrderBook.markCaptured` (the money is taken), then `OrderStates.move` cancels it, by the shop, with the note "The payment came after the order's stock went back, and none was left."

The key of either move is a name-based UUID of `order.late_payment/<attempt id>`, never the attempt's own id, which `PaidOrders.confirm` uses for its move from `PENDING_PAYMENT`.
A refusal of the move rolls the whole transaction back, the decision too.

### 4. Why the stock comes first and the decision after

The shop never says "confirmed" for units that are not held: the stock is committed before the order moves, as in #139.
And the decision is made under the order's lock, so it sees what every other move did.
If the order moved meanwhile, such as a shopper who cancelled at the same moment, the decision says so, and step 5 gives the held units back.

### 5. What follows the decision

With no transaction open:

| Decision | Then |
|---|---|
| `HELD_AGAIN`, `CAME_BACK` | Nothing more. The move publishes `OrderConfirmed`, and its listener writes the one email "We have your payment" (#135) |
| Any other | Releases the reservation of the row, if it has one. Then asks `PaymentApi.refund` for the whole amount of this attempt, with the reason above and a key made from the attempt (a name-based UUID of `order.late_payment.refund/<attempt id>`). Then writes one email with the key `order.late_payment/<attempt id>` |

The refund's answer:

| Answer | Means | Line |
|---|---|---|
| `ASKED` | The refund stands; payment finishes it by itself (#145) | `late_payment_refunded` at `INFO` |
| `TOO_MUCH` | The money of this attempt goes back already: a shopper's cancel refunded it after the capture (#137) | `late_payment_refunded_already` at `INFO`; no email of this ticket, the cancel's email told it |
| `NOT_CAPTURED`, `KEY_USED` | A mistake: the money stays | `late_payment_not_refunded` at `ERROR`, for a person |

The order then follows the refund as #145 built: a cancelled order becomes `REFUND_PENDING` and then `REFUNDED`; a confirmed order stays `CAPTURED`, because it is still paid.

## The new move: `CANCELLED` to `CONFIRMED`

By the shop only, without a note required, announcing `OrderConfirmed`.
It is in `Transitions.TABLE`, in `orders.status_moves` and in [order-lifecycle.md](../high-level/order-lifecycle.md), and the test that keeps the three the same knows it.
`LatePayments` is its only caller: it makes the move only after a decision `CAME_BACK`, which needs the shop's own cancel when the time ran out, a payment status `FAILED`, no coupon, and new stock committed.
The database adds a second door: the order's reservation may change only to the reservation of a decision that keeps the payment (the trigger `orders_reservation_follows_a_late_payment`).

## The tables

### `orders.late_payments`

| Column | What it holds |
|---|---|
| `payment_id` | The attempt, as `PaymentCaptured` names it. The key of the row |
| `order_id` | Its order |
| `leased_until` | Until when one delivery has the claim |
| `reservation_id` | The units that step 2 held for this payment, if any, once. Unique |
| `decision` | One of the six, once. Empty while it is being settled |
| `decided_at` | When it was decided |

- A decision that keeps the payment has a reservation, and an order has at most one such decision (a unique index on the order for `HELD_AGAIN` and `CAME_BACK`).
- The trigger `late_payments_decide_once` allows only these changes: the lease while undecided, the reservation once, and the decision with its moment once.
- `pk_app` may not delete a row.

### `orders.orders`

`pk_app` may now change `reservation_id` too, and only through the trigger above.
`OrderBook.revive` is the fifth statement that changes an order, and `OneWayToMoveAnOrderTest` names it.

## The emails

**A payment that is kept** gets the email of every confirmed order, "We have your payment" (#135), once for the order.
For an order that came back from a cancel, it says one more sentence: "It reached us after the time to pay ran out, so we had cancelled the order; it is confirmed again now."
The shopper can cancel it on its page until it is packed, as the email says of every order, and gets the money back in full then (#137).

**A payment that goes back** gets one email, `late-payment`, with the order's number, its page and the amount:

> Subject: Your payment for order PK2612-00042 goes back to you
>
> (one of the four sentences below)
>
> We have started the refund of ₹29,999 back to the account or card that you paid with. We email you again when it is on its way, and your bank shows it within 7 working days after that.
>
> See your order: https://polluxkart.com/account/orders/PK2612-00042

| Decision | The sentence |
|---|---|
| `OUT_OF_STOCK` | Your payment for order PK2612-00042 reached us after its time to pay ran out, and by then its items were no longer in stock, so the order is cancelled. |
| `COUPON_GIVEN_BACK` | Your payment for order PK2612-00042 reached us after its time to pay ran out, and we had cancelled the order, which also gave its coupon back. |
| `CANCELLED_FIRST` | Your payment for order PK2612-00042 reached us after the order was cancelled. |
| `PAID_ALREADY` | We received two payments for order PK2612-00042. The order is paid, and the second payment goes back to you. |

**The email of a cancel when the time ran out (#142)** said "If money left your account for this order, it goes back to you".
That is no longer always so, so it now says: "If money left your account for this order, you need to do nothing: we email you again, either to confirm the order, if its items are still in stock, or to say that all of the money goes back to you."

## What the shopper and the admin see

- **The order's page** shows a revived order as confirmed and paid; its history has the step "Cancelled", then "Paid late, confirmed again".
- **A refunded order** shows "Paid online. The refund has started." and then "Paid online, and refunded." (#145); a second payment's refund leaves the order "Paid online.", and the refund's own email follows (#145).
- **The page that pays** answers `payment_being_checked` while the late payment is settled (#139), and the order's page shows the outcome a moment later.
- **Admins** see each refund with its reason, "the payment came too late" or "the order was paid twice", in the section "Refunds" of the order (#145), and the move in its history, by the shop, with its note.

The owner gets no email for a late payment: the order's history and its page in admin show it, as for a cancel (#137).

## Logs

| Event | Level | When |
|---|---|---|
| `captured_payment_without_order` | INFO | `PaidOrders.confirm` could not confirm the order; was `ERROR` until now, because nobody acted on it |
| `late_payment_kept` | INFO | A decision `HELD_AGAIN` or `CAME_BACK`, with the order and the attempt |
| `late_payment_refunded` | INFO | A refund of a late payment was asked, with its decision |
| `late_payment_refunded_already` | INFO | Its money goes back already, by a cancel's refund |
| `late_payment_not_refunded` | ERROR | Payment answered `NOT_CAPTURED` or `KEY_USED`: the money stays, for a person |
| `late_payment_busy` | WARN | Another delivery holds the claim, or another attempt holds stock for the order: tried again in a minute |
| `late_payment_stock_kept` | ERROR | Inventory refused to give back units held for a payment that went back |
| `late_payment_does_not_fit` | ERROR | A capture of another amount than the order's total |

## Edge cases

| Situation | What happens |
|---|---|
| The time ran out, the payment came a minute later, stock is there | New stock held and committed, the order `CONFIRMED` again with its payment `CAPTURED`, one email "We have your payment" with the sentence of a late payment |
| The same, and the last unit was sold meanwhile | A full refund with `PAID_LATE`, the order stays `CANCELLED`, then `REFUND_PENDING` and `REFUNDED`; one email |
| The same, the order took a coupon | A full refund; never brought back |
| The sweeper gave the stock back, the order still waits, stock is there | Stock held again, the order `CONFIRMED` |
| The same, no stock | The order `CANCELLED` by the shop with its payment `CAPTURED`, a full refund, one email |
| The shopper cancelled, then the payment came | A full refund with `PAID_LATE` and its own key |
| The payment came, then the shopper's cancel went through before the order heard of it | Two refunds are asked, the cancel's and this one; #145's limit makes the second `TOO_MUCH`, so the money goes back once, in either order |
| Two tabs paid two attempts | The first confirms the order; the second is refunded with `PAID_TWICE`, and the order stays `CONFIRMED` and `CAPTURED` |
| Two late payments of one cancelled order at once | One holds stock and brings the order back; the other waits for its retry, and is then a second payment, refunded with `PAID_TWICE` |
| A late payment and another shopper's order for the last unit at once | Exactly one gets it: the order comes back, or the money goes back; never both, never below zero |
| The same event twice, or ten times at once | One decision, one move or one refund, one email; the deliveries that found the claim taken are tried again and follow it |
| The server stops after the stock is held, before the decision | The row knows the reservation; the next delivery gets the same one by its key, and decides |
| Inventory or the database fails after the stock is held, before the decision | The delivery gives its claim back and fails; its retry holds no more units, gets the same reservation by its key, and decides |
| The order moves between the stock and the decision | The decision is taken on the order as it stands then, under its lock; when that gives the money back, the units held for it go back too |
| The server stops after the decision, before the refund or the release | The next delivery follows the decision: the same refund by its key, the same release |
| Razorpay does not answer the refund | It stays `REQUESTED`, and payment's job finishes it (#145) |
| The revived order is cancelled by its shopper later | As any confirmed order (#137): its new reservation goes back, and its payment is refunded |
| An order paid twice is cancelled by its shopper later | The second payment went back by itself when it came. The cancel leaves out each payment decided `PAID_ALREADY`: it asks no refund of it, and its email counts only the first, so the shopper is never told of the same money twice as two sums |
| A revived order's listener of #142 runs late | It releases the old reservation, which is released already; the new one is not touched |
| A second Razorpay payment of the same attempt (`payment_captured_twice`) | Not this ticket: the shop has no attempt for it, so nothing can name it for a refund. It stays an error line for a person, and Razorpay's own setting refunds payments of an order that is paid already |

## Questions on the ticket, and how they were settled

The ticket asked six questions.
Four touch money, and were asked on #144 on 2026-12-25 with the recommended options, which are built; nobody waits for the answers.
The other two are delegated choices ([decisions.md](../../platform/decisions.md), "Payments that come late (2026-12-25)").

1. **A payment after the shop's own cancel, with stock: bring the order back, or refund?** Asked. Built: brought back, at the amount that was paid. Never for an order that its shopper or an admin cancelled, nor for one that took a coupon: those are refunded.
2. **No stock: refund at once, or contact the shopper first?** Asked. Built: a full refund at once, and an email that says why.
3. **A second payment of one order: refund it?** Asked. Built: at once, in full, by itself; the order stays as it is.
4. **Which price stands?** Asked. Built: the amount that was paid, the order exactly as placed.
5. **The emails' words?** Delegated: as above. The review of #174 reads them before launch.
6. **Is the owner told each time?** Delegated: no email; the order's history and its page in admin show it.

Settled while building it, also delegated:

7. **One listener settles a late payment, the one of `PaymentCaptured`,** and the shopper's request and the expiry job leave it to it, so each payment is settled once.
8. **A decision is written once, under the order's lock, before anything follows it,** and each delivery holds a claim of 5 minutes, so that two deliveries at once never hold stock twice.
9. **A waiting order whose stock went back and finds none is cancelled by the shop** with its payment `CAPTURED`, so that it never waits for ever.
10. **The emails of #142 and of a confirmed payment say what a late payment brings.**

## What later tickets must do

- **#153 (an admin cancels):** nothing; a late payment of an order that an admin cancelled is `CANCELLED_FIRST` already, because only the shop's cancel when the time ran out may bring an order back.
- **#149 (packing and shipping):** read the order's reservation from the order, never from an old event, because a revived order holds a new one.
- **#177 (alarms):** `late_payment_not_refunded`, `late_payment_stock_kept` and `late_payment_does_not_fit` at once, and `late_payment_busy` when it lasts. `captured_payment_without_order` is no alarm any more.
- **#174 (the review before launch):** read the email `late-payment`, the new sentence of "We have your payment", and the new sentence of the email of #142.
- **E18-08 (staging):** pay once after the time ran out in Razorpay's test mode, and look at the refund.

## What is cut

- **A second Razorpay payment of one attempt** (`payment_captured_twice`): the shop has no attempt for it.
- **Holding stock for part of an order,** or offering another product.
- **A time limit for bringing an order back:** a payment that Razorpay captures days later brings the order back too, if the stock is there, and the shopper may cancel it on its page.
- **A button for admins** to keep or refund by hand.

## See also (do not follow recursively)

- [issue-139-verify-payment.md](issue-139-verify-payment.md) - `PaidOrders.confirm`
- [issue-142-payment-expiry-job.md](issue-142-payment-expiry-job.md) - the shop's own cancel when the time ran out
- [issue-145-refunds.md](issue-145-refunds.md) - refunds, and what a caller does
- [issue-137-shopper-cancels-before-packing.md](issue-137-shopper-cancels-before-packing.md) - a shopper's cancel
- [../high-level/order-lifecycle.md](../high-level/order-lifecycle.md) - the moves of an order
