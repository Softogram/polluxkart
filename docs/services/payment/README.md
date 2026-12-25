# payment

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13), confirmed ticket by ticket. Built in slice S6.**
Creating a payment (#138), checking what Razorpay's window reports (#139) and Razorpay's messages to the shop (#140) are built since 2026-12-23, and asking Razorpay what became of an order's money (#142) the reconciliation of payments that hang (#143) and refunds (#145) since 2026-12-24.

## Owns

Razorpay orders and payment attempts, webhook events, refunds, and reconciliation of payments that got stuck.
Schema: `payment`.

## Promises

- The Razorpay order amount always comes from the order's total on the server, never from the browser.
- Calls to Razorpay happen outside any database transaction, with explicit time limits.
- Every payment attempt for an order is its own row, so retries never overwrite history.
  **Built (#138, 2026-12-23)** as `Payments` in `payment.internal`, with the tables `payment.payables` and `payment.payments`, and the adapter `RazorpayGateway`.
  An attempt is written first, Razorpay's order is asked for once with no transaction open, and the answer or the reason it failed is written after.
  One key gives one attempt, and an order has at most 10: [../../design/low-level/issue-138-create-razorpay-payment.md](../../design/low-level/issue-138-create-razorpay-payment.md).
- **Verification** checks the HMAC signature of the order and payment ids in constant time, then fetches the payment from Razorpay and confirms its Razorpay order, amount, currency (INR) and captured status before telling the order service.
  **Built (#139, 2026-12-23)** as `Payments.verify` and `Captures` in `payment.internal`: an attempt becomes `CAPTURED` once, together with the event `PaymentCaptured`, and everything that does not fit is kept on its row: [../../design/low-level/issue-139-verify-payment.md](../../design/low-level/issue-139-verify-payment.md).
- **Webhooks** check the signature over the exact raw bytes received, store the event with its provider event id (unique), and do nothing on a repeat.
  **Built (#140, 2026-12-23)** as `RazorpayMessages` in `payment.internal`, with the table `payment.payment_events` and the setting `POLLUXKART_RAZORPAY_WEBHOOK_SECRET`.
  A message is kept once under its event id and under the hash of its bytes, and answered at once; the listener `payment.settle_razorpay_event` asks Razorpay for its payment afterwards: [../../design/low-level/issue-140-razorpay-webhooks.md](../../design/low-level/issue-140-razorpay-webhooks.md).
- Whichever arrives first, the browser's verification or the webhook, the order ends in the same state.
  **Built (#140):** both bring Razorpay's answer about the payment to `Captures.settle`.
- A reconciliation job asks Razorpay about attempts stuck for more than 30 minutes and publishes what it finds.
  **Built (#142 and #143, 2026-12-24).** #142: `PaymentApi.moneyOf(order)` asks Razorpay for every payment of each attempt's Razorpay order, writes what it hears through `Captures.settle`, and answers `TAKEN`, `ON_ITS_WAY`, `UNKNOWN` or `NONE`.
  Order's job `payment_expiry` asks it once an online order's stock hold has ended: [../../design/low-level/issue-142-payment-expiry-job.md](../../design/low-level/issue-142-payment-expiry-job.md).
  #143: the job `payment_reconciliation`, every 5 minutes, watches each attempt that is not captured from an hour after it began until Razorpay can no longer capture its money by itself, 4 days after its newest payment, also when its order no longer waits.
  It writes what it hears in the same way, so a capture that nobody reported publishes `PaymentCaptured`, and it logs `payments_stuck` with a count for the alarm.
  Money that Razorpay still calls authorized after that is given up, in the table `payment.attempt_checks`, and `moneyOf` no longer counts it; a capture always wins.
  It never captures and never refunds: [../../design/low-level/issue-143-payment-reconciliation.md](../../design/low-level/issue-143-payment-reconciliation.md).
- A capture that arrives after the order was cancelled re-reserves stock if possible, otherwise refunds automatically.
  **Built (#144, 2026-12-25)** in the order service, which asks payment for the refund of #145 with `PAID_LATE` or `PAID_TWICE`: [../../design/low-level/issue-144-late-payment-capture.md](../../design/low-level/issue-144-late-payment-capture.md).
- Before creating a refund, existing refunds for the payment are checked, so a retried request never refunds twice.
  **Built (#145, 2026-12-24)** as `Refunds` and `RazorpayRefunds` in `payment.internal`, with the table `payment.refunds`.
  A refund names one captured attempt, and its row is written first under the attempt's lock, never past what is left of the attempt's amount; the trigger `refunds_within_the_capture` checks that again.
  Only the request that wrote it asks Razorpay, with no transaction open, and the refund's id is both Razorpay's receipt and its idempotency key.
  A refund whose answer never came is looked for among the payment's refunds by its receipt before it is asked for again, by the job `refund_reconciliation` every 5 minutes, which also follows a pending refund until it ends and logs `refunds_waiting` after 2 days.
  `refund.processed` and `refund.failed` are kept as every message, and settled by asking Razorpay for the refund: [../../design/low-level/issue-145-refunds.md](../../design/low-level/issue-145-refunds.md).
- Missing Razorpay configuration stops the application from starting; checks are never skipped.
  **Built (#138)** as `RazorpaySettings`, from `POLLUXKART_RAZORPAY_MODE`, `_ADDRESS`, `_KEY_ID`, `_KEY_SECRET`, `_CONNECT_WITHIN` and `_ANSWER_WITHIN`: a live shop refuses a test key and any address but Razorpay's own, and the secret prints as `[secret]`.
- Keys live only in a local `.env` for development and in AWS SSM Parameter Store on servers.

## Interface (planned)

`PaymentApi`, called only by order: create a payment attempt for an order and amount; verify a checkout result; fetch the latest status for an order (asking Razorpay when needed); refund with an idempotency key.
Built (#138): `PaymentApi.start`, which creates the attempt, and `PaymentDataApi.paymentsOf`, which gives a shopper's attempts to the copy of their data and an order's attempts to its page in admin (#139).
Built (#139): `PaymentApi.verify`, which checks a payment that Razorpay's window reported.
Built (#140): `PaymentDataApi.messagesOf`, which gives Razorpay's messages about a shopper's attempts to the copy of their data.
Built (#145): `PaymentApi.taken(order)`, the order's captured attempts with their amounts, and `PaymentApi.refund(RefundPayment)`, which answers `ASKED` with the refund as it stands, or `NOT_CAPTURED`, `TOO_MUCH` or `KEY_USED`; and `PaymentDataApi.refundsOf`, which gives an order's refunds to its page in admin and a shopper's to the copy of their data.
payment never calls order; it publishes events that order listens to.

## Endpoints (planned)

`POST /api/v1/webhooks/razorpay` (signature-verified, CSRF-exempt), built in #140.
It answers 200 with no body for a message that Razorpay signed, also a repeat, and 400 `webhook_signature_invalid` for anything else.
The shopper-facing payment endpoints belong to order, which checks ownership and status before calling payment.
Admin: payment and refund details under `/api/v1/admin/payments/**`.

## On your own computer and in tests

A stand-in for Razorpay answers in Razorpay's own words, takes no money and needs no account ([infra/razorpay-stand-in/](../../../infra/razorpay-stand-in/README.md), built in #78).
The adapter of #138 runs against it unchanged, with only its address and its made-up test keys.
The API's tests start it with `RazorpayStandIn`, the local shop with `make up`.
It can also do what Razorpay does rarely: answer late, fail, send one message ten times, or two in the other order.

## Events

Publishes `PaymentCaptured` (built, #139), `PaymentFailed`, `RefundRequested` and `RefundProcessed` (built, #145).
Order writes each refund that it hears of into `orders.refunds_heard`, and works out `REFUND_PENDING` and `REFUNDED` from that table; a refund that failed or was refused publishes nothing, and its order stays `REFUND_PENDING` for a person.
A payment that does not fit its order has no event: it stands on the attempt, on the order's page in admin, and in the error line `payment_mismatch`.

## Refuses

- A verification whose signature fails or whose fetched amount differs from the order total; the mismatch is flagged for an admin, and the order is not confirmed.
- A webhook with an invalid signature (built, #140): nothing of it is kept, and the line `webhook_signature_failed` is written.
- Creating a payment for someone else's order, or for an order not awaiting payment.
- Creating a payment while an attempt of the order is authorized, captured or does not fit (built, #139): the shopper's money may be on its way.

## See also (do not follow recursively)

- [../../design/high-level/order-lifecycle.md](../../design/high-level/order-lifecycle.md) - payment status and order status together
- [../../design/low-level/issue-78-razorpay-stub.md](../../design/low-level/issue-78-razorpay-stub.md) - the stand-in for Razorpay
- [../../design/low-level/issue-138-create-razorpay-payment.md](../../design/low-level/issue-138-create-razorpay-payment.md) - creating a payment
- [../../design/low-level/issue-139-verify-payment.md](../../design/low-level/issue-139-verify-payment.md) - checking a payment
- [../../design/low-level/issue-140-razorpay-webhooks.md](../../design/low-level/issue-140-razorpay-webhooks.md) - Razorpay's messages
- [../../design/low-level/issue-143-payment-reconciliation.md](../../design/low-level/issue-143-payment-reconciliation.md) - payments that hang
