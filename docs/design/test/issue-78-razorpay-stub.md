# Test plan: E05-02 The stand-in for Razorpay

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21), every row passed.**
Ticket: #78 (E05-02).
Design: [../low-level/issue-78-razorpay-stub.md](../low-level/issue-78-razorpay-stub.md)

## Words used below

- **Stand-in:** the small fake Razorpay of this ticket, in `infra/razorpay-stand-in/`.
- **Integration test:** a test that starts real programs, here the stand-in in a container, and talks to it over the network.
- **Testcontainers:** the library with which a Java test starts a container and removes it afterwards.
- **Table test:** one test that runs once for each row of a table (`@ParameterizedTest`).
- **HMAC-SHA256, signature:** a code made from a message and a secret, which only the owner of the secret can make.
- **Webhook, event:** a message that Razorpay sends to the shop by itself; the stand-in keeps each one as an event.
- **Sink:** the stand-in's own receiver of webhooks, only for its own tests.
- **Fault:** a failure that a test asks the stand-in for.
- **Playwright:** the program that runs the browser tests, here in Chrome on a phone and a laptop and in Safari's engine on an iPhone.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

## Where the tests are

| Tests | Where | Run by |
|---|---|---|
| Razorpay's API, signatures, webhooks, refunds | `api/app/src/test/java/com/polluxkart/payment/RazorpayStandInTest.java` | `./mvnw -B test -pl app -am -Dtest='RazorpayStandIn*'` in `api/`, and `make ci-api` |
| Keys, faults, sending, the window's addresses | `RazorpayStandInControlsTest.java` beside it | the same |
| The window in real browsers | `web/e2e/razorpay.spec.ts` | `pnpm e2e e2e/razorpay.spec.ts` with a stand-in running, and `make ci-e2e` |
| The stand-in in the local shop | `infra/compose/test_stack.py`, `test_commands.py` | `make ci-e2e` |

Both Java classes share one container, `RazorpayStandIn.SERVER`, made from the same files that `compose.yml` uses.
Its webhooks go to the sink, and are held until a test sends them.
`RazorpayStandInControlsTest` puts the faults and the sink back after each test.

## Signatures (`RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | The test's own HMAC check, against two examples that Razorpay's library for Node.js publishes | Both give Razorpay's published signatures, so the tests check with Razorpay's rule and not only with the stand-in's |
| S2 | A shopper pays | The result has the payment id, the order id and a signature that is HMAC-SHA256 of `order_id|payment_id` with the key secret; it does not match another secret, another order's id or a changed payment id |
| S3 | A test asks for a forged result | The signature does not match the key secret |

## Orders (`RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| O1 | A new order with the receipt `attempt/7`, and no notes | Razorpay's fields in Razorpay's order, an id of `order_` and 14 letters or digits, status `created`, `attempts` 0, notes `[]`, the answer's bytes hold `attempt\/7`, and fetching it gives the same |
| O2 | An order with a note | The note as it was sent |
| O3 | Ten orders that Razorpay refuses: 99 paise, a fraction, an amount as text, no amount, no currency, dollars, a receipt of 41 characters, an unknown field, 16 notes, a note that is no text | 400 with Razorpay's error body, the code `BAD_REQUEST_ERROR`, the reason `input_validation_failed` and the field named |
| O4 | 100 paise, a receipt of 40 characters, 15 notes of which one has 256 characters | Taken |
| O5 | A body that is no JSON, a list, or `null` | 400, saying which of the two it is |
| O6 | An unknown order, payment or refund, an unknown order's payments and an unknown payment's refunds, and an unknown address | 400 "The id provided does not exist", and 404 for the address |

