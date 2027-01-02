# Order lifecycle

Parent: [high-level/](README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13).** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](../../platform/decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it.
The transition table and the one method that makes a move are built (#146, 2026-12-22): [../low-level/issue-146-order-state-machine.md](../low-level/issue-146-order-state-machine.md).
The actions and what each one does to stock, money, invoices and email are built ticket by ticket; each row below names its ticket once it is built.

An order has two separate states:
- **Order status:** where the goods are in the process.
- **Payment status:** where the money is.

Every change goes through one transition table in the order service.
A transition not in the table is refused with `409 illegal_transition`.
Every accepted transition writes a row to `order_status_history` and an audit record, and publishes an event.

## Order status

```mermaid
stateDiagram-v2
  [*] --> PENDING_PAYMENT: placed, pay online
  [*] --> CONFIRMED: placed, cash on delivery
  PENDING_PAYMENT --> CONFIRMED: payment captured
  PENDING_PAYMENT --> CANCELLED: expired, failed, or cancelled
  CANCELLED --> CONFIRMED: paid late, stock held again
  CONFIRMED --> PACKED: admin packs
  CONFIRMED --> CANCELLED: shopper or admin cancels
  PACKED --> SHIPPED: admin ships with tracking number
  PACKED --> CANCELLED: admin cancels
  SHIPPED --> DELIVERED: admin or courier confirms
  SHIPPED --> RTO: courier returns it
  DELIVERED --> RETURN_REQUESTED: admin records it within the return window
  RETURN_REQUESTED --> RETURNED: admin receives and accepts
  RETURN_REQUESTED --> DELIVERED: admin rejects the return
  RETURN_REQUESTED --> REPLACEMENT_DUE: admin receives it, and the shopper chose a replacement
  REPLACEMENT_DUE --> REPLACEMENT_SHIPPED: admin ships the replacement with its delivery challan
  REPLACEMENT_SHIPPED --> REPLACED: admin marks the replacement delivered
  CANCELLED --> [*]
  RTO --> [*]
  RETURNED --> [*]
  DELIVERED --> [*]
  REPLACED --> [*]
```

## Transition table

| From | To | Who | Stock | Money | Invoice | Email |
|---|---|---|---|---|---|---|
| (new) | `PENDING_PAYMENT` | Shopper, online payment | Reserve, expires in 30 min | Razorpay order created | none | none yet |
| (new) | `CONFIRMED` | Shopper, cash on delivery | Reserve and commit | Payment status `COD_PENDING` | none | Order placed |
| `PENDING_PAYMENT` | `CONFIRMED` | System, verified payment | Commit reservation | `CAPTURED` | none | Payment confirmed |
| `PENDING_PAYMENT` | `CANCELLED` | System on expiry or failure; shopper | Release | `FAILED` or none | none | Cancelled, if the shopper had started paying |
| `CANCELLED` | `CONFIRMED` | System, a late payment of an order that the shop cancelled when its time ran out, without a coupon (#144) | Reserve again and commit | `CAPTURED` | none | Payment confirmed, saying that it came late |
| `CONFIRMED` | `PACKED` | Admin | none | none | none | none |
| `CONFIRMED` | `CANCELLED` | Shopper before packing; admin, with a reason and a note | Release | Refund if captured | none | Cancelled, refund started; an admin's says why |
| `PACKED` | `CANCELLED` | Admin, with a reason and a note | Release | Refund if captured | none | Cancelled, refund started, saying why |
| `PACKED` | `SHIPPED` | Admin, with courier and tracking number | Sale: `on_hand` and `reserved` both decrease | none | **GST invoice issued** | Shipped, with tracking link and invoice |
| `SHIPPED` | `DELIVERED` | Admin, or courier update later, with the day on which the courier delivered it (#455) | none | none in the move; for cash on delivery an admin records `COD_COLLECTED` afterwards, once the courier paid the shop (#150) | none | Delivered |
| `SHIPPED` | `RTO` | Admin, with the units of each line that passed the check, and a note when any was written off (#152) | The units that passed go back on sale; the others are written off | Refund in full if captured; nothing for cash | Credit note | Came back to us, refund started if paid |
| `DELIVERED` | `RETURN_REQUESTED` | Admin, for the shopper who asked the shop, within 7 days of delivery, with a reason from a short list (#151; the shopper's own button is E20-05) | none | none | none | Return request received |
| `RETURN_REQUESTED` | `RETURNED` | Admin on receiving the item | Stock added back after quality check | Refund | Credit note | Return accepted, refund started |
| `RETURN_REQUESTED` | `DELIVERED` | Admin declines, with a note that the shopper reads (#151) | none | none | none | Return declined, with the reason |
| `RETURN_REQUESTED` | `REPLACEMENT_DUE` | Admin on receiving the item, for a shopper who chose a replacement of the same item, with the units of each line that passed the check (#403) | The units that passed go back on sale; the same units again are held for the replacement | none: the payment stays | none: the invoice stays, and the replacement travels with a delivery challan when it ships (#434, #435) | Return accepted, a replacement follows |
| `REPLACEMENT_DUE` | `REPLACEMENT_SHIPPED` | Admin, with courier and tracking number, after a ship request of its own (#435) | The replacement's units leave: `on_hand` and `reserved` both decrease; units given back since are held again first | none | **Delivery challan issued** under the same invoice | Replacement on its way, with tracking link and challan |
| `REPLACEMENT_SHIPPED` | `REPLACED` | Admin, once the courier says it arrived (#435), with the day on which it arrived (#455) | none | none | none | Replacement delivered |

## Payment status

| Status | Meaning |
|---|---|
| `AWAITING` | Online payment not yet completed |
| `CAPTURED` | Razorpay confirmed the money is captured |
| `FAILED` | Payment failed or expired |
| `COD_PENDING` | Cash on delivery, not yet collected |
| `COD_COLLECTED` | Cash handed over by the courier and recorded by admin |
| `REFUND_PENDING` | Refund requested from Razorpay |
| `REFUNDED` | Refund confirmed |

## Rules that sit around the table

- **Expiry.** A scheduled job in the order service finds `PENDING_PAYMENT` orders past their payment hold, asks the payment service for the latest status (payment asks Razorpay), and only then confirms, or cancels and releases stock. inventory's own sweeper releases reservations that never got an order, after the hold time plus a grace period. Built in #142 as the job `payment_expiry`: [../low-level/issue-142-payment-expiry-job.md](../low-level/issue-142-payment-expiry-job.md).
- **Late capture.** If payment reports a capture for an order that the shop cancelled when its time to pay ran out, or whose stock went back while it waited, order holds the stock again and confirms it; if the stock is gone, or the order took a coupon, order asks payment to refund in full and emails the shopper. A capture of an order that its shopper or an admin cancelled is refunded, and so is a second capture of an order that is paid already. Since #167 the capture of a cancelled order whose shopper deleted the account is refunded too, without an email. Built in #144: [../low-level/issue-144-late-payment-capture.md](../low-level/issue-144-late-payment-capture.md).
- **Retry payment.** While an order is `PENDING_PAYMENT`, the shopper can retry; each attempt is a new row in `payments` for the same order.
- **A shopper's cancel.** Until the order is packed, the shopper cancels it on its page, sending the status that the page showed; a waiting order's payment becomes `FAILED`, and an order paid online is refunded in full, once for each payment that Razorpay took. While a payment of a waiting order is being checked, the cancel waits. Built in #137: [../low-level/issue-137-shopper-cancels-before-packing.md](../low-level/issue-137-shopper-cancels-before-packing.md).
- **A shopper who deletes their account.** Refused while an order of theirs waits for its payment, its parcel or its return, or while money of it is on its way back. Every other order stays as it is. While the deletion runs, no order of theirs begins or comes back to life. Built in #167: [../low-level/issue-167-account-deletion.md](../low-level/issue-167-account-deletion.md).
- **An admin's cancel.** Until the order is shipped, an admin cancels it on its page in admin, from the status that the page showed, with a reason from a short list and a note for the shop. The same steps as a shopper's cancel follow: the stock goes back, every payment that Razorpay took is refunded in full, once, and the shopper's email says why in their own words, never the note. Built in #153: [../low-level/issue-153-admin-cancels-with-refund.md](../low-level/issue-153-admin-cancels-with-refund.md).
- **A parcel that came back (RTO, return to origin).** When the courier brings a shipped order back undelivered, an admin records it on its page in admin, from the status that the page showed, with how many units of each line passed the shop's check and a note for the shop when any unit is written off. The move and that record are saved together, once. After it, the parcel is marked come back, the invoice gets one credit note, the units that passed go back on sale once, every payment that Razorpay took is refunded in full once, and the shopper gets one email, which never shows the note. A delivered order never comes back this way: that is a return. Built in #152: [../low-level/issue-152-returned-to-origin.md](../low-level/issue-152-returned-to-origin.md).
- **A return asked for, and declined.** At launch the shopper asks the shop, and an admin records it on the order's page in admin, from the status that the page showed, with one of three reasons: it arrived damaged, it does not work, or it is not what was ordered. Only within 7 days of delivery, counted in days of India to the end of the seventh day after the day of delivery; the number of days is a setting. The day of delivery is the one that the admin gave when marking the order delivered, which may be earlier than the day of the press (#455: [../low-level/issue-455-day-of-delivery.md](../low-level/issue-455-day-of-delivery.md)). The move and its reason are saved together, once, and the shopper gets one email. An admin may decline it with a reason that the shopper reads in an email, and nothing else changes; the order may be asked to return again within its window. Built in #151: [../low-level/issue-151-returns.md](../low-level/issue-151-returns.md).
- **A return accepted.** Once the item is back and checked, an admin accepts the return on the order's page in admin, from the status that the page showed, with how many units of each line passed the check and a note for the shop when any unit is written off. The move and that record are saved together, once. An order paid in cash is accepted only once its cash is recorded, and then owes it back in the same transaction (`REFUND_PENDING`), which #402 pays. After the move, the invoice gets one credit note, the units that passed go back on sale once, every payment that Razorpay took is refunded in full once, and the shopper gets one email. Built in #401: [../low-level/issue-401-accept-returns.md](../low-level/issue-401-accept-returns.md).
- **Refunds.** Before creating a refund, payment checks existing refunds for that payment, so a retried request cannot refund twice.
- **Cash on delivery limits.** A maximum order value, a serviceable pincode and a cap on open cash on delivery orders per shopper.
- **Invoice timing.** GST requires the invoice when goods leave. order asks invoice for it just before saving `SHIPPED`; the call returns the same invoice if repeated, so a retry after a failure never creates a second number. invoice's side is built in #155 (`InvoiceApi.issue`), and order asks for it with #149: [../low-level/issue-155-issue-invoices-gapless-numbering.md](../low-level/issue-155-issue-invoices-gapless-numbering.md).
- **Packing and shipping.** An admin packs a confirmed order, and then ships it with a courier and a tracking number. Shipping writes a ship request first, so that from then on the order can only be shipped, and with that parcel; a cancel is refused. Then the invoice is issued, the parcel recorded, the units sold and the order moved to `SHIPPED`, each step a repeat when it was done before, so a shipping that stopped is finished by pressing again. A daily job names any invoice whose order did not leave. Built in #149: [../low-level/issue-149-pack-and-ship.md](../low-level/issue-149-pack-and-ship.md).
- **Credit notes.** Anything that reverses an invoiced order produces a credit note over the whole invoice; invoices are never edited. invoice's side is built in #157 (`InvoiceApi.issueCreditNote`), safe to repeat, and order asks for it since #152 (`RTO`) and #401 (`RETURNED`): [../low-level/issue-157-credit-notes.md](../low-level/issue-157-credit-notes.md).
- **Idempotency.** Every transition request carries an idempotency key, so a double click performs it once.

## See also (do not follow recursively)

- [data-model.md](data-model.md) - the reservation and tax rules in detail
- [../../services/order/README.md](../../services/order/README.md) - the order service
