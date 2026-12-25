# Test plan: E13-07 Payments that come late, and payments that come twice

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2026-12-25).**
Ticket: #144 (E13-07).
Design: [../low-level/issue-144-late-payment-capture.md](../low-level/issue-144-late-payment-capture.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Stand-in:** the fake Razorpay of #78. In the API's tests it sends no message by itself; a test pays, settles a payment late, and asks the shop to check it, as each case needs.
- **Late payment:** a payment that Razorpay captures when its order can no longer take it, as the design says.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every order here holds real stock and is paid at the stand-in.
An order is cancelled when its time ran out by the real expiry job with a moved clock (`Expiring`), by its shopper through the real request (`Cancelling`), or by an admin through `OrderStates.move`.
A payment comes late as in real life: the shopper's attempt at the stand-in is paid after the cancel, and the shop hears it through the page's report or Razorpay's message.
The listeners run after each change is saved, so every check waits for them first.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `LateRuleTest` and `TransitionsTest` in `api/order/src/test/java/com/polluxkart/order/internal/` | `./mvnw -B verify` in `api/` |
| Integration | `LatePaymentsTest`, `LatePaymentRacesTest` and `LatePaymentFailuresTest` in `api/app/src/test/java/com/polluxkart/order/internal/`, with the helper `Late` there; `LatePaymentTablesTest` in its `persistence/` | the same |
| Tests that change with it | `PaymentCheckTest` (V12, V13, V14), `PaymentRetryTest` (T4), `PaymentExpiryTest` (S2, S3, S4, E2), `PaymentReconciliationTest` (G5), `ShopperCancelRacesTest` (R4), `ShopperCancelsTest` (C15), `PayNowTest` (V6), `OneWayToMoveAnOrderTest` (A2), `OrderMovesTest`, `OrderMoveRulesTest` | the same |
| Emails | `EmailTemplatesTest` in `api/notification/` | the same |
| Website | `web/src/lib/orders.test.ts` | `pnpm test` in `web/` |

## The rule (`LateRuleTest`, unit)

| Id | Case | Expected |
|---|---|---|
| U1 | An order that waits for its payment, with stock held and without | `HELD_AGAIN`; `OUT_OF_STOCK` |
| U2 | Cancelled by the shop, payment `FAILED`, no coupon, with stock held and without | `CAME_BACK`; `OUT_OF_STOCK` |
| U3 | The same with a coupon | `COUPON_GIVEN_BACK`, whether stock was held or not |
| U4 | Cancelled by the shopper, by an admin, and by the shop with its payment `CAPTURED`, `REFUND_PENDING` or `REFUNDED` | `CANCELLED_FIRST`, with stock held or not |
| U5 | Every status after `CONFIRMED`, `CONFIRMED` too | `PAID_ALREADY` |
| U6 | An order that tries for stock, when nobody tried | Refused: an exception, so that `OUT_OF_STOCK` is never said without a try |
| U7 | Which orders try for stock | Exactly those of U1 and U2, never one with a coupon or of U4 and U5 |
| U8 | What each decision keeps and refunds | `HELD_AGAIN` and `CAME_BACK` keep; the others refund, `PAID_ALREADY` with `PAID_TWICE` and the rest with `PAID_LATE` |
| U9 | The keys of one attempt: the stock, the move, the refund | Each the same for the same attempt, each different from the others and from another attempt's, and none the attempt's own id |
| U10 | The new row of the table (`TransitionsTest`) | `CANCELLED` to `CONFIRMED` by the shop only, no note needed, announcing `OrderConfirmed`; the shopper and an admin refused |

## A payment that is kept (`LatePaymentsTest`)

| Id | Case | Expected |
|---|---|---|
| K1 | The time ran out and the shop cancelled the order; then the shopper's payment is captured, with stock left | `CONFIRMED` and `CAPTURED`; history "PENDING_PAYMENT CANCELLED SYSTEM" then "CANCELLED CONFIRMED SYSTEM"; a new reservation `COMMITTED`, the old one `RELEASED`, and the version's held units one more than before the capture; one email "We have your payment" with the sentence of a late payment; no refund; one row `CAME_BACK` |
| K2 | The sweeper gave the stock back while the order waited; then the payment is captured, with stock left | `CONFIRMED` and `CAPTURED`; one move "PENDING_PAYMENT CONFIRMED SYSTEM"; a new reservation `COMMITTED`; one email "We have your payment", without the sentence; no refund; one row `HELD_AGAIN`; the expiry job leaves the order alone afterwards |
| K3 | K1, heard by Razorpay's message instead of the page | The same end |
| K4 | K1, then the shopper cancels the revived order on its page | `CANCELLED`; the new reservation `RELEASED`; one refund `CANCELLED` of the whole amount; the order `REFUNDED` once processed |
| K5 | K1 with an order of two lines | Both lines held again in one reservation |

## A payment that goes back (`LatePaymentsTest`)

| Id | Case | Expected |
|---|---|---|
| B1 | The shop cancelled the order when its time ran out, and nothing is left in stock when the payment is captured | Stays `CANCELLED`; one refund of the whole amount with `PAID_LATE`, asked of the stand-in once; `REFUND_PENDING`, then `REFUNDED` once processed; one email `late-payment` saying out of stock; no held units left; one row `OUT_OF_STOCK`, without a reservation |
| B2 | The sweeper gave the stock back, the order waits, and nothing is left | `CANCELLED` by the shop with its note, its payment `CAPTURED`, then `REFUND_PENDING` and `REFUNDED`; one refund `PAID_LATE`; one email saying out of stock; the "payment ran out" email not sent |
| B3 | The shop cancelled an order with a coupon when its time ran out, stock left | Stays `CANCELLED`; one refund `PAID_LATE`; the email about the coupon; no reservation made |
| B4 | The shopper cancelled the waiting order on its page, then the payment is captured | Stays `CANCELLED`; one refund `PAID_LATE` with its own key, not the cancel's; the email "after the order was cancelled"; no reservation made |
| B5 | An admin cancelled it | As B4 |
| B6 | A capture of another amount than the order's total, handed to `LatePayments` as payment never would | Nothing changes, no refund, `late_payment_does_not_fit` |
| B7 | The capture of the attempt that confirmed the order, handed to `LatePayments` again | Nothing changes, no row, no refund |

## A payment that comes twice (`LatePaymentsTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | Two tabs, two attempts, both paid (also V12 of `PaymentCheckTest`, T4 of `PaymentRetryTest`) | The first confirms the order; the second gets one refund of the whole amount with `PAID_TWICE`; the order stays `CONFIRMED` and `CAPTURED`, also after the refund is processed; one email "We received two payments"; one email of the refund (#145) |
| T2 | The order was packed before the second payment | The same; the order stays `PACKED` |
| T3 | An order brought back by one late payment (K1), and a second late payment of another attempt | The second is refunded with `PAID_TWICE`; the order stays as K1 left it |
| T4 | C15 of `ShopperCancelsTest`: the order paid twice is cancelled by its shopper | Two refunds in all, each payment once: the second `PAID_TWICE` from before the cancel, the first `CANCELLED`; the cancel's email counts ₹29,999, never ₹59,998 |

## A shopper's cancel and a payment at once (`LatePaymentRacesTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | The capture is written, the cancel's refund listener runs first, then the late payment | One refund at the stand-in, the cancel's; the late payment's answer `TOO_MUCH` with `late_payment_refunded_already`, and no email of this ticket |
| S2 | The same, the late payment first, the cancel's refund listener after | One refund at the stand-in, the late payment's `PAID_LATE`; the cancel's answer `TOO_MUCH` |
| S3 | R4 of `ShopperCancelRacesTest`: ten rounds of a cancel and the page's report at once | Exactly one move; a cancelled order ends with exactly one refund of the whole amount and its stock released; a confirmed one with none and its stock committed |

## Many at once (`LatePaymentRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | The same capture delivered twice, one after the other, for K1 and for B1 | One decision, one move or one refund, one email; the second changes nothing |
| R2 | The same capture delivered ten times at once, for K1 and for B1 | One decision; the deliveries that found the claim taken end with `late_payment_busy`; one more delivery afterwards, as the retry, changes nothing; one move or one refund, one email, the held units right |
| R3 | A late payment and another shopper's order for the last unit at the same moment, ten rounds | Each round: either the order comes back and the other shopper is refused, or the other shopper gets the unit and the money goes back; never both, never neither; the stock never below zero, and held units equal to the confirmed orders |
| R4 | Two late payments of one cancelled order at once | One `CAME_BACK`, the other `PAID_ALREADY` after its retry; one reservation committed; one refund |

## When something stops in the middle (`LatePaymentFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | The stock is held and written into the row, and the delivery stops before the decision | The next delivery after the lease gets the same reservation by its key and decides; one reservation, no units held twice |
| F2 | The decision is written, and the delivery stops before the refund | The next delivery follows the decision: the same refund by its key, one email |
| F3 | The decision gives back a payment while its row holds units (the shopper cancelled between the stock and the decision) | The units are released, and the refund asked |
| F4 | The move fails after the decision is written | Nothing of the decision stays: the transaction is rolled back, and the next delivery decides anew |
| F5 | Inventory is away during the stock step | The delivery fails and is tried again; nothing is decided meanwhile |
| F6 | Another attempt of the order holds stock at this moment (`order_holds_stock`) | `late_payment_busy`; nothing is decided; tried again |
| F7 | A delivery finds the claim of another, which then stops | After the lease, the next delivery takes it |

## The tables (`LatePaymentTablesTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | A second row of one payment | Refused |
| D2 | A decision changed once written, a reservation changed once written, a lease changed once decided | Each refused |
| D3 | A keeping decision without a reservation, and two keeping decisions of one order | Each refused |
| D4 | `pk_app` deletes a row | Refused |
| D5 | The order's reservation changed to one that no keeping decision of it names, or with its payment not `CAPTURED` | Refused by `orders_reservation_follows_a_late_payment` |
| D6 | `CANCELLED` to `CONFIRMED` by a shopper or an admin, written straight into the history | Refused by the database (`OrderMovesTest`) |
| D7 | Every statement of the shop that changes an order (`OneWayToMoveAnOrderTest`) | Five, `OrderBook.revive` the new one |

## The emails (`EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | `late-payment` for each of its four reasons | Its subject, the sentence of its reason, the amount and the order's page, in text and in HTML |
| E2 | "We have your payment" of an order that came back, and of one that did not | The sentence of a late payment exactly in the first |
| E3 | The email of #142 | Says that a late payment either confirms the order or goes back in full |

## The website (`web/src/lib/orders.test.ts`)

| Id | Case | Expected |
|---|---|---|
| W1 | A step from `CANCELLED` to `CONFIRMED` | "Paid late, confirmed again" |

## By hand, in the running shop

| Id | Case | Expected |
|---|---|---|
| M1 | An order paid in the window after its time ran out, with the stand-in's `settle` | The order's page shows it confirmed, with the history step; the inbox has one email |
| M2 | The same with no stock left | The page shows it cancelled and refunded; the inbox has the late payment's email and the refund's |

## Planted mistakes

Planned: each line of `LateRule`, each step of `LatePayments` (no claim, no release of the old reservation, no record of the stock, the order's lock left out, the decision written twice, the move from the wrong status, the refund's key from the cancel's move, no release of units of a payment that goes back, an email for `TOO_MUCH`), the keys, the new rows of the tables and their triggers.

## Seen failing

Filled in once the tests run.
