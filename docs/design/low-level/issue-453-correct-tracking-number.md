# E14-15 Correct a mistyped tracking number

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2027-01-02), in `api/order/`, `api/shipping/`, `api/audit/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #453 (E14-15), part of epic #24.
Test plan: [../test/issue-453-correct-tracking-number.md](../test/issue-453-correct-tracking-number.md)

## Words used below

- **Tracking number:** the number that a courier gives a parcel, also called the AWB (air waybill).
  The shopper follows the parcel on the courier's page with it.
- **Tracking link:** the address of that page, made from the courier's tracking page and the number whenever it is shown (#148).
- **On its way:** a parcel that left the shop and was neither delivered nor came back.
  For the sale's parcel, the order is `SHIPPED`; for the replacement's parcel (#435), the order is `REPLACEMENT_SHIPPED`.
- **Correction:** one change of a parcel's tracking number, from the number the page showed to the right one.
- **Ship request:** the row that an admin's press writes first when shipping, under the order's lock (#149, #435).
  Its key names the parcel in the shipping service.
- **Order's lock:** the row of the order, locked with `FOR UPDATE` until the transaction ends, so two admins' presses take turns.
- **Idempotency key:** a random id that the admin's page sends with each dialog, so a second press after a lost answer is the same press, not a new one.
- **Listener:** code that runs after an event was saved, in a transaction of its own, and that is run again until it succeeds (#68).
- **Outbox:** the table of emails to send, one row for each key, so the same email is never sent twice (#101).
- **Second door:** a rule that the database keeps too, so a mistake in the code cannot break it.

## What was already decided before this document

- The owner, 2026-12-30, new part 1 of #423: "Yes: the shopper gets an email with the right link, and the history keeps both numbers" ([decisions.md](../../platform/decisions.md), "The look of admin: side menu and next step").
- [issue-424-admin-orders-look.md](issue-424-admin-orders-look.md): the order's page of look B, with the boxes "The parcel" and "The replacement" in the right column, and "What happened".
  Part 1 got a ticket of its own, this one (delegated choice, 2026-12-31).
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md): a parcel is recorded once for its key, and its number was never to change; correcting it was left to a later ticket.
- [issue-148-couriers-and-tracking-links.md](issue-148-couriers-and-tracking-links.md): the link is made whenever a parcel is shown, so a new number gives a new link everywhere at once.
- [issue-431-e-way-bills.md](issue-431-e-way-bills.md): the shop keeps only the twelve digits of an e-way bill; part B, the vehicle or the courier's document, belongs to the courier.
- The owner's go-ahead for this work, 2026-12-20: "yes merge all of them and continue on next task with rules for sessions".

## Why

An admin types the tracking number from the courier's receipt.
A wrong letter sends the shopper to another parcel, or to none.
Until now the number could not change after the parcel left, and the shopper's email kept the wrong link.

## What the admin does

1. On the order's page, the box "The parcel" shows "Correct the tracking number" while the sale's parcel is on its way.
   The box "The replacement" shows the same while the replacement's parcel is on its way.
   A delivered parcel, and one that came back, shows no button.
2. The button opens a window that asks first.
   It names the courier and the number now, asks for the right number, and says that the courier stays, that the shopper gets an email with the right number and link, and that the history keeps both numbers.
   An empty field is refused in the window, with nothing sent.
3. "Correct the number" sends it.
   The page then loads the order again and shows the right number and link at once.
   "What happened" shows the correction, with both numbers, who made it and when.

## The rule, in the order service

The order service decides, under the order's lock, as it does for shipping.
The shipping service then applies what was decided, and shows the new number.

`POST /api/v1/admin/orders/{number}/tracking-number`, with the header `Idempotency-Key`, and the body:

```json
{ "from": "SHIPPED", "was": "AWB 123", "trackingNumber": "AWB 124" }
```

- `from` is the status that the page showed.
  `SHIPPED` corrects the sale's parcel, and `REPLACEMENT_SHIPPED` the replacement's.
- `was` is the number that the page showed.
- `trackingNumber` is the right number, tidied as the ship dialog tidies it.

`AdminTrackingCorrections.correct` then does this, in this order:

1. A `from` other than `SHIPPED` or `REPLACEMENT_SHIPPED` is refused with `tracking_not_correctable` (409), before anything is read.
   So a delivered parcel, or one that came back, is never corrected.
2. The right number is tidied by `ShippingApi.tidyTrackingNumber`: a number that is not 1 to 40 signs is refused with `tracking_number_invalid` (400).
   The courier is not checked again: a courier hidden since the parcel left still carries it.
3. A right number that is the same as `was` is refused with `tracking_number_unchanged` (400), under the field of the number.
4. An order that does not exist answers 404 `order_not_found`.
5. In one transaction, under the order's lock:
   - **The key came before.** The same order, parcel, `was` and right number give back that correction, and nothing is written.
     Anything else is refused with `correction_key_reused` (400).
   - **The status changed.** The order is not in `from` any more, for example it was delivered meanwhile: `order_status_changed` (409).
   - **The number now** is the right number of the parcel's last correction, or the number of its ship request.
   - **The number now is `was`:** a new correction is written, with the next position, the two numbers, the admin and the moment.
     The audit entry and the event are published in the same transaction.
   - **The number now is already the right number:** a second press, from another tab or another admin, found it done.
     It answers with the last correction, and writes nothing, so no second email goes.
   - **Anything else:** another admin corrected it meanwhile to a third number: `tracking_number_changed` (409).
6. With no transaction open, shipping is brought up to date: every correction of the parcel, in order, is sent to `ShippingApi.correctTrackingNumber`.
   Those sent before are repeats, which change nothing.
7. The answer is the order's number, the parcel, the moment and the parcel as shipping shows it now:

```json
{
  "number": "PK-26-000123",
  "parcel": "SALE",
  "correctedAt": "2027-01-02T06:30:00Z",
  "shipment": { "courier": "Swift Couriers", "trackingNumber": "AWB 124", "trackingLink": "https://...", "...": "..." }
}
```

## What is kept

### `orders.tracking_corrections`

One row for each correction, never changed and never deleted.

| Column | What it holds |
|---|---|
| `id` | The correction's id, which names its email. |
| `correction_key` | The idempotency key of the press, unique. |
| `order_id` | The order. |
| `parcel` | `SALE` or `REPLACEMENT`. |
| `position` | 1 for the parcel's first correction, then 2, and so on; unique for each parcel of an order. |
| `from_number` | The number before, as the page showed it. |
| `to_number` | The right number. |
| `corrected_by` | The admin. |
| `corrected_at` | The moment. |

The database keeps these rules too (the second door), in a trigger before each new row:

- The order is `SHIPPED` for a correction of the sale's parcel, and `REPLACEMENT_SHIPPED` for one of the replacement's.
  The order's row is read `FOR SHARE`, so a move under way finishes first.
- The first correction of a parcel starts from the number of its ship request, and each next one from the number that the one before made.
- A correction changes the number, and both numbers are 1 to 40 tidy signs.

### `shipping.tracking_corrections`

The same corrections as the shipping service keeps them, one row for each key, never changed and never deleted: `correction_key`, `shipment_id`, `position`, `from_number`, `to_number`, `corrected_at`.
The parcel's own row in `shipping.shipments` keeps the number that it left with.
So a repeat of the ship press still finds the same parcel, as #149 checks it.

- `ShipmentBook`'s one query of parcels adds the number of the last correction, and the parcel is shown with it: on the admin's page, on the shopper's page, in the shopper's copy of their data and in every email after it.
- A trigger keeps the chain: the first correction starts from the parcel's number, each next one from the one before.
- Shipping does not refuse a correction of a delivered parcel.
  The order decided it under its lock, while the parcel was on its way; the delivery may be marked before shipping hears of it.

`ShippingApi.correctTrackingNumber(CorrectTracking)` adds the row, or nothing when its key is there, and answers with the parcel.
A key that is there with other details, or a position taken by another key, is a mistake in the caller's code, and throws `IllegalStateException`.

## The email

Two listeners run after each new correction, in `CorrectedTrackingNumbers`.

The listener `order.tracking_number_to_shipping` brings shipping up to date, as the press does, in case the press lost its connection before it did.
It runs also when no email goes, as for a shopper who deleted the account.

The listener `order.tracking_corrected_email`:

1. sends nothing to an account that was deleted (#405);
2. sends nothing when the parcel has a newer correction, whose own email carries the newest number;
3. brings shipping up to date first, so the email shows the parcel with the right number and its link;
4. sends "The right tracking number of your order", or "of your replacement", with the key `order.tracking_corrected/<correction id>`.

The email says that the tracking number in the earlier email was wrong, names the courier and the right number, and has the button "Follow your parcel" when the courier has a tracking page.
It never names the wrong number: that may be another shopper's parcel.
The outbox keeps one email for each key, so a listener run twice sends one.

## The history

- **The history of changes** (#104, #428) gets one entry for each correction: the action `ORDER_TRACKING_CORRECTED`, the subject the order's number, the admin, and the field `TRACKING_NUMBER` from the old number to the new one.
  The history's page shows it as "from AWB 123 to AWB 124".
- **"What happened"** on the order's page lists each correction among the moves, by time: "Tracking number corrected by Asha, 2 January 2027 at 12:00 pm", or "Replacement's tracking number corrected", and under it "From AWB 123 to AWB 124.".
  A correction in the same moment as a move comes after it.
  The admin's answer for the order carries the corrections for it: `trackingCorrections`, each with its parcel, both numbers, the admin's id and the moment.
- **Which parcel may be corrected now** comes from the API too, as `correctableParcel`: `SALE`, `REPLACEMENT` or null.
  The page shows the button only where it says so, and never works out the rule itself.

## Refusals that the admin's page explains

| Code | Status | What the admin reads | Then |
|---|---|---|---|
| `tracking_number_unchanged` | 400 | Under the field: "This is the tracking number that the parcel has now. Please type the right one." | The window stays open. |
| `tracking_number_invalid` | 400 | Under the field: "A tracking number has one to forty letters, digits or signs." | The window stays open. |
| `tracking_number_changed` | 409 | "Somebody corrected this tracking number since you looked. Please load the page and look at the number again." | The page loads again. |
| `order_status_changed` | 409 | The sentence that exists. | The page loads again. |
| `tracking_not_correctable` | 409 | "This parcel was delivered or came back since you looked, so its tracking number stays as it is. Please load the page and look at it again." | The page loads again. |
| `correction_key_reused` | 400 | The general sentence. | The window closes. |

## Edge cases

- **Pressed twice in one window:** the same key, so the second press gives back the first correction: one row, one entry, one email.
- **Two tabs, or two admins, with the same right number:** the first writes it; the second finds the number already right and answers with it, with no new row and no email.
- **Two admins with two different right numbers:** the first writes it; the second hears `tracking_number_changed`, and the page shows the first's number.
- **A correction, then the parcel delivered, before shipping heard of it:** shipping still takes the correction, because it was decided while the parcel was on its way.
  The email still goes: the shopper may want to see where the parcel was.
- **Shipping fails after the correction was written:** the press answers with an error; the listener brings shipping up to date when it runs again.
  Until then the page shows the old number, and the same window can press again with its key.
- **A correction of a correction:** allowed, from the number now; each email carries the newest number.
- **A parcel without a tracking page:** the email and the page show the number without a link, as they did before.
- **A courier hidden since:** the parcel still shows its courier, and the correction is allowed.
- **The e-way bill of a parcel worth ₹50,000 or more:** unchanged, as below.

## Questions on the ticket, and how they were settled

- **May the courier be corrected too?** No, only the number.
  A parcel given to another courier is another parcel, and the ticket keeps the courier out of scope.
  Delegated choice, 2027-01-02.
- **Does the e-way bill of a parcel worth more than ₹50,000 name the tracking number?** No.
  Form GST EWB-01 has part A, which the seller fills in: the two GSTINs, the place of delivery, the number and date of the invoice or challan, the value, the HSN codes and the reason.
  Part B holds the vehicle, or for goods by rail, air or ship the transport document number, which can be an airway bill number; the courier fills it in ([CBIC's leaflet](https://www.gstcouncil.gov.in/sites/default/files/2024-02/electronic-way-bill-050819.pdf), read 2027-01-02).
  The shop keeps only the twelve digits (#431), so a correction changes nothing of the e-way bill.
  Delegated choice, 2027-01-02.

## What is cut

- Correcting the courier.
- Correcting a parcel that was delivered or came back.
- Correcting several orders at once.
- Correcting the e-way bill number.
- Showing the shopper that the number was corrected, beyond the email: their page shows the right number, as if it had always been.

## See also (do not follow recursively)

- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md)
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md)
- [issue-424-admin-orders-look.md](issue-424-admin-orders-look.md)
- [../../platform/decisions.md](../../platform/decisions.md), "Correcting a tracking number (2027-01-02)"
