# E13-02 Checking the payment that Razorpay's window reports

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23).**
Ticket: #139 (E13-02).
Test plan: [../test/issue-139-verify-payment.md](../test/issue-139-verify-payment.md)

## Words used below

- **Razorpay's window:** the payment window that Razorpay's script opens over our page. The shopper types card or UPI details there, and the shop never sees them.
- **Attempt:** one try to pay one order, a row of `payment.payments` with at most one Razorpay order (#138).
- **HMAC-SHA256:** a code made from a message and a secret. Only somebody with the secret can make it, so it proves who wrote the message.
- **Signature:** the HMAC-SHA256 that Razorpay's window hands to our page together with the payment's id.
- **Constant time:** a comparison that takes as long for a nearly right signature as for a wrong one, so that nobody can guess it letter by letter with a stopwatch.
- **Authorized:** the bank has set the money aside for the shop, and it is not the shop's yet.
- **Captured:** the money is taken. Only this counts as paid.
- **Reservation:** the units of stock that the order holds. Committed, they stay held until the parcel leaves.
- **Listener:** code that runs after an event is saved, and again until it succeeds.

## The problem

After #138 a shopper can pay, and the shop does nothing with it: the order goes on waiting.
What the window tells our page comes through the shopper's browser, which the shopper controls, so it proves nothing by itself.
The first version of the shop skipped the check when its keys were missing, and never compared the amount (audit, section 1.6).

## In short

1. The page sends what the window reported to `POST /api/v1/orders/{number}/payments/verify`.
2. The order service checks that the order is the shopper's own, and asks the payment service.
3. The payment service checks the signature against the Razorpay order ids that **it stored** for this order.
4. It asks Razorpay for the payment, with no transaction open, and compares the Razorpay order, the amount, the currency and the status.
5. Only a captured payment of exactly the order's total makes the attempt `CAPTURED`, in one transaction with the event `PaymentCaptured`.
6. The order service then keeps the stock and moves the order to `CONFIRMED`, once, whoever tells it and however often.

```mermaid
sequenceDiagram
  participant W as Pay page
  participant O as order
  participant P as payment
  participant R as Razorpay
  participant I as inventory
  W->>O: POST /payments/verify (payment id, signature)
  O->>O: the shopper's own order, or 404
  O->>P: verify(order, payment id, signature)
  P->>P: signature over a stored Razorpay order id
  P->>P: attempt AUTHORIZED (short transaction)
  P->>R: GET /v1/payments/{id}, no transaction open
  R-->>P: order, amount, currency, captured
  P->>P: attempt CAPTURED + PaymentCaptured (one transaction)
  P-->>O: CAPTURED
  O->>I: commit(reservation)
  O->>O: payment status CAPTURED + order CONFIRMED (one transaction)
  O-->>W: 200 PAID
  Note over O: the listener of PaymentCaptured does the last three steps too, so a crash loses nothing
```

## The address

`POST /api/v1/orders/{number}/payments/verify`, for a signed-in shopper, with the CSRF token as every change.

```json
{ "razorpayPaymentId": "pay_IH4NVgf4Dreq1l", "razorpaySignature": "0d4e745a...bc50f" }
```

The payment id is `pay_` and 14 letters or digits, and the signature 64 hexadecimal digits in small letters; anything else is 400 `validation_failed`, before any work.
The window also reports a Razorpay order id.
The page does not send it, because the shop never uses it: Razorpay's documentation says to take the order id from the server.

| What happened | Answer |
|---|---|
| Captured, and the order is confirmed, now or before | 200 `{"state": "PAID"}` |
| The payment is genuine, and Razorpay has not captured it yet | 200 `{"state": "WAITING"}` |
| Another shopper's order, or no such order | 404 `order_not_found`, the two alike |
| The signature fits none of the order's attempts | 400 `payment_not_verified` |
| The payment has another amount, currency or Razorpay order, or was refunded; or it is captured and the order cannot be confirmed | 409 `payment_being_checked` |
| Razorpay gave no answer, was busy or answered something else | 503 `payment_check_unavailable` |

**No `Idempotency-Key` here.**
The convention asks for one on every payment mutation, so that a repeat changes nothing and gets the first answer.
Here the payment's own id already does the first, under a unique rule of the database.
The second would be wrong: an answer `WAITING` must become `PAID` when the same question comes again.
The skill `polluxkart-http-api` says so now.

## The signature

`RazorpaySignature.fits(secret, message, signature)` computes the HMAC-SHA256 of the message, as hexadecimal digits, and compares with `MessageDigest.isEqual`, which takes constant time.
The message is `<Razorpay order id>|<payment id>`, with the id that `payment.payments` keeps.
An order can have up to 10 attempts, such as one in each of two tabs, so the signature is tried against every stored Razorpay order of **this** order.
The one that fits says which attempt was paid.
So a real signature of another order, even of the same shopper, fits nothing.

The secret stays in the adapter: the payment service asks `PaymentGateway.genuine(...)` and never sees it.
A signature that fits nothing changes nothing, asks Razorpay nothing, and is logged as `payment_signature_refused` with the order's id and without the signature.

## What an attempt can be

```mermaid
stateDiagram-v2
  [*] --> CREATING
  CREATING --> CREATED: Razorpay made its order
  CREATING --> NOT_CREATED: it did not
  CREATED --> AUTHORIZED: a genuine signature
  CREATED --> CAPTURED: Razorpay says captured
  AUTHORIZED --> CAPTURED: Razorpay says captured
  CREATED --> MISMATCHED: not what was asked
  AUTHORIZED --> MISMATCHED: not what was asked
  MISMATCHED --> CAPTURED: the right payment came after all
```

- **`AUTHORIZED`** is written as soon as the signature fits, before Razorpay is asked, with the payment's id.
  So the shop remembers that money is on its way also when Razorpay then gives no answer, and #143 knows which payment to ask about.
- **`CAPTURED`** holds the payment's id and the moment.
- **`MISMATCHED`** holds the payment's id, which part was wrong (`ORDER`, `AMOUNT`, `CURRENCY` or `REFUNDED`), and the amount and currency that Razorpay named.
  These stay on the row if the right payment comes after all.

The database refuses every other move, a payment id that two attempts share, a captured attempt without its payment, and any change of what was written before.
The migration adds the columns `razorpay_payment_id`, `captured_at`, `mismatch`, `mismatch_paise`, `mismatch_currency` and `mismatch_at`, and replaces the trigger `payments_end_once` by `payments_only_move_on`.

## One method for the browser and for Razorpay's messages

`Captures.settle(attempt, payment)` takes what Razorpay says about a payment and does the rest.
This ticket calls it with the answer to a request, and #140 with the content of a message.

1. Another Razorpay order, amount or currency than the attempt's, or a refunded payment: `MISMATCHED`, one error line `payment_mismatch`, and never an event.
2. Not captured: nothing changes, and the answer is "not yet".
3. Captured: `UPDATE ... SET status = 'CAPTURED' WHERE id = ? AND status IN ('CREATED', 'AUTHORIZED', 'MISMATCHED')`, and `PaymentCaptured` in the same transaction when a row changed.
   Of ten at once exactly one changes the row, so there is exactly one event.
4. The attempt was captured before by **another** payment: an error line `payment_captured_twice`. The refund is #144's.

## Asking Razorpay

`PaymentGateway.fetchPayment(id)` sends `GET /v1/payments/{id}`, and refuses to run inside a transaction.
It only reads, so it may be repeated: at most twice more, after about 0.2 and 0.4 seconds with a little chance added, and only when the connection failed or Razorpay answered 429 or 5xx.
A request that ran into its time limit is not repeated, because the shopper is waiting.
The id goes into the path only after its form was checked.

## Confirming the order

`PaidOrders.confirm(order, payment, amount)` is called by the request, so that the shopper sees the paid order at once, and by the listener `order.confirm_paid_order` of `PaymentCaptured`, so that a crash between the two loses nothing.

1. Read the order's status, total and reservation. Another amount than the total stops here.
2. While the order waits: `inventory.commit(reservation)`, with no transaction open. **The stock comes first**, so the shop never says "confirmed" for units that went back on the shelf.
3. In one transaction: the payment status `AWAITING` becomes `CAPTURED`, and `OrderStates.move` takes the order from `PENDING_PAYMENT` to `CONFIRMED`, by the shop. The key of the move is the attempt's id, so a repeat, also at the same moment, gets the first move again.
4. `OrderConfirmed` then sends the one email "We have your payment" (#135).

When the stock is gone, or the order was cancelled or already paid by another attempt, the transaction is rolled back, nothing of the order changes, and one error line `captured_payment_without_order` names the order, its status and the attempt.
The money is then known in `payment.payments`, and #144 brings what happens to it.

## No second payment while one is on its way

`PaymentApi.start` answers `BEING_CHECKED` when an attempt of the order is `AUTHORIZED`, `CAPTURED` or `MISMATCHED`, and the shopper gets 409 `payment_being_checked`.
Without it, a shopper who loads the page again after "we could not check your payment" would be asked to pay again.

## What the shopper sees

The window closes itself after a payment, and the page `/orders/<number>/pay` says "Checking your payment" and sends the report.

| Answer | The page |
|---|---|
| `PAID` | opens the order's confirmation page in its place, which now says that the order is confirmed |
| `WAITING`, 503, or no answer at all | asks again by itself after 2, 4 and 8 seconds. Then: "Your payment is still being checked", do not pay again, "Check again" and "See your order" |
| `payment_not_verified` | "We could not confirm this payment", do not pay again if money left the account, "See your order", and no button to pay |
| `payment_being_checked` | "We are checking your payment", do not pay again, "See your order" |
| anything else | its sentence, a reference, "Check again" and "See your order" |

"Check again" sends the same report again.
The time to pay does not end these states: a payment that was made is checked also when the time is over.

## What an admin sees

The page of one order in admin (#147) gets a part "Payments": each attempt with its amount, its state in words, when it started, and Razorpay's ids, with which the owner finds it in Razorpay's dashboard.
A mismatch stands there as a warning with what Razorpay took and what the order costs.
The error lines `payment_mismatch`, `payment_captured_twice` and `captured_payment_without_order` are for the alarm of the observability epic.

## The shopper's copy of their data

Each attempt in the part `payments` gets the id of its payment and when it was captured (#166).

## Edge cases

- **The same report twice, or ten at once:** one captured row, one event, one move, one email, and every answer `PAID`.
- **Two tabs paid two attempts:** both rows are `CAPTURED`, because both took money. The first confirms the order, and the second is logged (#144 refunds it).
- **The shopper closes the page before the report is sent:** nothing arrives here. Razorpay's message (#140) and the check of hanging payments (#143) cover it.
- **The API stops after `CAPTURED` was saved:** the event is saved with it, and the listener confirms the order after the restart.
- **Razorpay's answer names another payment than asked:** an unexpected answer, 503, and nothing changes.
- **An order that was cancelled meanwhile:** the payment is `CAPTURED`, the order stays cancelled, and the page says that we are checking it.

## Questions on the ticket, and how they were settled

The first decides when money counts as taken, so it was asked on #139 on 2026-12-23, and the recommended option is built meanwhile.
The others are delegated choices ([decisions.md](../../platform/decisions.md), "Checking a payment (2026-12-23)").

1. **Should Razorpay capture by itself as soon as the shopper pays?** Asked. Built: yes, and only `captured` counts as paid. It is the default of a Razorpay account, so nothing is sent for it.
2. **Who is told when the amount differs?** A warning on the order in admin, and an error line for the alarm. No email yet.
3. **What the shopper sees while it is checked, and when the check fails:** the table above.
4. **May the shopper pay again straight away after a failed check?** No. A signature that does not fit does not prove that no money left the account.

## What later tickets must do

- **#140 (Razorpay's messages):** find the attempt by the Razorpay order id in the message, and call `Captures.settle`.
  Use `RazorpaySignature.fits` with the webhook secret and the raw bytes.
- **#141 (trying again):** `payment_being_checked` is one more answer of `POST .../payments`.
- **#142 (payments that run out):** ask before cancelling when an attempt is `AUTHORIZED`, `CAPTURED` or `MISMATCHED`.
- **#143 (hanging payments):** ask Razorpay about `AUTHORIZED` attempts by their payment id, and about `CREATED` ones by their Razorpay order.
- **#144 (late and double payments):** begin where `captured_payment_without_order` and `payment_captured_twice` are logged.
- **#145 (refunds):** a refund belongs to a `CAPTURED` attempt and its `razorpay_payment_id`.

## What is cut

- Razorpay's messages (#140), and everything of #141 to #145.
- The event `PaymentAmountMismatch` that the service's page planned: nobody would listen to it, and the row, the page in admin and the error line say the same.
- An email about a mismatch, until somebody asks for it.

## Sources

- Razorpay, [Integrate with the standard checkout](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/): the signature, and taking the order id from the server.
- Razorpay, [Fetch a payment](https://razorpay.com/docs/api/payments/fetch-with-id/): the fields and the statuses.
- Razorpay, [Capture settings](https://razorpay.com/docs/payments/payments/capture-settings/): capturing by itself is the default.
