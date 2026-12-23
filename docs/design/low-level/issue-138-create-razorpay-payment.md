# E13-01 Creating a Razorpay payment for an order, and opening Razorpay's window

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23), in `api/payment/`, `api/order/` and `web/src/app/(shop)/(store)/orders/[number]/pay/`.**
Ticket: #138 (E13-01), part of epic #23.
Test plan: [../test/issue-138-create-razorpay-payment.md](../test/issue-138-create-razorpay-payment.md)

## Words used below

- **Razorpay:** the payment company of the shop (owner decision, 2026-09-13).
- **Razorpay order:** Razorpay's record of an amount to be paid, which the shop's server creates before the shopper pays.
  It is not the shop's own order, and an unpaid one costs nothing.
- **Payment attempt:** one try to take the money of one order: one row in `payment.payments`, and at most one Razorpay order.
  An order can have several, numbered 1, 2, 3.
- **Razorpay's window (Checkout):** the payment form that a script of Razorpay's (`checkout.js`) opens in a frame over the shop's page.
- **Key id and key secret:** Razorpay's user name and password for the shop's server.
  The key id is public, and the browser needs it to open the window.
  The key secret never leaves the server.
- **Test key and live key:** a key id that begins with `rzp_test_` takes no real money; one that begins with `rzp_live_` does.
- **Stand-in:** the fake Razorpay of #78 (`infra/razorpay-stand-in/`), which answers as Razorpay does and takes no money.
- **Adapter:** the one class that talks to Razorpay, behind an interface of our own (`PaymentGateway`).
- **Timeout:** the longest the shop waits for Razorpay before it gives up.
- **Transaction:** a group of database changes that are saved all together or not at all, holding a database connection until it ends.
- **Idempotency key:** a random id that the page sends in the header `Idempotency-Key`, so that sending the same request twice does it once.
- **CSP (Content Security Policy):** a header that tells the browser which scripts and frames a page may load.
- **Stock hold:** the 30 minutes for which an order paid online holds its units (#133).

## What was already decided before this document

- **Razorpay, on a new merchant account of the owner; its keys only in a local `.env` and, on servers, in a secrets store** (owner decision, 2026-09-13, decisions.md "Payments: Razorpay").
- **Services in one codebase, calling each other only through their interfaces** (owner decisions, 2026-09-13 and 2026-12-19).
  order may call payment, and payment never calls order ([service-boundaries.md](../high-level/service-boundaries.md), rule 7).
- **The shopper's payment endpoints belong to order**, which checks ownership and status before it calls payment (rule 7).
- **The amount is the order's stored total, never the browser's**, the currency is INR, and Razorpay's `receipt` is our attempt id ([polluxkart-commerce](../../../.claude/skills/polluxkart-commerce/SKILL.md), section 8).
- **No call to Razorpay while a transaction is open,** with time limits of 2 seconds to connect and 10 to answer, and creating a Razorpay order is never repeated by itself ([polluxkart-third-party-integration](../../../.claude/skills/polluxkart-third-party-integration/SKILL.md), rules 3 to 5).
- **The shop refuses to start without its Razorpay settings, and a live configuration refuses a test key** (rule 8).
- **An online order is placed `PENDING_PAYMENT` with payment status `AWAITING`, and holds its stock for 30 minutes** (#133).
- **A shopper sees only their own orders, and "not yours" answers exactly like "does not exist"** (#135).
- **Another company's script joins only the page that needs it** ([polluxkart-frontend](../../../.claude/skills/polluxkart-frontend/SKILL.md), "Content Security Policy").

## Why

An order paid online is placed today, and nothing can pay it.
The first version created its Razorpay order with the amount that the browser sent, and skipped the checks when its keys were missing ([legacy audit](../../legacy/audit-2026-09.md), section 1.6).
So this ticket starts a payment for exactly the order's stored total, for the shopper whose order it is, and opens Razorpay's window for it.
Checking the payment (#139), Razorpay's messages (#140), trying again (#141) and refunds (#145) come later.

## The change

### The address and what it asks

`POST /api/v1/orders/{number}/payments`, for a signed-in shopper, with the CSRF token like every change from the browser.

```http
POST /api/v1/orders/PK2612-00042/payments
Idempotency-Key: <a new UUID for each visit of the pay page>
```

It has no body.
A body is not read, so an amount in it changes nothing.

### What it answers

201, and the same answer for every repeat of the key:

```json
{ "attempt": 1, "keyId": "rzp_test_StandInOnly000", "razorpayOrderId": "order_Qs9vE2kXb1T0aZ",
  "amountPaise": 2999900, "currency": "INR", "payBefore": "2026-12-23T10:40:00Z", "secondsLeft": 1385 }
```

- `amountPaise` and `currency` are the Razorpay order's, which the adapter checked are the order's total and INR.
- `payBefore` is 25 minutes after the order was placed: Razorpay's window closes itself then, 5 minutes before the stock hold ends.
- `secondsLeft` is the seconds from the moment of the answer to `payBefore`, worked out by the server, so the page needs no clock of its own.
  The page passes it to Razorpay's window as `timeout`.

### Refusals

| Status and code | When | What was written |
|---|---|---|
| 400 `validation_failed` | No key, or a key that is no UUID | Nothing |
| 401 `unauthenticated` | No session | Nothing |
| 404 `order_not_found` | No order has this number, or it is another shopper's | Nothing |
| 409 `order_not_awaiting_payment` | The order is not `PENDING_PAYMENT` with `AWAITING`, such as a cash order or a paid one | Nothing |
| 409 `payment_too_late` | Less than 2 minutes are left before `payBefore` | Nothing |
| 409 `payment_attempts_used_up` | The order has 10 attempts already | Nothing |
| 409 `payment_being_created` | The same key is still at work, for less than 30 seconds | Nothing new |
| 503 `payment_unavailable` | Razorpay did not answer in time, could not be reached, was busy, or refused | The attempt, closed as `NOT_CREATED` |

The first four are checked by order before it calls payment, so none of them writes an attempt.

### The steps

`OrderPayments.start` in `order.internal` opens no transaction, because it calls another service (`ServiceCallGuard`).

1. **The order is the shopper's own,** read with `ShopperOrders.one(shopper, number)` (#135): another shopper's order is `order_not_found`, exactly as a number that no order has.
2. **It waits for its payment:** `PENDING_PAYMENT`, payment status `AWAITING`.
   The orders table allows `AWAITING` only to an order paid `ONLINE` (`orders_status_fits_payment`), so a cash order never gets this far.
   Creating a payment changes no status of the order.
3. **There is time:** at least 2 minutes before `payBefore`.
4. **payment is asked** with `PaymentApi.start(StartPayment)`: the order's id and number, its stored total, and the key.
5. **The answer becomes the page's:** a created payment is 201, the other outcomes are the refusals above.

`Payments.start` in `payment.internal`:

1. **A short transaction claims the attempt.**
   It adds the order's row of `payment.payables` the first time, with its amount, and holds that row (`FOR UPDATE`), so two attempts of one order never take one number.
   An amount that differs from the row's is a mistake of the caller, and is refused.
   A key that came before answers as it did then (below).
   With 10 attempts already, the answer is "used up".
   Otherwise a new row of `payment.payments` is written as `CREATING`, with the next number.
2. **Razorpay is asked, with no transaction open:** `POST /v1/orders` with the amount in paise, `INR`, the attempt's id as `receipt`, and the order's number as a note.
   The adapter refuses to call when a transaction is open, so a later change cannot put the call inside one by mistake.
3. **A second short transaction writes the result:** `CREATED` with Razorpay's order id, or `NOT_CREATED` with why.
   Each changes the row only while it is still `CREATING`, so a repeat that closed it meanwhile wins, and the request answers as the row says.

### One key, one attempt

| The attempt of the key | A repeat with the same key |
|---|---|
| `CREATED` | The same answer, with its Razorpay order and a fresh `secondsLeft` |
| `NOT_CREATED` | 503 `payment_unavailable` again: the page makes a new key for "Try again" |
| `CREATING`, for less than 30 seconds | 409 `payment_being_created` |
| `CREATING`, for 30 seconds or more | The run died, because a call to Razorpay ends within 25 seconds. The repeat closes it as `NOT_CREATED` and answers 503 |

The key belongs to one order: the same key for another order is another attempt.
A key is a UUID, as for placing an order (#133).

### When Razorpay fails

Creating a Razorpay order is not safe to repeat, because Razorpay documents no idempotency key for it.
So nothing is tried again by itself.

| What happens | The attempt | The log |
|---|---|---|
| No answer within 10 seconds | `NOT_CREATED`, `TIMED_OUT` | `razorpay_unavailable`, a warning |
| No connection within 2 seconds, or the connection is lost | `NOT_CREATED`, `UNREACHABLE` | `razorpay_unavailable`, a warning |
| 429 or 5xx | `NOT_CREATED`, `BUSY` | `razorpay_unavailable`, a warning, with the status |
| Another 4xx, such as a wrong key | `NOT_CREATED`, `REFUSED` | `razorpay_refused`, an error, with the status and Razorpay's `code`, `reason` and `field` |
| An answer whose amount, currency or status is not what was asked | `NOT_CREATED`, `UNEXPECTED` | `razorpay_answer_unexpected`, an error |

The shopper gets 503 `payment_unavailable` in each case, and the order and its stock hold stay as they were.
A Razorpay order that was created while its answer was lost stays unpaid: nobody knows its id, so nobody can pay it, and it costs nothing.
The log never holds Razorpay's `description`, which may change its words, nor the key secret.

### The tables

In the new schema `payment`, created by its first migration, with the roles as every service has them.

| Table | What it holds |
|---|---|
| `payables` | One row for each order that payment was asked about: `order_id` (the primary key), `amount_paise` (at least ₹1), `currency` (`INR`), `first_asked_at`. Its row is held while an attempt is claimed |
| `payments` | One row for each attempt: `id` (the `receipt`), `order_id`, `attempt` (1 to 10), `idempotency_key`, `amount_paise`, `currency`, `status`, `razorpay_order_id`, `failure`, `started_at`, `ended_at` |

The database keeps the rules:

- `UNIQUE (order_id, attempt)`, `UNIQUE (order_id, idempotency_key)` and `UNIQUE (razorpay_order_id)`.
- Each attempt's amount and currency are its order's row's, by a foreign key on `(order_id, amount_paise, currency)`.
- `CREATING` has neither a Razorpay order id nor a failure, `CREATED` has the id and no failure, and `NOT_CREATED` has a failure and no id.
- A Razorpay order id looks like `order_` and 14 letters or digits.
- A trigger lets an attempt move only from `CREATING` to `CREATED` or `NOT_CREATED`, and changes nothing else of it.
- `pk_app` may add rows and read them, change only `status`, `razorpay_order_id`, `failure` and `ended_at` of an attempt, and delete nothing.

### The settings

| Setting | Local shop and tests | On a server |
|---|---|---|
| `POLLUXKART_RAZORPAY_MODE` | `test` | `test` on staging, `live` in production |
| `POLLUXKART_RAZORPAY_ADDRESS` | the stand-in: `http://razorpay:8070`, or `RazorpayStandIn.address()` | `https://api.razorpay.com` (also the value in `application.yml`) |
| `POLLUXKART_RAZORPAY_KEY_ID` | `rzp_test_StandInOnly000` | from the secrets store |
| `POLLUXKART_RAZORPAY_KEY_SECRET` | `only-for-the-stand-in-of-razorpay` | from the secrets store |
| `POLLUXKART_RAZORPAY_CONNECT_WITHIN` | `2s` (`application.yml`) | `2s` |
| `POLLUXKART_RAZORPAY_ANSWER_WITHIN` | `10s` (`application.yml`), `2s` in the API's tests | `10s` |

The shop does not start when:

- a setting is missing, or the key secret is empty;
- the key id is not `rzp_test_` or `rzp_live_` and 8 to 32 letters or digits;
- the mode is `live` and the key id is not a live one, such as the stand-in's `rzp_test_StandInOnly000`, or the address is not `https://api.razorpay.com`;
- the mode is `test` and the key id is a live one;
- the address is not `https://...`, or `http://` to a stand-in on this machine (`localhost`, `127.0.0.1` or `razorpay`);
- the time to connect is not 1 to 5 seconds, or the time to answer not 1 to 20 seconds.

The key secret is held as `Secret`, which prints as `[secret]`, so the settings, a log line or an answer can never show it.
The webhook secret joins with #140, which is the first to use it.

The website has one setting more, `RAZORPAY_CHECKOUT`: the address of Razorpay's script.
It is `https://checkout.razorpay.com/v1/checkout.js` on a server, and the stand-in's `https://localhost:<its port>/v1/checkout.js` in the local shop.
The website does not start with any other value.

### The pay page: `/orders/<number>/pay`

Razorpay's window opens on a page of its own, which only pays one order.

- **After "Place order",** the checkout opens it anew for an order paid online, in place of the confirmation page (`openAnew`, #135).
  A cash order still goes to its confirmation page.
- **The server reads the order** for the visitor's own session.
  Another shopper's order and a number that no order has are "not found", as on the order's other pages.
  An order that does not wait for its payment leads to its confirmation page.
- **The page asks for the payment once for each visit,** with one key, while it loads Razorpay's script.
  Then it opens the window with: the key id, the Razorpay order id, the amount and currency of the answer, the shop's name, "Order PK2612-00042" as the description, `secondsLeft` as `timeout`, and no shopper's details (below).
- **Paid:** Razorpay's window gives the page its signed result, and the page opens the confirmation page, which says "When your payment is through, we send you an email."
  Checking the result is #139.
- **Closed:** the page says "You closed the payment window. Your order waits for its payment until 10:40 am." and offers "Pay ₹29,999" again, which opens the window once more for the same Razorpay order.
  That is no new attempt: the shopper goes on with the same one.
  "See your order" leads to its page.
- **The time is over** (`payBefore` passed while the page was open): the page says so, and offers no button.
- **Razorpay cannot be reached** (503 `payment_unavailable`): "We could not reach our payment partner just now. Your order is saved, and nothing was charged." with "Try again", which sends a new key, because that attempt is closed.
- **Any other failure:** what `explain` says, the reference, and "Try again" with the same key, because the attempt may exist.
- **A refusal** (`order_not_awaiting_payment`, `payment_too_late`, `payment_attempts_used_up`): what `explain` says, and "See your order".
- **Razorpay's script does not load:** "We could not load the payment window." with "Try again", which loads it again.
- The focus goes to the heading of whatever takes the place of the window, so a screen reader reads it.

The page is built for every visit, kept out of search engines like every page under `/orders`, and works out no amount: every number on it is the API's.

### Razorpay's script only on the pay page

`web/src/proxy.ts` adds Razorpay to the policy of `/orders/<number>/pay` alone, and to no other page.

| Directive | Razorpay | The stand-in |
|---|---|---|
| `script-src` | `https://checkout.razorpay.com https://cdn.razorpay.com` | its address, such as `https://localhost:8444` |
| `frame-src` | `https://api.razorpay.com https://checkout.razorpay.com` | its address |
| `connect-src` | `'self' https://api.razorpay.com https://lumberjack.razorpay.com` | `'self'` |
| `img-src` | `https://cdn.razorpay.com` besides the shop's own | the shop's own |

Razorpay's documentation names no list for a policy.
The hosts above are those that a page with Razorpay's window loads from (seen on 2026-12-23, [urlscan](https://urlscan.io/result/01a0d917-c0b7-72be-9fcb-c979bc8d9d42)).
Staging tries them with Razorpay's real test keys (E18-08), and a host that the browser's console reports as stopped joins there.

### The shopper's copy of their data

Payment attempts belong to a shopper's orders, so they join the copy of #166 as the part `payments`: each attempt with its order's number, its number, amount, status and time.
`PaymentDataApi.paymentsOf(orders)` gives them, for the ids of the shopper's orders that `OrderDataApi.ordersOf` gave.
Razorpay joins `sharedWith`: it gets the amount and the order's number from the shop, and whatever the shopper types into its window from the shopper.

## Edge cases

- **Two tabs open the pay page of one order:** two keys, two attempts, two Razorpay orders.
  Either can be paid; a second capture of one order is refunded automatically, as section 8, step 9 of polluxkart-commerce plans (#144 handles captures that come late).
- **A double click:** the page sends nothing while a request is on its way, and a repeat of its key answers with the same attempt.
- **A lost answer, then "Try again":** the same key, so the same attempt and Razorpay order.
- **The order is cancelled while its window is open** (E13-05): a payment then arrives for a cancelled order, which #144 handles.
- **An admin changes a price after the order:** nothing changes here, because the order's total never changes (#133).
- **A body with an amount:** not read; the Razorpay order holds the stored total.
- **Somebody else's order number:** 404, byte for byte as for a number that no order has, and nothing written.
- **The order's time is over, but the order still waits** (E13-05 cancels it later): 409 `payment_too_late`, so nobody pays for stock that the sweeper may give back.
- **The page stays open past `payBefore`:** Razorpay's window closes itself (`timeout`), and the page's own clock offers no button afterwards.

## Questions on the ticket, and how they were settled

The ticket asked the owner four questions.
One touches the law, so it was asked on #138 on 2026-12-23, and the option that shares nothing more is built until the owner answers.
Nobody waits for it.
The other three are delegated choices ([decisions.md](../../platform/decisions.md), "Creating a payment (2026-12-23)").

1. **The name, logo and description in Razorpay's window:** the name of the shop from the one constant that link previews already use, `PREVIEW.siteName` in `web/src/lib/preview.ts`, until #352 gives it a setting; no logo until #354; "Order PK2612-00042" as the description. Delegated.
2. **Filling in the shopper's name, email and phone in Razorpay's window:** not done, so Razorpay gets from the shop only the amount and the order's number. Asked.
3. **What a shopper sees when Razorpay cannot be reached:** "We could not reach our payment partner just now. Your order is saved, and nothing was charged.", with "Try again". Delegated.
4. **Whether the window closes itself before the stock hold ends:** yes, 25 minutes after the order was placed, 5 minutes before the hold ends, and a new payment needs at least 2 minutes left. Delegated.

Settled while building it, also delegated:

5. **Razorpay's window on a page of its own,** `/orders/<number>/pay`, not on `/checkout`.
   One page holds Razorpay's script, and the order's pages (#136, #141) can lead to it to pay later, without a script of their own.
   Opening it on `/checkout` would leave a shopper who closed it with nowhere to pay, because the checkout's cart is empty after the order.
6. **At most 10 attempts for one order,** so that nobody can make the shop ask Razorpay without end.
   #141 asks the owner how often a shopper may try again, and may change it.
7. **Opening the window again after it was closed uses the same attempt,** with no request: a new attempt is #141's.

## What later tickets must do

- **#139 (checking a payment):** call `POST /api/v1/orders/{number}/payments/verify` from the `handler` of the pay page before it opens the confirmation page, and take the order id for the signature from `payment.payments.razorpay_order_id`, never from the browser.
  Add `CAPTURED` and the other statuses to `payments_status_known` and to the trigger.
- **#140 (Razorpay's messages):** add `POLLUXKART_RAZORPAY_WEBHOOK_SECRET` to the settings record, with the same checks.
- **#141 (trying again):** "Pay now" on the confirmation page and the order's page lead to `/orders/<number>/pay`; the endpoint already numbers attempts and refuses after 10.
- **#142 (payments that run out):** `payBefore` is 25 minutes after `placed_at`; the job cancels after the hold of 30.
- **#145 (refunds):** a refund belongs to a `payments` row.
- **#352 (the shop's name):** take `PREVIEW.siteName` of `web/src/lib/preview.ts`, which the window uses too, from its setting.
- **E18-08 (staging):** try the policy of the pay page with Razorpay's real test keys, and look at the console.
- **#170 (the privacy notice):** list Razorpay with what it gets, as `sharedWith` does.

## What is cut

- **Checking the payment** (#139), **Razorpay's messages** (#140), **trying again with a new attempt** (#141), **payments that run out** (#142), **refunds** (#145).
- **Filling in the shopper's details in the window**, until the owner answers.
- **A logo in the window** (#354).
- **Live keys** (E19-02) and **test keys of the owner's account** (E18-08): everything runs against the stand-in.

## Open questions for the owner

Asked on #138 on 2026-12-23, and nobody waits:

1. Should Razorpay's window fill in the shopper's name, email and phone? That shares them with Razorpay, which the privacy notice must then list (built: not filled in).
</content>
</invoke>
