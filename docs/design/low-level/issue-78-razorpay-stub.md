# E05-02 The stand-in for Razorpay

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `infra/razorpay-stand-in/`.**
Which ways to pay the shop offers at launch waits for the owner on #78; the stand-in plays all four, so the answer changes no code.
Ticket: #78 (E05-02), part of epic #15.
Test plan: [../test/issue-78-razorpay-stub.md](../test/issue-78-razorpay-stub.md)
How tests use it: [infra/razorpay-stand-in/README.md](../../../infra/razorpay-stand-in/README.md)

## Words used below

- **Razorpay:** the payment company the shop uses.
- **Stand-in (or stub):** a small program that plays an outside service, so tests and local work need no real account.
- **Adapter:** the one class in the payment service that talks to Razorpay (built in #138).
- **Razorpay order:** what the shop's server creates at Razorpay before a shopper pays. Not the shop's own order.
- **Capture:** the moment a payment's money really moves. Before it, a payment is only authorized.
- **Webhook:** a message that Razorpay sends to the shop's server by itself, such as "payment captured".
- **HMAC-SHA256:** a way to work out a code from a message and a secret.
  Only somebody with the secret can make the right code, so it proves where a message came from.
  Razorpay calls the code a signature.
- **Checkout:** Razorpay's payment window, opened over the shop's page by a script of Razorpay's.
- **Idempotency key:** a name that a request carries, so that sending it twice does it once.
- **Testcontainers:** a library with which a Java test starts a container and removes it afterwards.
- **Playwright:** the program that runs the browser tests in Chrome, Safari's engine and on phones.

## What was already decided before this document

- **Payments use Razorpay, with a new merchant account whose keys stay on this laptop and in a secrets store on servers** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md), "Payments: Razorpay").
- **The checks run on this laptop only** (owner decision, 2026-12-20), so every payment test must run with no Razorpay account and no secret.
- **A stand-in that speaks Razorpay's own protocol, so the real adapter runs everywhere with only its address changed** (proposed, 2026-09-13, skill `polluxkart-third-party-integration`, Rules 7 and 8).
- **Webhooks are checked over the raw bytes, stored by their event id, and both orders of arrival end the same** (proposed, 2026-09-13, skill `polluxkart-testing`, "Payment webhooks"), which the stand-in must be able to cause.

## Why

The first version checked the signature of Razorpay's messages over a copy of the JSON that its program had written again, not over the bytes that arrived, so real messages failed, and when the secret was missing it skipped the check altogether ([legacy audit](../../legacy/audit-2026-09.md), section 1.6).
Nobody noticed, because nothing could send it a real message in a test.

Payment code is where a bug costs money.
So every payment test of the new shop needs something that answers exactly as Razorpay does, signs as Razorpay signs, and can also do what Razorpay does rarely: answer twice, out of order, late, wrongly or not at all.

## The change

### Where it lives, and in what language

In `infra/razorpay-stand-in/`, as five small files: the server, Razorpay's rules, the sending of webhooks, the Checkout script and its window.

**It is written for Node, with nothing to install,** for three reasons:

1. **Docker's disk is nearly full** (2.3 GB free during the full check of #130).
   The stand-in runs on `node:26-slim`, the image the website is built on, which every machine that builds the shop has already.
   It adds no image at all, and its own files are about 40 KB.
2. **One stand-in serves all three kinds of tests:** the local shop runs it in `compose.yml`, the API's tests start the same files in a container with Testcontainers (`RazorpayStandIn`), and the browser tests use the one of the stack.
   A stand-in inside the Java tests could not serve the browser, and a second one would drift from the first.
3. **Node has everything it needs built in:** a web server, JSON and HMAC.
   Java's own library has no JSON, and Python would need an image that the stack does not pull.

The Mailpit inbox, the mock Google sign-in and the folder for pictures are the shop's other stand-ins ([infra/compose/README.md](../../../infra/compose/README.md)).

### What it answers

Razorpay's addresses that the payment design needs: create and fetch an order and its payments, fetch and capture a payment, and create and fetch refunds, with the key id and key secret as user and password.
Their fields, statuses, ids, empty notes, error bodies and refusals follow Razorpay's documentation, checked on 2026-12-21 and listed under "Sources" in its README.
Its JSON is written as Razorpay's servers write it, with `/` and non-ASCII characters escaped, so a program that reads a webhook and writes it again gets other bytes, and only a check over the bytes received passes.
That is exactly the mistake of the first version.

Refunds honour the header `X-Refund-Idempotency`, which Razorpay documents: the same key and body give back the same refund, another body with the same key is refused with 409.
The skill `polluxkart-third-party-integration` had left that open ("confirmed when S6 is built"); this ticket found it in the documentation and the skill says so now.

### What a test can make it do

Under `/_stub/`, without a key:

- **A shopper pays** with UPI, card, net banking or a wallet, and the payment is captured, only authorized, declined (four reasons) or left waiting, as a UPI payment waits for the shopper's approval.
  It gives back what the window gives the page: the signed result, or the error.
