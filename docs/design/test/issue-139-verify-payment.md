# Test plan: E13-02 Checking the payment that Razorpay's window reports

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #139.**
Ticket: #139 (E13-02).
Design: [../low-level/issue-139-verify-payment.md](../low-level/issue-139-verify-payment.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. A test pays there as a shopper would in the window, and gets back what the window reports.
- **Report:** what Razorpay's window hands to our page after a payment: the payment's id and its signature.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers.
- **IDOR (insecure direct object reference):** using somebody else's order by sending its number.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

"Nothing changed" below means: the order's status, payment status, version and history, its reservation, and the emails in the outbox are as before.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/payment/src/test/java/com/polluxkart/payment/internal/razorpay/RazorpaySignatureTest.java` | `./mvnw -B test -pl app -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/PaymentCheckTest.java` and `PaymentCheckFailuresTest.java`, and the changed `RazorpayGatewayTest`, `PaymentTablesTest`, `PaymentCreationTest`, `AdminOrdersTest`, `DataExportTest` and `WhoMayCallWhatTest` | the same |
| Contract | `ServiceContractsTest` sends `VerifyPayment`, `VerifiedPayment`, `PaymentCaptured` and the changed `SavedPayment` through JSON and back | the same |
| Component | `web/src/lib/payments.test.ts`, `Pay.test.tsx` of the pay page, and the page of one order in admin | `pnpm test` in `web/` |
| Browser | `web/e2e/pay.spec.ts` | `make ci-e2e` |

## The signature (`RazorpaySignatureTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | Razorpay's published example: its order, payment, secret and signature | Fits |
| U2 | The same with one character changed: of the order, of the payment, of the secret, and each of the 64 of the signature in turn | Never fits |
| U3 | The signature cut short, longer, empty, in capital letters, or with letters outside ASCII | Never fits, and no exception |

## Checking a payment (`PaymentCheckTest`)

| Id | Case | Expected |
|---|---|---|
| V1 | A shopper places an order through checkout, pays it at the stand-in, and sends the report | 200 `{"state": "PAID"}`; the order `CONFIRMED` with payment status `CAPTURED`; one more row of history, by `SYSTEM`; the attempt `CAPTURED` with the payment's id and a moment; the reservation `COMMITTED`; one `PaymentCaptured`, one `OrderConfirmed`; one email "We have your payment" |
| V2 | A paid order's report again, also once the order is packed | 200 `PAID`; Razorpay is not asked again; nothing more of anything in V1 |
| V3 | One report ten times at the same moment, in 5 rounds with a new order each | Ten 200 `PAID` in each round; one move, one event, one email |
| V4 | A signature with one character changed; the stand-in's wrongly signed payment | 400 `payment_not_verified`; nothing changed; the attempt still `CREATED`; Razorpay not asked; a log line `payment_signature_refused` without the signature |
| V5 | A genuine report of the shopper's **other** order | 400 `payment_not_verified`, and neither order changed |
| V6 | V5 with the other order's `razorpayOrderId` in the body as well | The same |
| V7 | Shopper B sends shopper A's genuine report for A's order; anybody a number that no order has | 404 `order_not_found`, the two bodies equal without their request ids; nothing changed; Razorpay not asked |
| V8 | The payment took 1 paisa less, 1 paisa more, or USD | 409 `payment_being_checked`; nothing changed; the attempt `MISMATCHED` with what was wrong, the amount and the currency; one error line `payment_mismatch`; the same report again gives the same answer and no second line |
| V9 | The payment is only authorized | 200 `WAITING`; nothing changed; the attempt `AUTHORIZED` with the payment's id. Then the stand-in captures it, and the same report gives `PAID` as in V1 |
| V10 | The payment was refunded in full before the report came | 409; `MISMATCHED`, `REFUNDED`; nothing changed |
| V11 | Two attempts of one order, the second one paid | 200 `PAID`; attempt 2 `CAPTURED`, attempt 1 still `CREATED` |
| V12 | Two attempts of one order, both paid, both reported | The first 200, the second 409 `payment_being_checked`; both attempts `CAPTURED`; one move, one email; an error line `captured_payment_without_order` for the second |
| V13 | The order was cancelled before the report came | 409 `payment_being_checked`; the attempt `CAPTURED`; the order still `CANCELLED`, its payment status unchanged; the error line |
| V14 | The order's stock was given back before the report came | 409; the attempt `CAPTURED`; the order still `PENDING_PAYMENT`; the error line |
| V15 | No session; no body; a payment id or a signature of another form, such as `pay_../orders` | 401; 400; 400 `validation_failed` naming the field; Razorpay not asked |
| V16 | A new payment is asked while an attempt is `AUTHORIZED` or `MISMATCHED`, with a new key and with the old one; and while one is `CAPTURED` and the order still waits (as after V14) | 409 `payment_being_checked`, and no new attempt |
| V17 | Only the listener runs, as after a crash: `PaymentCaptured` is published, and no request confirms | The order `CONFIRMED`, the reservation `COMMITTED`, one email |
| V18 | A right payment is settled after a mismatch of the same attempt | `CAPTURED`, with the mismatch still on the row; one event |
| V19 | Payment announces money of another amount than the order's total | Not confirmed, one error line, and the order still waits |

## When Razorpay fails (`PaymentCheckFailuresTest`)

The tests' settings give Razorpay 2 seconds to answer.

| Id | Case | Expected |
|---|---|---|
| X1 | The fetch is answered after 3 seconds | 503 `payment_check_unavailable` within 3 seconds, one request at the stand-in; nothing changed; the attempt `AUTHORIZED`. The same report later gives `PAID` |
| X2 | The connection is dropped twice, then works | 200 `PAID` |
| X3 | 500 or 429 once, then an answer | 200 `PAID` |
| X4 | 503 for ever | 503 after three requests; nothing changed |
| X5 | 404 for the payment | 503 after one request; an error line `razorpay_refused` |
| X6 | While the stand-in waits 1 second before it answers | No session of `pk_app` is `idle in transaction`, and the answer is 200 |
| X7 | No log line of any test in this class | holds the key secret or a signature |

## The adapter and the tables

| Id | Case | Expected |
|---|---|---|
| G7 | Fetching a payment that the stand-in captured, authorized, failed and refunded | Its id, Razorpay order, paise, currency and state |
| G8 | A small server answers with another payment's id, no order, an amount that is a text or a fraction, an unknown status, or no JSON | `UNEXPECTED` for each |
| G9 | Fetching inside a transaction | `IllegalStateException`, and no request |
| G10 | Fetching an id of another form | `IllegalArgumentException`, and no request |
| T8 | Every move between two statuses, 36 of them | Only the eight of the design pass |
| T9 | A captured attempt without its payment or moment; a mismatch without its amount; a payment id of another form; one payment for two attempts | Refused, each by its own rule |
| T10 | A later move that changes the Razorpay order, or the mismatch | Refused by the trigger |

## Who may call it, admin and the copy of a shopper's data

| Id | Case | Expected |
|---|---|---|
| A5 | `WhoMayCallWhatTest` | `POST /api/v1/orders/{number}/payments/verify` is for a signed-in shopper |
| A6 | An admin reads an order with a mismatched and a captured attempt, beside another order with attempts | Only this order's attempts, in order, with their states, ids, moments and what was wrong |
| A7 | The copy of a shopper's data after a paid order | The attempt has its payment's id and when it was captured |

## The website

| Id | Case | Expected |
|---|---|---|
| W16 | `verifyPayment` | `POST /api/v1/orders/<number>/payments/verify` with exactly the payment's id and the signature, and the CSRF token |
| W17 | The window reports a payment, and the API says `PAID` | "Checking your payment" with the focus, then the confirmation page is opened anew |
| W18 | `WAITING`, then `PAID` | The page asks again by itself after 2 seconds, and opens the confirmation page |
| W19 | `WAITING` four times; 503 four times; no answer four times | Four requests with one report, after 2, 4 and 8 seconds; then "Your payment is still being checked", "Check again", which sends the report again, "See your order", and no button to pay |
| W20 | `payment_not_verified` and `payment_being_checked` | Each its heading and sentence, "See your order", no button to pay and no "Try again"; one request |
| W21 | Another error | Its sentence, a reference, "Check again" and "See your order" |
| W22 | The time to pay passes while a payment is checked | The state stays |
| W23 | `payment_being_checked` when a payment is started | "We are checking your payment", and Razorpay's window does not open |
| W24 | The sentences of the three new codes in `explain.ts` | Each has one, without a digit |
| W25 | The page of one order in admin with no attempt, a captured one and a mismatched one | No part "Payments"; the ids and moments; the warning with both amounts |

## In real browsers (`pay.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| E1 | A shopper pays in the window of the stand-in (changed) | The confirmation page says that the order is confirmed |
| E5 | One digit of the signature is changed between the page and the shop | "We could not confirm this payment", no button to pay, and the order still waits |

## Planted mistakes

The planted mistakes of the API are in `build/m139*.py`, one file for each group of tests that can notice them, and those of the website in `build/w139.py`, on this laptop outside the repository.
Each must be noticed by at least one test above, or be named here with the reason that no test can notice it.
The results are in the description of the pull request.
