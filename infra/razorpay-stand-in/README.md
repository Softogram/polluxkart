# A stand-in for Razorpay

Parent: [docs/](../../docs/README.md)

A small fake Razorpay for the local shop and for tests.
It answers the shop's code exactly as Razorpay's API would, so that code runs unchanged with only its address pointed here.
It needs no Razorpay account, no money and no secret, and it never talks to the real Razorpay.
Built in #78. The design is [issue-78-razorpay-stub.md](../../docs/design/low-level/issue-78-razorpay-stub.md).

## Words used here

- **Razorpay:** the payment company the shop uses (owner decision, 2026-09-13).
- **Stand-in:** a small program that plays an outside service for tests, so they need no real account.
- **Order (Razorpay's):** what the shop's server creates at Razorpay before a shopper pays: an amount, and an id that the payment window needs.
  It is not the shop's own order.
- **Payment:** one try of a shopper to pay for a Razorpay order. An order can have several.
- **Capture:** the moment a payment's money really moves to the shop. Before it, a payment is only "authorized".
- **Refund:** money sent back to the shopper for a captured payment, all of it or a part.
- **Checkout:** Razorpay's payment window, which a script of Razorpay's opens over the shop's page.
- **Webhook:** a message that Razorpay sends to the shop's server by itself when something happens, such as "payment captured".
- **Signature (HMAC):** a code worked out from a message and a secret with HMAC-SHA256.
  Only somebody who knows the secret can make it, so a message with the right code really comes from Razorpay.
- **Key id, key secret:** Razorpay's user name and password for the shop's server. The key id is not secret, the browser gets it.
- **Webhook secret:** a second secret, only for signing webhooks.
- **Idempotency key:** a name that a request carries, so that sending it twice does it once.
- **Fault:** a failure that a test asks for, such as a server error or an answer that never comes.

## Where it runs

| Where | Its address | How it starts |
|---|---|---|
| The local shop, `make up` | http://localhost:8070 on your computer, https://localhost:8444 for browsers, `http://razorpay:8070` inside Docker | `infra/compose/compose.yml` |
| The API's tests | `RazorpayStandIn.address()` | `RazorpayStandIn` in `api/app/src/test/java/com/polluxkart/payment/`, with Testcontainers |
| Browser tests | `POLLUXKART_RAZORPAY` for the API, `POLLUXKART_RAZORPAY_HTTPS` for the browser | the stack of `make ci-e2e`, or `make up` |
| By hand | http://localhost:8070 | `node infra/razorpay-stand-in/stand-in.mjs` |

It is one program for Node, with nothing to install, on the image `node:26-slim` that the website is built on.
So it adds nothing to Docker's disk.
It keeps everything in memory, and forgets everything when it stops.

**Browsers get it over HTTPS,** at https://localhost:8444, through the local shop's Caddy, as they get Razorpay's script and window over HTTPS.
Safari's engine loads no script over plain HTTP into a page that came over HTTPS, and the shop's pages do (#78's browser test saw it).
The certificate is the one that Caddy makes for the shop itself.

## Its keys

| Setting | Value in the local shop and the tests |
|---|---|
| `RAZORPAY_KEY_ID` | `rzp_test_StandInOnly000` |
| `RAZORPAY_KEY_SECRET` | `only-for-the-stand-in-of-razorpay` |
| `RAZORPAY_WEBHOOK_SECRET` | `only-for-the-stand-in-webhooks` |
| `RAZORPAY_WEBHOOK_ADDRESS` | where its webhooks go; in the local shop the API's `/api/v1/webhooks/razorpay` |
| `RAZORPAY_WEBHOOKS` | `auto` sends each event at once, `held` only when a test says so |
| `PORT` | 8070 |

They are made up, and plainly so.
The key id begins with `rzp_test_`, Razorpay's sign of a test key, so a live configuration refuses it.
The stand-in itself never starts with a key id that does not begin with `rzp_test_`, and refuses a request that comes with a live key.
**Never put a real Razorpay key here, test or live: the repository is public.**

## What it answers of Razorpay's API

The shop's server calls these with the key id and key secret as user and password (HTTP Basic), as it calls Razorpay.

| Request | What it does |
|---|---|
| `POST /v1/orders` | Creates an order of at least ₹1, in rupees only |
| `GET /v1/orders?receipt=...` | The orders with that receipt, such as the shop's attempt id: of one receipt only, unlike Razorpay's, which lists all orders without one |
| `GET /v1/orders/{id}` | The order, with what was paid and how many payments were tried |
| `GET /v1/orders/{id}/payments` | Every payment of the order |
| `GET /v1/payments/{id}` | One payment |
| `POST /v1/payments/{id}/capture` | Captures an authorized payment, for exactly its amount |
| `POST /v1/payments/{id}/refund` | Refunds all of a captured payment or a part, once per `X-Refund-Idempotency` key |
| `GET /v1/payments/{id}/refunds`, `GET /v1/payments/{id}/refunds/{refund}`, `GET /v1/refunds/{refund}` | Refunds |
| `GET /v1/checkout.js` | The stand-in for Razorpay's Checkout script, see "The window" |

What it imitates, from Razorpay's documentation:

- The fields of an order, a payment, a refund, an event and an error, in Razorpay's order, with Razorpay's statuses.
- Ids as Razorpay writes them: `order_`, `pay_`, `rfnd_`, `evt_` and 14 letters or digits.
- Notes without any as an empty list `[]`, and others as an object.
- JSON as Razorpay's servers write it: no spaces, and `/` and every character outside ASCII escaped (`\/`, `\u20b9`).
- Refusals with status 400 and Razorpay's error body (`code`, `description`, `source`, `step`, `reason`, `metadata`, and `field` where one is wrong), 401 for a wrong key, 404 for an unknown address.
  A field that Razorpay does not know is refused too.
- A payment goes from `created` to `authorized` to `captured`, or to `failed`, and a failed one can still succeed late, as Razorpay warns.
- A refund begins `processed`, or `pending` when a test asks, and a pending one ends `processed` or `failed`.
- A second refund of one payment with a `receipt` that one of its refunds has is refused with 400, unless its `X-Refund-Idempotency` key and body are those of that refund, which gives that refund back.

What it does not imitate:

- **The descriptions of errors are our own words.** Razorpay's own may differ, so code reads `code`, `reason` and `field`, never `description`.
- Whether Razorpay refuses the `receipt` of an order used twice. The shop sends a new one with every order.
- How long Razorpay keeps a refund's idempotency key: here, as long as the stand-in runs.
- Payment links, subscriptions, EMI, international payments, other currencies than rupees, and requests that are not JSON.
- Real fees: a captured payment has a made-up fee of 2% and 18% GST on it.
- Razorpay's 24 hours of trying again (see "Webhooks").

## What tests can make it do

The controls live under `/_stub/`, need no key, and answer plain JSON.

| Request | Body | What it does |
|---|---|---|
| `POST /_stub/orders/{order}/payments` | `outcome`, `method`, `reason`, `amount`, `currency`, `signature`, `description` | A shopper pays in the window. Gives the `payment`, and what the window gives the page: `checkout` (the signed result) or `error` |
| `POST /_stub/payments/{payment}/settle` | `outcome`, `reason` | A payment that waited moves on: approved late, failed, or captured after it had failed. `refunded` gives back an authorized payment that nobody captured, as Razorpay's auto-refund does (#143) |
| `PUT /_stub/payments/{payment}/refunds-begin` | `status`: `processed` or `pending` | How this payment's next refunds begin |
| `POST /_stub/refunds/{refund}/settle` | `status`: `processed` or `failed` | A pending refund ends |
| `GET /_stub/refunds?payment_id=` | | Every refund it made, with the idempotency key it came with |
| `GET /_stub/events?payment_id=` or `?order_id=` | | Every webhook event, oldest first, with its exact `body`, its `signature` and its `deliveries` |
| `POST /_stub/events/{event}/send` | `times` (1 to 50), `at_once`, `delay_ms`, `signature`: `right` or `wrong` | Sends one event now, as often as asked, one after the other or at the same moment |
| `PUT /_stub/orders/{order}/webhooks` | `webhooks`: `auto` or `held` | Whether this order's events go by themselves |
| `POST /_stub/faults` | `method`, `path`, `status`, `delay_ms`, `drop`, `times` | The next `times` requests to that path fail with `status` (429, 500, 502, 503 or 504), wait at least `delay_ms` first, or lose their connection (`drop`). A request is read whole before it waits, so one that waits longer than the shop does is still carried out, as when Razorpay made a refund whose answer never came. `*` in the path stands for one part, such as `/v1/payments/*/refund` |
| `DELETE /_stub/faults` | | Forgets every fault |
| `GET /_stub/health` | | `UP`, its key id, and whether webhooks go by themselves |

The choices of a payment:

- `outcome`: `captured` (the default), `authorized`, `failed`, or `pending` (waiting for the shopper, as a UPI payment does until the shopper approves it in their app).
- `method`: `upi` (the default), `card`, `netbanking` or `wallet`. The answer of the owner on #78 only says which ones the shop switches on.
- `reason` of a failure: `declined` (the default), `insufficient_funds`, `cancelled`, or `timed_out` (the default when a waiting payment is settled as failed).
- `amount` and `currency`: a payment that is not the order's, which the shop must notice. The signature is still right, because it covers the ids only.
- `signature: "wrong"`: a forged result.

A fault for an address without an id, such as `POST /v1/orders`, hits whichever test asks next.
The API's tests run one after the other, so that is safe there; a test that sets one removes it afterwards.

## Webhooks

Every change that Razorpay reports becomes an event, as Razorpay sends it:

| Change | Events |
|---|---|
| Captured at once | `payment.authorized`, `payment.captured`, `order.paid` |
| Authorized only | `payment.authorized` |
| Captured later | `payment.captured`, `order.paid` |
| Failed | `payment.failed` |
| A refund | `refund.created`, and `refund.processed` or later `refund.failed` |

Each is signed over its exact bytes with the webhook secret, in the header `X-Razorpay-Signature`, and carries its id in `X-Razorpay-Event-Id`.
An event keeps what was true when it happened, so a `payment.authorized` sent after the capture still says "authorized".

- **`auto`** (the local shop): it sends each event once at once, in order, and waits 5 seconds for an answer of 2xx.
  When the shop does not give one, it tries again after 1, 2, 4, 8 and 16 seconds.
  Razorpay tries for 24 hours, so a test can see in half a minute what takes Razorpay a day.
- **`held`** (the API's tests): nothing is sent by itself.
  A test reads the event with `GET /_stub/events` and posts `body` and `signature` to the shop itself, as often and in the order it wants, also ten at the same moment.
  The shop under test runs in the test's own program, which a container cannot reach.

The stand-in has a receiver of its own, the sink, for its own tests: `RAZORPAY_WEBHOOK_ADDRESS=http://127.0.0.1:8070/_stub/sink`.
`GET /_stub/sink?event_id=` lists what arrived, `PUT /_stub/sink` with `status` and `delay_ms` says how it answers, `DELETE /_stub/sink` forgets.

## The window

`/v1/checkout.js` defines `Razorpay` as Razorpay's own script does, so a page uses it the same way:

```js
const checkout = new Razorpay({ key, order_id, name, image, handler, modal: { ondismiss } })
checkout.on('payment.failed', (response) => {})
checkout.open()
```

It opens the stand-in's window in a frame over the page, at the stand-in's own address, as Razorpay's is at its own.
The window shows the order's amount as the stand-in knows it, never what the page says, and lets a person or a browser test choose:

- **Pay**, with UPI, card, net banking or a wallet: the window closes, and `handler` gets `razorpay_payment_id`, `razorpay_order_id` and `razorpay_signature`.
- **Let the bank decline it:** `payment.failed` gets `error`, and the window stays open to try again.
- **Leave it waiting for approval:** nothing happens until a test settles the payment.
- **Close**, or the Escape key: `modal.ondismiss`.

**The logo of the shop** (`image`, #378) stands above the amount.
The stand-in reads the option as Razorpay's script does (read in it on 2026-12-25): a picture inside its own address (`data:image/png;base64,...`) and a web address stay as they are, and any other text is taken for an address on the shop's page.
So base64 text without `data:image/png;base64,` before it shows no logo, there and here.
How large Razorpay shows it, and where, the stand-in does not imitate.

A page that loads it needs the stand-in's address in its rules for scripts and frames (#73), as it needs Razorpay's.

Chrome lets only a page from this computer load anything from `localhost`.
A page that a browser test makes up with `page.route` counts as one from the internet, so `razorpay.spec.ts` serves its page from a small server of its own on 127.0.0.1.

## What a later ticket uses

- **#138 (creating a payment):** the adapter's base address is a setting, `RazorpayStandIn.address()` in tests and `http://razorpay:8070` in the local shop, with the three settings above as the API's keys.
  Add a test that a live configuration refuses `rzp_test_StandInOnly000`.
  Java's `HttpClient` sends a GET once more by itself after a dropped connection, so a test of a dropped connection drops two.
- **#139 and #140 (checking a payment and Razorpay's messages, built 2026-12-23):** take the events with `RazorpayStandIn.events`, post them to the shop with the tests' `Messages`, and check the signatures over the raw bytes.
- **#141 to #145:** `pending`, `settle`, `refunds-begin`, the refunds that the stand-in recorded, and the faults.
- **The browser journey of a payment:** `web/e2e/razorpay.spec.ts` shows how a page opens the window and what it gets.

## Sources

Checked on 2026-12-21:

- Webhooks and their signature: https://razorpay.com/docs/webhooks/validate-test/
- Signature examples: the tests of Razorpay's own library for Node.js, https://github.com/razorpay/razorpay-node (`test/utils/razorpay-utils.spec.js`).
  `RazorpayStandInTest` checks them.
- Orders: https://razorpay.com/docs/api/orders/create/
- Payments: https://razorpay.com/docs/api/payments/fetch-with-id/
- Refunds and `X-Refund-Idempotency`: https://razorpay.com/docs/api/refunds/create-normal/
- What webhooks hold: https://razorpay.com/docs/webhooks/payloads/payments/, `/orders/` and `/refunds/`
- Checkout: https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/build-integration/
- The logo (`image`), checked on 2026-12-25: https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/ and Razorpay's script itself, https://checkout.razorpay.com/v1/checkout.js

Before launch, staging tries the real Razorpay in test mode (E18-08), which is where a difference would show.

## Files

| File | What it does |
|---|---|
| [stand-in.mjs](stand-in.mjs) | The server: its settings, its addresses, the faults and the sink |
| [razorpay.mjs](razorpay.mjs) | What Razorpay keeps, and its rules |
| [webhooks.mjs](webhooks.mjs) | Sends the events |
| [checkout.js](checkout.js) | The stand-in for Razorpay's Checkout script |
| [window.html](window.html) | The payment window |

Its tests: `RazorpayStandInTest` and `RazorpayStandInControlsTest` in the API, `web/e2e/razorpay.spec.ts` in real browsers, and `infra/compose/test_stack.py` in the local shop.
