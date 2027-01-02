# E14-17 The day of delivery, typed by the admin

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2027-01-02), in `api/order/`, `api/audit/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #455 (E14-17), part of epic #24.
Test plan: [../test/issue-455-day-of-delivery.md](../test/issue-455-day-of-delivery.md)

## Words used below

- **Day of India:** a calendar day in Indian Standard Time (IST), which is five and a half hours ahead of UTC (the world's reference time).
  So from 18:30 UTC it is already the next day in India.
- **Day of delivery:** the day of India on which the courier handed the parcel to the shopper, as the admin gives it.
- **Moment of the press:** the shop's clock when the admin pressed "Mark as delivered".
  It is the `at` of the move, and it never changes.
- **Day it left:** the day of India of the move that brought the order to `SHIPPED`, or for a replacement to `REPLACEMENT_SHIPPED` (#435).
- **Return window:** the days in which a shopper may ask for a return (#151): to the end of the seventh day after the day of delivery.
- **Idempotency key:** a random id that the admin's page sends with each window, so a second press after a lost answer is the same press, not a new one.
- **Order's lock:** the row of the order, locked with `FOR UPDATE` until the transaction ends, so two admins' presses take turns.
- **Second door:** a rule that the database keeps too, so a mistake in the code cannot break it.
- **Listener:** code that runs after an event was saved, in a transaction of its own, and that is run again until it succeeds (#68).
- **History of changes:** the audit log of the shop (#104), one entry for each change, with who made it and when.

## What was already decided before this document

- The owner, 2026-12-30, new part 4 of #423: "Yes: the 7 days of a return count from it" ([decisions.md](../../platform/decisions.md), "The look of admin: side menu and next step").
  That answer supersedes item 1 of "Delivered and cash collected (2026-12-25)", where the moment of the press was the moment of delivery.
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md): "Mark as delivered" asks first, sends the status that the page showed and one key for each window, and moves the order under its lock.
- [issue-151-returns.md](issue-151-returns.md): 7 days of India, to the end of the seventh day after the day of delivery, read from the order's own history.
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md): "Mark the replacement as delivered" moves the order from `REPLACEMENT_SHIPPED` to `REPLACED`, and a replaced order has no return window.
- [issue-424-admin-orders-look.md](issue-424-admin-orders-look.md): the order's page of look B, where both windows stand, and "What happened".
- The owner's go-ahead for this work, 2026-12-20: "yes merge all of them and continue on next task with rules for sessions".

## Why

An admin often records a delivery a day or more after it happened: the courier's message came late, or the shop was closed.
Until now the return window counted from the moment of the press.
So a shopper whose parcel came on Monday, recorded on Thursday, had until the Thursday after next: three days more than the returns policy promises.
The day that matters is the day the parcel reached the shopper, and only the admin, reading the courier's page, knows it.

## What the admin does

1. On the order's page, "Mark as delivered" opens its window, as before (#150).
   The window now has a field "Delivered on", a date field of the browser, with today in India first.
   The hint says: "The day on which the courier delivered it, in India. The days to ask for a return count from this day."
   The browser offers no day before the day it left, and none after today.
2. The admin leaves today, or picks an earlier day, and presses "Mark as delivered".
   An empty field, a day before the day it left, or a day after today is refused under the field, with nothing sent, and the window stays open.
3. The page loads the order again.
   "What happened" shows "Delivered by Asha, 30 December 2026 at 11:00 am", and under it "Reached the shopper on 27 December 2026, as the courier said.".
4. "Mark the replacement as delivered" (#435) has the same field, with the days from the day the replacement left.
   Its hint has no sentence on returns, because a replaced order has no return window.

## The request

`POST /api/v1/admin/orders/{number}/delivery`, and for the replacement `POST /api/v1/admin/orders/{number}/replacement-delivery`, each with the header `Idempotency-Key`, and the body:

```json
{ "from": "SHIPPED", "deliveredOn": "2026-12-27" }
```

- `deliveredOn` is required, and is a plain day, `YYYY-MM-DD`.
  A missing day, one that does not exist such as `2027-02-30`, a word such as `today`, or a full moment such as `2027-01-02T10:57:34Z` is `400`, as a field error of `deliveredOn`.
  A full moment is refused on purpose: the JSON reader would otherwise keep its day in UTC, which after 18:30 UTC is the day before the day in India.
- The server never picks the day itself.
  So a press repeated with its key after midnight is still the same delivery, on the day that it was given.

The answer adds the day to the moment of the press:

```json
{ "number": "PK2612-00042", "deliveredAt": "2026-12-30T05:30:00Z", "deliveredOn": "2026-12-27" }
```

## The rule, in the order service

`AdminDeliveries.deliver` and `deliverReplacement` pass the day to `OrderStates.move` with `Move.delivery`.
A `Move` carries a day exactly when it moves `SHIPPED` to `DELIVERED` or `REPLACEMENT_SHIPPED` to `REPLACED`; any other move with a day, or a delivery without one, is a mistake of the code and throws.
The other move to `DELIVERED`, a declined return (#151), delivers nothing and carries no day.

Under the order's lock, in this order:

1. **The key came before.** The same move with the same day gives back its first answer, also a day later.
   The same key with another day is refused with `move_key_reused` (400), even for a day that is right.
2. **The status changed:** `order_status_changed` (409), as before.
3. **The day.** `DeliveryDays.of(left, at)` gives the days that a delivery may be on, both days of India:
   - the earliest is the day it left, from the moment of the newest move into `from`;
   - the latest is today, from the moment that the move itself writes.

   A day before the earliest is refused with `delivered_before_shipping` (400), checked first.
   A day after the latest is refused with `delivered_in_the_future` (400).
   Both refusals change nothing, so the same key may go again with a right day.
4. **The move** is written with the day beside its moment, and the event `OrderDelivered` or `OrderReplaced` carries both.

A parcel that left today may be delivered only today.

## What is kept

`orders.order_status_history` gets the column `delivered_on date`, empty for every move but a delivery.
The migration fills it for every delivery that was there before, with the day in India of its moment, which is what the window counted from until then.

The database keeps the rules too (the second door):

| Rule | What it refuses |
|---|---|
| `order_status_history_delivered_on_of_a_delivery` | A day on a move that is no delivery, and a delivery without a day |
| `order_status_history_delivered_on_not_after_the_move` | A day after the day in India of the move's own moment |
| `order_status_history_delivered_on_not_before_shipping` | A day before the day in India of the newest move into the status that the delivery leaves, or a delivery from a status that the order never had; a trigger after each new row |

The check of a day on its own is added right after the migration filled the old rows, so a delivery that it missed stops the migration instead of staying without a day.

## Who reads the day, and who keeps the moment

| Where | What it says |
|---|---|
| The return window (#151) | From the day given: `ReturnWindow.of(deliveredOn, days)`, to the end of the seventh day after it, in India |
| The delivered email | "Your order ... was delivered on 27 December 2026.", the day without a time |
| The replacement's email | "The replacement for your order ... was delivered on 27 December 2026." |
| "What happened", on the admin's page | The moment of the press and who pressed, and under it "Reached the shopper on 27 December 2026, as the courier said." |
| "What happened", on the shopper's page | "Delivered on 27 December 2026", and "Replaced on" for the replacement |
| The history of changes | The entry `ORDER_STATUS_CHANGED` of the move gets the field `ORDER_DELIVERED_ON` with the day, shown as "Delivered on 27 December 2026" |
| The shopper's copy of their data | Each step of an order's history has `deliveredOn`, empty for every move but a delivery |
| The admin's answer of an order | Each step has `deliveredOn`, and `deliveryDays` gives `earliest` and `latest` while a move that delivers is allowed, or is null |
| The parcel, `shipping.shipments.delivered_at` | The moment of the press, when the shop learnt of it |
| Reviews (#160) | The moment of the press, as before: a review is allowed once the shop knows the parcel came |

The page never works out the days itself: `deliveryDays` comes from the API, as `correctableParcel` does (#453).
It is worked out when the page loads, so a page left open over midnight offers yesterday as the latest day until it loads again.

## Refusals that the window explains

| Code | Status | What the admin reads | Then |
|---|---|---|---|
| `delivered_before_shipping` | 400 | Under the field: "The parcel left the shop after this day, so it cannot have been delivered on it. Please give a later day." | The window stays open; the same key may go with another day. |
| `delivered_in_the_future` | 400 | Under the field: "This day has not come yet in India. Please give today or an earlier day." | The same. |
| A field error of `deliveredOn` | 400 | Under the field, the sentence of its kind. | The same. |
| `order_status_changed`, `illegal_transition` | 409 | The sentences that exist. | The page loads again, as before. |

The window's own checks, before anything goes, say "Please give the day on which the courier delivered it.", "It left the shop on 24 December 2026, so it was delivered on that day or later." and "This day has not come yet. Please give today or an earlier day.".

## Edge cases

- **Shipped today, delivered today:** the only day offered and taken.
- **Delivered yesterday, pressed today:** the window counts from yesterday; its last day is a day earlier than a press on the day would give.
- **A day in the future:** refused by the window, by the API and by the database.
- **Pressed a minute after midnight in India:** that is 18:31 UTC of the day before, and the new day is today.
- **A parcel that left half an hour after midnight in India:** its day is that day, although it is still the day before in UTC.
- **Pressed twice in one window, or the answer lost:** the same key with the same day gives back the first answer, also after midnight.
- **A replacement:** its days start from the day the replacement left, never from the day the sale left.
- **A declined return:** moves the order back to `DELIVERED` without a day, and the window still counts from the delivery's day.

## Questions on the ticket, and how they were settled

- **Does the day change the cash that the courier owes?** No, only the days of a return.
  The cash that the courier owes, with shortfalls, is new part 5 of #423, not at launch; until then cash is recorded when the courier pays the shop (#150), whatever the day of delivery.
  Delegated choice, 2027-01-02.
- **What about a delivery that the courier's own message records, later?** The same field, when such messages come (E20-02).
  The move already carries the day, so a courier's message will give the day from its own time instead of an admin.
  Delegated choice, 2027-01-02.

## What is cut

- The cash that the courier owes, with shortfalls (new part 5 of #423, not at launch).
- Marking several orders delivered at once.
- Changing the day after the delivery was recorded: a wrong day is a new ticket, as a wrong tracking number was (#453).
- A time of the delivery: the courier's page gives a day, and the window counts in days.

## See also (do not follow recursively)

- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md)
- [issue-151-returns.md](issue-151-returns.md)
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md)
- [issue-424-admin-orders-look.md](issue-424-admin-orders-look.md)
- [../../platform/decisions.md](../../platform/decisions.md), "The day of delivery, typed by the admin (2027-01-02)"