- **A payment for another amount or currency,** or a result with a forged signature.
- **A waiting or failed payment moves on later,** including a capture after a failure, which Razorpay warns can happen.
- **A refund that waits,** and then ends processed or failed.
- **Every event, with its exact bytes and signature,** to send to the shop: once, ten times at the same moment, in any order, after a delay, or wrongly signed.
- **Faults:** the next requests to an address answer 429, 500, 502, 503 or 504, answer late, or lose their connection.
- **What it recorded:** its refunds with their idempotency keys, its events and their deliveries.

### Webhooks

Each change that Razorpay reports becomes an event with Razorpay's name, payload and signature in `X-Razorpay-Signature`, and its id in `X-Razorpay-Event-Id`.
An event keeps what was true when it happened.

- In the local shop they go by themselves to the API's `/api/v1/webhooks/razorpay`, one after the other, and those that get no 2xx within 5 seconds are tried again after 1, 2, 4, 8 and 16 seconds.
  Razorpay tries for 24 hours; half a minute lets a test see it.
- In the API's tests they are held, and a test posts them to the shop itself, because the shop under test runs inside the test's own program, which a container cannot reach without one more image.
  That is also what the tests need most: ten copies of one message at the same moment, and two messages in either order.

### The window

`/v1/checkout.js` defines `Razorpay` with the options, `on('payment.failed')`, `open()` and `close()` of Razorpay's own script, so the checkout page of #138 uses it unchanged.
It opens the stand-in's window in a frame at the stand-in's own address, as Razorpay's is at its own, and talks to the page only through messages from that address.
The window shows the order's amount as the stand-in knows it, and the page cannot change it.
Since #378 it also shows the shop's logo, read from the option `image` as Razorpay's script reads it.
A person or a browser test chooses: pay, let the bank decline, leave it waiting, or close.

Browsers get the script and the window over HTTPS, through the local shop's Caddy on port 8444, as they get Razorpay's.
The browser test found why: Safari's engine loads no plain-HTTP script into a page that came over HTTPS, and the shop's pages do.
It found a second limit too: Chrome lets only a page from this computer load anything from `localhost`, and a page that Playwright makes up counts as one from the internet.
So the browser test serves its own page from a small server on 127.0.0.1.

### Keys

The stand-in's key id is `rzp_test_StandInOnly000`, its secrets say what they are, and all three stand in `compose.yml`, the README and the tests, because they open nothing.
A live configuration refuses the key id, because Razorpay's live keys begin with `rzp_live_`.
The stand-in refuses to start with a key id that does not begin with `rzp_test_`, and refuses a request with a live key, so nobody can believe that something worked with live keys when it only worked here.

## Delegated choices

Recorded in [decisions.md](../../platform/decisions.md), "The stand-in for Razorpay".

- **It imitates every failure that the docs name, and more:** a dismissed window with a retry, a capture after the order expired, another amount or currency, messages twice or out of order, a declined payment for four reasons, a UPI payment left waiting, a refund that waits or fails, a forged signature, server errors, slow answers and lost connections.
  Also possible: only those the docs name. More costs nothing at launch, and each test picks the one it needs.
- **All four ways to pay, chosen by each test,** until the owner answers which ones the shop offers.
- **Node, on the website's image, in its own folder,** for the reasons above.
  Also possible: a Java stand-in inside the API's tests, which the browser could not use.
- **Only rupees, at least ₹1, JSON only,** as the shop's own account will be.
- **The descriptions of errors are the stand-in's own words,** because Razorpay's are not all documented.
  Code reads codes and reasons, never descriptions.
- **The webhooks of the local shop try again for half a minute, not 24 hours.**

## What later tickets must do

- **#138:** point the adapter's base address at the stand-in, `http://razorpay:8070` in `compose.yml` with the three keys there, and `RazorpayStandIn.address()` in tests.
  Test that a live configuration refuses the stand-in's key id.
  Add the stand-in's address to the rules for scripts and frames of `/checkout` only (#73).
  Java's `HttpClient` sends a GET once more by itself after a dropped connection: a test of a lost connection drops two.
- **#139, #140:** take events with `RazorpayStandIn.events` and post them to the shop as they are; check the signature over the bytes; send ten at once and both orders.
- **#141 to #145:** use `pending` and `settle`, `refunds-begin`, the recorded refunds, and the faults.
- **E18-08 (staging):** try the real Razorpay in test mode, which is where a difference from the stand-in would show.

## What is cut

- The payment service and its adapter (#138 to #145).
- Real Razorpay test mode, on staging (E18-08).
- Cash on delivery, which needs no gateway (#134).
- Payment links, subscriptions, EMI, international payments, and Razorpay's routes for settlements and disputes.

## Open questions for the owner

1. **Which ways to pay at launch** (asked on #78 on 2026-12-21): UPI, cards, net banking, wallets?
   Recommended: UPI, cards and net banking, with wallets off.
   The answer is a setting in the owner's Razorpay account, not code.