## Payments (`RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | A payment that is captured at once, and its order | Razorpay's fields of a payment, `captured` true, a fee and its tax, and the order `paid` with its amount paid |
| P2 | UPI, card, net banking and a wallet | Each fills in its own field (`vpa`, `card_id`, `bank`, `wallet`) and leaves the others empty |
| P3 | A payment that is only authorized | The page gets its result at once and the order stays `attempted`; a capture for another amount or without a currency is refused; a capture for its amount makes the order `paid`; a second capture is refused; the events are `payment.authorized`, `payment.captured`, `order.paid` |
| P4 | A capture of a failed payment | Refused |
| P5 | A failure for each of four reasons | The payment and the result for the page both say why, with Razorpay's source, step and reason |
| P6 | A shopper who was declined tries again on the same order | Two payments, `failed` and `captured`, and the order counts two attempts |
| P7 | A second payment for a paid order | Refused |
| P8 | A UPI payment that waits, then is approved, then is told to fail | `created` with no result for the page and no event; then `captured` with its three events; then refused, because a captured payment cannot fail |
| P9 | A payment that ran out, then is captured late | `failed`, then `captured`, as Razorpay warns can happen |
| P10 | A payment for another amount, and in another currency | Taken and rightly signed: the signature covers the ids, so the shop must check the amount itself |
| P11 | Four payments that the stand-in cannot make: an unknown outcome, way to pay or reason, and an amount of nothing | 400, naming what it can do |
| P12 | A declined payment, then authorized late, then captured | `authorized`, then `captured`; the events are `payment.failed`, `payment.authorized`, `payment.captured`, `order.paid`: authorized once |

## Webhooks (`RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| W1 | Every event of a payment with the description "PolluxKart order 2026/7 for ₹1,299" | The bytes hold `2026\/7` and `\u20b9`, as Razorpay's servers write them; each event is signed over its exact bytes with the webhook secret; one byte changed at the start, the middle or the end fails; the same JSON written again by Jackson has other bytes and fails |
| W2 | The events of a captured payment | `payment.authorized`, `payment.captured`, `order.paid`, each with Razorpay's envelope, and `payment.authorized` still says "authorized" |

## Refunds (`RazorpayStandInTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | A whole refund | Razorpay's fields, `processed`, the payment `refunded` and `full`, the events `refund.created` and `refund.processed`, and the refund recorded with its idempotency key |
| F2 | Parts of a payment until nothing is left | `partial` and then `full`; one paisa more is refused |
| F3 | Refunds that Razorpay refuses: of a payment not captured, of 99 paise, at an unknown speed, with an unknown field | 400 |
| F4 | Ten refunds with one idempotency key at the same moment, then another body with that key | One refund, the same id ten times, and 409 |
| F5 | An idempotency key of 9 characters, one with a space and one with a `/` | 400, and no refund |
| F6 | A refund that waits, and then is processed; another that waits and then fails | `pending` with only `refund.created`; then `processed`, or `failed` with the money back on the payment |

## Keys and faults (`RazorpayStandInControlsTest`)

| Id | Case | Expected |
|---|---|---|
| K1 | No key, the right key with another secret, a token that is not a user and password, a live key | 401 "Authentication failed", and a live key is named as refused |
| K2 | The stand-in started with a live key or a made-up one | It stops at once with exit code 1 and says it takes only test keys; its health shows its key id and whether webhooks are held |
| X1 | The next call fails with 429, 500, 502, 503 or 504 | That status with Razorpay's error body, then the next call works |
| X2 | A fault for one payment, twice | Another payment and the same payment's refunds are not touched; it fails twice, then works |
| X3 | A fault for `/v1/payments/*/refund` | A refund of any payment fails and none is made; fetching the payment works |
| X4 | A delay of 1.5 seconds against a client that waits half a second, and a delay of 0.8 seconds | The client gives up; the second answers after at least 0.8 seconds |
| X5 | A dropped connection | No answer at all. Java's own client asks once more by itself, so the fault drops two |
| X6 | Faults that a test removes | Forgotten |
| X7 | A fault without a method, outside `/v1/`, with the status 418, or for 0 times | 400 |
| X8 | A fault for `POST /v1/orders` | `GET /v1/orders` is still unknown (404); the POST fails |

