# Test plan: E13-04 Trying again to pay an order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-24).**
Ticket: #141 (E13-04).
Design: [../low-level/issue-141-retry-payment.md](../low-level/issue-141-retry-payment.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`.
- **Fault:** what a test tells the stand-in to do to the next request of an address, such as answering 500.
- **Dismissed attempt:** an attempt whose window the shopper closed without paying. Its Razorpay order stays open.
- **Browser test:** a test in a real browser against the whole shop in containers (`make up`), on a phone, an iPhone and a laptop.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

"Razorpay was asked nothing" below means: a fault on `POST /v1/orders` was set before the request, and the next start of another order still meets it with 503.
Most of what #138 and #139 built is tested there already: P3 to P12 of [issue-138-create-razorpay-payment.md](issue-138-create-razorpay-payment.md) (numbers, keys, refusals, 10 attempts, ten at once) and V12 of [issue-139-verify-payment.md](issue-139-verify-payment.md) (two tabs paid).
This plan adds what trying again needs on top.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `AttemptRuleTest` in `api/payment/src/test/java/com/polluxkart/payment/internal/` | `./mvnw -B test -pl app -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/PaymentRetryTest.java` and `PayNowTest.java`, and the changed `OrderConfirmationTest` | the same |
| Website | `web/src/components/orders/PayNow.test.tsx`, the changed `OrderDetail.test.tsx` and `Confirmation.test.tsx`, and `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/retry-payment.spec.ts` | `make ci-e2e` |

## The rule of the next attempt (`AttemptRuleTest`)

| Id | Case | Expected |
|---|---|---|
| N1 | No attempt; 1 to 9 attempts, each `CREATING`, `CREATED` or `NOT_CREATED` | `CAN_START` |
| N2 | 10 attempts, none paid | `ATTEMPTS_USED_UP` |
| N3 | One attempt `AUTHORIZED`, `CAPTURED` or `MISMATCHED`, among others, with 1 or 10 attempts | `BEING_CHECKED` |
| N4 | More attempts than 10, as no database allows | `ATTEMPTS_USED_UP` |
| N5 | 10 attempts counted under the hold, with fewer rows read; 9 counted, with 10 rows | `ATTEMPTS_USED_UP`; `CAN_START`: the count decides |

## Trying again (`PaymentRetryTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | Attempt 1 started and dismissed, then "Pay now" with a new key | 201 attempt 2, another Razorpay order of the same amount; attempt 1's row exactly as before, and its Razorpay order at the stand-in still `created` |
| T2 | Razorpay answers 500 to attempt 1, then a new key | 503 `payment_unavailable` and attempt 1 `NOT_CREATED`; then 201 attempt 2 `CREATED`, attempt 1 still `NOT_CREATED` |
| T3 | Attempt 2 is paid, and its report sent | 200 `PAID`; the order confirmed once: one move by the shop, the reservation committed, one email; attempt 1 still `CREATED` |
| T4 | Then attempt 1's window, left open, is paid too, and its report sent | 409 `payment_being_checked`; attempt 1 `CAPTURED`; the order exactly as after T3; a line `captured_payment_without_order` naming the order as `CONFIRMED` |
| T5 | Two tabs press "Pay now" at the same moment after a dismissed attempt 1, in 5 rounds | 201 each, attempts 2 and 3 with two Razorpay orders; each paid at the same moment: one move, one email, both attempts `CAPTURED` |
| T6 | One key of attempt 2 sent twice at once, and again later | One attempt 2, one Razorpay order; 2 attempts in all |
| T7 | Shopper B starts a payment of shopper A's order after A's attempt 1, and reads it | 404 `order_not_found` for both, exactly as for a number that no order has; A's attempts as before |
| T8 | A refusal: a cash order, a confirmed one, a cancelled one, one past its time to pay, one with 10 attempts, one being checked | 409 with `order_not_awaiting_payment`, `payment_too_late`, `payment_attempts_used_up` and `payment_being_checked`; no attempt written; Razorpay was asked nothing |
| T9 | Trying again does not move the time to pay: an order placed 10 minutes ago, attempt 1 and then attempt 2 | Both answers have the same `payBefore`, 25 minutes after placing |
| T10 | Attempt 1 dismissed, attempt 2 `AUTHORIZED` while the order still waits, then attempt 1's key sent again | 409 `payment_being_checked`, never attempt 1's Razorpay order; attempt 1 as before, 2 attempts in all |

## Whether the order can be paid (`PayNowTest`)

| Id | Case | Expected |
|---|---|---|
| V1 | An order that waits, with no attempt | `payNow` `YES`, `payBefore` 25 minutes after `placedAt`; no row of `payment.payables` written, and Razorpay was asked nothing |
| V2 | After a dismissed attempt, and after one that Razorpay did not create | `YES` |
| V3 | A cash order, a confirmed one, a cancelled one, and one that waits with its money in (`CAPTURED` before its move) | `NOT_WAITING`, `payBefore` null, and payment asked nothing |
| V4 | Placed 23 minutes and 1 second ago; 22 minutes and 55 seconds ago | `TOO_LATE` with its `payBefore`; `YES` |
| V5 | 10 attempts; 9 attempts | `ATTEMPTS_USED_UP`; `YES` |
| V6 | An attempt `AUTHORIZED`, `CAPTURED` or `MISMATCHED`; one `AUTHORIZED` past the time to pay; one with 10 attempts | `BEING_CHECKED` each |
| V7 | For each case of V1 to V6, `POST .../payments` with a new key right after the read | `YES` with 201, and each other value with its 409, as the design's table pairs them |
| V8 | The read of an order that waits, and of a confirmed one | One call `Payments.nextAttempt` and one query in the schema `payment`; none for the confirmed one |
| V9 | Another shopper reads the order | 404, with no `payNow` in it |

## The order's page and its other readers (`OrderConfirmationTest`)

| Id | Case | Expected |
|---|---|---|
| C8 | The read of an order that does not wait | Still three queries, as #135 built it |
| C10 | The fields of the answer | `payNow` and `payBefore` among them, after `history` |

## The website

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `PayNow.test.tsx` | `YES` with a `payBefore` | "Your order waits for its payment until 10:40 am." in India's time, and a link "Pay now" to `/orders/<number>/pay` |
| W2 | the same | `BEING_CHECKED`, `TOO_LATE`, `ATTEMPTS_USED_UP` | Each its sentence of the design, and no link |
| W3 | the same | `NOT_WAITING` | Nothing at all |
| W4 | the same | A number with characters that an address escapes | The link is `payPageOf(number)` |
| W5 | `OrderDetail.test.tsx` | An order that waits, and a confirmed one | "Pay now" in the part of the order for the first, nothing for the second; "Buy again" for both |
| W6 | `Confirmation.test.tsx` | The same two | "Pay now" below "When your payment is through" for the first; nothing for the second |
| W7 | `addresses.test.ts` | The order's page and the confirmation page of an order that waits, and of a cash order | The server's HTML holds `<a href="/orders/PK2612-00043/pay">Pay now</a>` and the time in India for the first; no "Pay now" for the second. Both pages call nothing more than before |

## In the browser (`retry-payment.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| E1 | Place an order online, close the window, "See your order" | The order's page says "Waiting for payment", until when, and "Pay now"; `look()` passes |
| E2 | "Pay now" | The pay page opens a window for another Razorpay order than the first; two starts in all |
| E3 | Pay in it | The confirmation page: "Thank you, your order is placed"; the order's page says "Paid online" and has no "Pay now"; the pay page leads to the confirmation |
| E4 | The pay page of the paid order | Leads to its confirmation, and starts nothing: two starts in all |
| E5 | The same on the phone, the iPhone and the laptop | Each passes |

## Planted mistakes

Each must make at least one test above fail.

- `AttemptRule.next`: `>=` becomes `>`; a paid attempt is not looked for; `MISMATCHED` is left out of paid.
- `Payments.claim` asks its own count again instead of the rule; `BEING_CHECKED` comes after the earlier key; the answer `ATTEMPTS_USED_UP` for 9.
- `OrderPayments.payNow`: `NOT_WAITING` is not checked first; the time is not checked; `BEING_CHECKED` after `TOO_LATE`; the least time left is 0; `payBefore` from now and not from placing; `payBefore` given for an order that does not wait.
- The controller drops `payNow`, or always answers `YES`.
- `PayNow`: a link to the order's page; the button also for `TOO_LATE`; `readableUntil` of `placedAt`; nothing for `BEING_CHECKED`.
- `OrderDetail` and `Confirmation` leave out `PayNow`.

## Seen failing

Run on 2026-12-24 with `mutate.py` and `mutate_web.py`, each mistake alone in a copy of the branch.

- **API: 21 planted mistakes, 20 noticed.**
Each of the rule's, the start's, the order's view's and the controller's mistakes above made at least one test fail, most of them several.
- **"`BEING_CHECKED` comes after the earlier key" was not noticed at first.**
It is a real gap: a tab that sends attempt 1's key again after attempt 2 got money would get attempt 1's open Razorpay order back, and could pay the order twice.
T10 was added for it, and it fails with the mistake.
- **"The start counts the rows instead of the count under the hold" is noticed by nothing, and cannot be.**
`PaymentAttempts.begin` writes the row and adds one to the count in one transaction, under the hold of the order's row, so both numbers are always the same when the rule is asked.
N5 checks that the rule takes the count it is given.
- **Website: 9 planted mistakes, all noticed:** a link to the order's own page, the number not escaped, the button when too late, nothing said when being checked, the time from placing, a reason in other words, a button for an order that does not wait, and "Pay now" left out of each of the two pages.
- **"A link of Next.js instead of a plain link" is not a website test's to notice.**
Both write the same `<a href>`.
Only a real browser sees the difference, because the pay page's security policy comes only with a page loaded from the beginning: E2 opens Razorpay's window after the press.
- **Browser:** E1 to E5 passed on the phone, the iPhone and the laptop, beside `pay.spec.ts` and `order-history.spec.ts`: 9 runs.
