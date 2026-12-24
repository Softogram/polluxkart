# Test plan: E13-01 Creating a Razorpay payment for an order, and opening Razorpay's window

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #138.**
Ticket: #138 (E13-01).
Design: [../low-level/issue-138-create-razorpay-payment.md](../low-level/issue-138-create-razorpay-payment.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Stand-in:** the fake Razorpay of #78, started once for the whole run by `RazorpayStandIn`. Its faults make it answer late, fail, or drop the connection.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, the stand-in for Razorpay included.
- **IDOR (insecure direct object reference):** using somebody else's order by sending its number.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, with the order's own row and with what the stand-in kept.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/PaymentCreationTest.java` and `PaymentFailuresTest.java`, `payment/internal/RazorpayGatewayTest.java`, `payment/internal/PaymentTablesTest.java`, and the changed `SettingsTest`, `DataExportTest` and `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` in `api/` |
| Settings | The rules of `RazorpaySettings`, in `SettingsTest`, which starts the program with each wrong value as a server would | the same |
| Contract | `ServiceContractsTest` sends `StartPayment`, `StartedPayment` and `PaymentDataApi`'s records through JSON and back | the same |
| Component | `web/src/lib/payments.test.ts`, `web/src/app/(shop)/(store)/orders/[number]/pay/` (`Pay.test.tsx`, `page.test.tsx`), the checkout's test, `web/src/proxy.test.ts`, and the page and settings in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/pay.spec.ts` | `make ci-e2e` |

`make ci` runs them all.
Orders that wait for their payment are written by `OrderWalk` (#146) for real accounts of the test, at a moment of the test's choice; P1 also places one through checkout, as the page does.

## Creating a payment (`PaymentCreationTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | A shopper places an order online through checkout, and asks to pay it | 201 with exactly `attempt`, `keyId`, `razorpayOrderId`, `amountPaise`, `currency`, `payBefore` and `secondsLeft`; `attempt` 1, `keyId` the stand-in's, `amountPaise` the order's `total_paise`, `INR`. The stand-in's order (`GET /v1/orders/{id}`) has that amount, `INR`, `created`, the attempt's id as `receipt` and the order's number in its notes. One row in `payables` with the total, one in `payments`, `CREATED` with that Razorpay order id |
| P2 | The request carries a body `{"amountPaise": 100, "amount": 100}` | The same 201; the stand-in's order holds the stored total, not 100 |
| P3 | The same key twice | The same `attempt` and `razorpayOrderId`; one row in `payments`; the stand-in has one order with that receipt |
| P4 | A second key after the first | `attempt` 2 with another Razorpay order; attempt 1's row is unchanged |
| P5 | Shopper B asks to pay shopper A's order, and anybody a number that no order has | 404 `order_not_found`, the two bodies equal without their request ids; no row in `payables` or `payments` for A's order |
| P6 | No session; no key; a key that is no UUID | 401 `unauthenticated`; 400 `validation_failed` naming the header; 400; nothing written |
| P7 | A cash order (`CONFIRMED`), an online order walked to `CONFIRMED`, and one walked to `CANCELLED` | 409 `order_not_awaiting_payment` for each; nothing written; their statuses unchanged |
| P7b | An online order that is still `PENDING_PAYMENT` but whose payment status is `CAPTURED`, as between Razorpay's capture and its move (#139) | 409 `order_not_awaiting_payment`; nothing written |
| P8 | An order placed 10 minutes ago | `payBefore` is exactly 25 minutes after its `placed_at`; `secondsLeft` is 900, within 5 seconds |
| P9 | Orders placed 23 minutes and 1 second ago, and 22 minutes 59 seconds ago | The first 409 `payment_too_late` with nothing written, the second 201 |
| P10 | Ten keys one after the other, then an eleventh | Attempts 1 to 10, then 409 `payment_attempts_used_up`; ten rows |
| P11 | Ten keys at the same moment | Ten 201s with the attempts 1 to 10, each once; ten rows; no 500 |
| P12 | One key ten times at the same moment | Every answer is 201 with one attempt, or 409 `payment_being_created`; at least one 201; one row |
| P13 | The shop's own order is never moved | After P1, the order's status, payment status and version are as placed, and its history has one row |
| P14 | Payment is asked, from its interface, for an order it already holds, with another amount | `IllegalStateException`; still one attempt, and one order at the stand-in |
| P15 | Payment, played by the test, answers with an amount one paisa less than the total, or in `USD` | Order shows no window: `IllegalStateException` for each |
| P16 | One key for two orders of one shopper | An attempt of each, with a Razorpay order of each |

## When Razorpay fails (`PaymentFailuresTest`)

The tests' settings give Razorpay 2 seconds to answer, so a late answer takes 3.

| Id | Case | Expected |
|---|---|---|
| F1 | The stand-in answers `POST /v1/orders` after 3 seconds | 503 `payment_unavailable` within 3 seconds; the attempt `NOT_CREATED`, `TIMED_OUT`; a log line `razorpay_unavailable`; then a new key gives 201 with attempt 2 |
| F2 | The stand-in drops the connection once | 503 `payment_unavailable`; `NOT_CREATED`, `UNREACHABLE`; exactly one request reached the stand-in, because a POST is never sent twice |
| F3 | The stand-in answers 429, 500, 502, 503 and 504 | 503 `payment_unavailable` for each; `NOT_CREATED`, `BUSY` |
| F4 | After F1, the same key again | 503 again, no new row, the stand-in asked no more |
| F5 | A `CREATING` attempt of the key, started 10 seconds ago | 409 `payment_being_created`, the row unchanged |
| F6 | A `CREATING` attempt of the key, started 31 seconds ago | 503; the row `NOT_CREATED`, `ABANDONED`; the stand-in was not asked |
| F7 | While the stand-in waits 1 second before it answers | No session of `pk_app` is `idle in transaction` in `pg_stat_activity` during the wait, and the answer is 201 |
| F8 | No log line of any test in this class | holds the key secret |
| F9 | A 503 answer | is Problem Details with `code` `payment_unavailable`, `status` 503 and a request id, and names neither Razorpay's words nor a key |

## The adapter (`RazorpayGatewayTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | Creating an order against the stand-in | Its id, amount and currency; the request had HTTP Basic with the key id and secret, `amount`, `currency`, `receipt` and `notes`, and nothing else |
| G2 | Called inside a transaction | `IllegalStateException`, and the stand-in got no order |
| G3 | A wrong key secret | `REFUSED` with status 401, a log line `razorpay_refused` naming the status, not the secret |
| G4 | A small server of the test answers 200 with another amount, another currency, the status `paid`, an id that is not `order_` and 14 letters or digits, and no JSON | `UNEXPECTED` for each |
| G5 | No server at the address | `UNREACHABLE` within the time to connect |
| G6 | A small server answers 307 to another small server | `UNEXPECTED`, and the second server is never reached, so the key never goes there |

## The settings (`SettingsTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | Each of `POLLUXKART_RAZORPAY_MODE`, `_KEY_ID` and `_KEY_SECRET` missing or blank | The shop does not start, and names it |
| S2 | `live` with `rzp_test_StandInOnly000` | Refused, naming `POLLUXKART_RAZORPAY_KEY_ID` |
| S3 | `live` with a live key and the stand-in's address | Refused, naming `POLLUXKART_RAZORPAY_ADDRESS` |
| S4 | `test` with a key that begins with `rzp_live_` | Refused, naming the key id |
| S5 | A mode other than `test` or `live`; a key id with other letters; an address `http://api.example`; 0 or 6 seconds to connect; 0 or 21 seconds to answer | Refused, naming each |
| S6 | `live`, a live key and `https://api.razorpay.com`; `test`, a test key and the stand-in | Accepted |
| S7 | The settings printed, and the refusal of a wrong value | `[secret]` in place of the secret; the refused value never in the output |
| S8 | Every example value of `.env.example` | Accepted, and the file lists exactly the settings of the program |

## The tables (`PaymentTablesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | `pk_app` deletes a row of either table, or changes an attempt's amount, order, number, key or start | Refused |
| T2 | An attempt `CREATED` moved back to `CREATING`, `NOT_CREATED` to `CREATED`, or one at work changed without ending it | Refused by the trigger |
| T3 | A `CREATED` attempt without a Razorpay id, a `NOT_CREATED` one without a failure, a `CREATING` one with an id | Refused, each by its own rule |
| T4 | An attempt whose amount is not its order's row's | Refused by the foreign key |
| T5 | A Razorpay order id that does not start with `order_`, or has 13 or 15 letters and digits, or a dash; an attempt 0 or 11; a currency other than INR; an amount below ₹1 | Refused |
| T6 | A second attempt 1 of an order, a second attempt with the same key, and two attempts with one Razorpay order | Refused, each by its own rule |
| T7 | The tables' owner, who may change every column, changes an attempt's amount, start or number, or a payable's amount with its count | Refused by the triggers |

## Who may call it, and the copy of a shopper's data

| Id | Case | Expected |
|---|---|---|
| A1 | `WhoMayCallWhatTest` | `POST /api/v1/orders/{number}/payments` is for a signed-in shopper |
| A2 | Two shoppers with an attempt each ask for their copy (`DataExportTest`) | Each part `payments` holds only their own attempt, with the order's number, the attempt, amount, status and time; neither file holds the other's Razorpay order id; Razorpay stands in `sharedWith` |
| A3 | Payment's own data, asked about one shopper's order beside another shopper's order (`PaymentCreationTest`) | Only the attempts of that order, 1 then 2 |
| A4 | Payment answers with an attempt of an order that is not the shopper's (`DataExportsTest`) | The copy holds no payment, and names no Razorpay |

## The website

| Id | Case | Expected |
|---|---|---|
| W1 | `startPayment` | `POST /api/v1/orders/<number>/payments` with the key in `Idempotency-Key`, the CSRF token, and no body |
| W2 | The pay page with an answer of the API | Razorpay's window opens once, with exactly the key id, the Razorpay order id, the answer's amount and currency, the shop's name, its logo (since #378), "Order PK2612-00042", `timeout` equal to `secondsLeft`, `modal.ondismiss`, and no `prefill`; an answer with another key id opens it with that key |
| W3 | Razorpay's window pays | The confirmation page is opened anew |
| W4 | The window is closed | "You closed the payment window." with the time to pay until, and "Pay ₹29,999" opens the window again for the same Razorpay order, with no request to the API |
| W5 | `payment_unavailable` | Its sentence, a reference, and "Try again", which sends a new key and opens the window after it succeeds |
| W6 | A failure after which the attempt may exist, such as a server error or no answer, then "Try again" | The same key again |
| W7 | `order_not_awaiting_payment`, `payment_too_late`, `payment_attempts_used_up` | Their sentences and "See your order", no "Try again" |
| W8 | Razorpay's script fails to load | "We could not load the payment window." and "Try again" loads it again |
| W9 | `payBefore` passes while the window is closed | No "Pay" button, and the sentence that the time is over |
| W10 | The focus | moves to the heading of each state that takes the window's place |
| W11 | The checkout places an online order, and a cash order | The pay page opens anew for the first, the confirmation page for the second |
| W12 | The policy of `/orders/<number>/pay`, `/checkout`, the confirmation page and `/` (`proxy.test.ts`) | Only the pay page names Razorpay's hosts, or the stand-in's address for a stand-in |
| W13 | The website without `RAZORPAY_CHECKOUT`, or with `http://checkout.razorpay.com/v1/checkout.js`, `https://evil.example/v1/checkout.js` or a value with a space (`addresses.test.ts`) | It does not start, and names the setting |
| W14 | The pay page built on the server (`addresses.test.ts`) | It asks the API for the order only; another shopper's order is "not found" with status 404; an order that does not wait leads to its confirmation page |
| W15 | The sentences of the five new codes in `explain.ts` | Each has one, without a digit |

## In real browsers (`pay.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| E1 | A shopper places an order online through checkout | The pay page opens, the stand-in's window shows the order's total, "Pay" leads to the confirmation page, which says that the order waits for the payment's check; no line in the console, so the policy stopped nothing |
| E2 | The shopper closes the window, then presses "Pay" again | The page says that the window is closed, the window opens again for the same Razorpay order, and paying leads on as in E1 |
| E3 | The checkout page, the confirmation page and the front page | Load nothing from the stand-in's address, and their policy does not name it |
| E4 | Another shopper opens the pay page of the first shopper's order | "Not found" |

## Planted mistakes

The planted mistakes of the API are in `build/m138.py`, those of the website in `build/w138.py`, on this laptop outside the repository.
Each must be noticed by at least one test above, or be named here with the reason that no test can notice it.
The results are in the description of the pull request.
</content>
</invoke>