## Sending webhooks (`RazorpayStandInControlsTest`)

| Id | Case | Expected |
|---|---|---|
| H1 | Held events | Nothing arrives until a test sends one; then it arrives once, with the stand-in's headers, its event id and its exact bytes and signature |
| H2 | An order whose events go by themselves, to a shop that takes 300 milliseconds | Each arrives once, in the order they happened, each after the shop answered the one before; none is sent again after its 200 |
| H3 | One event sent three times | Three deliveries of that event |
| H4 | One event sent ten times at the same moment to a shop that takes half a second | Ten deliveries, together in less than 2.5 seconds |
| H5 | Two events in the other order | They arrive in the order the test sent them |
| H6 | An event sent late, and one wrongly signed | It arrives after the delay; the wrong signature does not match the webhook secret |
| H7 | A shop that answers 500 for a while | The event is sent again, at least twice with 500, and then once with 200 when the shop works again |
| H8 | A shop that takes longer than 5 seconds | The delivery counts as no answer |
| H9 | A sending of 0 or 51 times, or with an unknown signature | 400, and nothing arrives |

## The window (`RazorpayStandInControlsTest`, `razorpay.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| C1 | The script and the window | Both are served, as JavaScript and HTML |
| C2 | The window asks for its order with another test key, and with its own | 401, and the order's amount and currency |
| C3 | The window sends an amount of 1 paisa with a payment | The payment is for the order's amount |
| C4 | A payment left waiting in the window | The window gets only the payment's id |
| C5 | In three browsers: a shop's page opens the window, the bank declines, the shopper pays with a card | The window shows the order's amount; the page hears the failure with its reason and the window stays open; then the window closes and the page gets a result signed with the key secret; the stand-in has a failed UPI payment and a captured card payment; no accessibility problem |
| C6 | In three browsers: a "paid" message that the page sends itself; a payment left waiting, the window closed; then Escape | The page's own message is not heard; Pay is disabled and the status says it waits; the page hears two dismissals and nothing else, and the payment is still `created` |

## The local shop (`test_stack.py`, `test_commands.py`)

| Id | Case | Expected |
|---|---|---|
| L1 | The stack of `make ci-e2e` | The stand-in runs, not as the administrator; an order paid there sends its three events to the API's address, each with a first delivery; the website reaches it by its name inside Docker; browsers get its script over HTTPS, without HSTS |
| L2 | The ports of `make up` | 8070 and 8444 by default; in a worktree 16 ports of their own, none of the defaults, none where the tests of the whole shop take theirs |

## Seen failing

Each test was seen failing before it passed, or was run against a planted mistake.

69 mistakes were planted one after another in the stand-in's server with `mutate.py`, which runs both Java classes after each.
62 were noticed at once.
The seven others showed seven missing checks, now added: the escaping of characters outside ASCII (W1), a declined payment authorized late (P12), a payment authorized twice (P12), a list taken as a body (O5), a fault for every method (X8), an event sent again after its 200 (H2), and events that do not wait for each other (H2).
Planted again, all seven were noticed.

13 more mistakes were planted in the script and the window, each followed by the browser test in all three browsers.
12 were noticed, among them a page that never hears it was paid, a failure that closes the window, a way to pay that is not sent, Escape ignored, and the amount shown in paise.
One cannot be noticed: dropping only the check of the sender's address.
The script also checks that the message comes from the frame that it opened, so only that frame after going to another address could send one, which the stand-in's own window never does.
Dropping both checks is noticed (C6).
The browser test failed first in all three browsers, which found two real limits that the design now names:

- Chrome loads nothing from `localhost` into a page that it thinks came from the internet, and a page that Playwright makes up counts as one. The test now serves its page from a server of its own on 127.0.0.1.
- Safari's engine loads no plain-HTTP script into an HTTPS page. The local shop now gives the stand-in an HTTPS door, which L1 checks.

A third failure was the test's own: two unnamed `main` landmarks, the page's and the window's. The window's is now named "Razorpay".
