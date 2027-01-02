# E14-06 Returns: a return asked for, and declined

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-28), in `api/order/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #151 (E14-06), part of epic #24.
Test plan: [../test/issue-151-returns.md](../test/issue-151-returns.md)

## Words used below

- **Return:** a shopper sends a delivered order back to the shop, because something is wrong with it.
- **Return window:** the days after delivery in which a shopper may ask for a return.
- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Trigger:** a rule in the database that runs by itself when a row is written. A **deferred** one runs when the transaction ends.
- **Setting:** a value that the server reads when it starts, from its configuration, rather than from its code.
- **Confirm dialog:** the question that a page asks before an action (`ConfirmDialog`).
- **IST:** India Standard Time, five and a half hours ahead of UTC (the world's reference clock).

## This ticket is the first of four

The ticket asked for the whole return: asked for, then accepted or declined.
That is more than one session: accepting alone moves stock, a GST paper and money, as #152 did in a whole session.
So #151 was split on 2026-12-28, as its hand-off allowed, into four tickets, each built whole:

| Ticket | What | When |
|---|---|---|
| **#151 (this one)** | A return asked for, recorded by an admin within the window with its reason, and declined with a reason that the shopper reads. Two emails | Built now |
| **#401 (E14-09)** | Accepting a return: the units that pass the check back on sale, one credit note, the refund of an order paid online, one email. An order in cash owes its cash back (`REFUND_PENDING`) | Lane A's next row |
| **#402 (E14-10)** | The cash of a returned order paid back by hand, to a UPI ID or bank account that the shopper gives, within 7 working days (`REFUNDED`) | After #401 |
| **#403 (E14-11)** | A replacement of the same item in place of a refund, at the shopper's choice | After #401 |

Until #401 is merged, a return asked for can only be declined.
The shop is not open yet, so no shopper waits for it.

## What was already decided before this document

- **Returns within 7 days of delivery, only for an item that arrived damaged or faulty, or the wrong item. No returns for a change of mind** (owner decision, 2026-12-22, on #169).
- **The shopper chooses a replacement of the same item or a full refund** (owner decision, 2026-12-22, on #169). The replacement is #403.
- **A refund of an online payment starts within 2 working days of receiving the returned item; cash on delivery is refunded to a UPI ID or bank account within 7 working days** (owner decision, 2026-12-22, on #169). Both are #401 and #402.
- **Self-service returns are cut from the launch: the shop handles returns from admin** ([launch-scope.md](../../product/launch-scope.md), "Self-service returns flow"). A button in the shopper's account is E20-05.
- **The moves are in the table already** (#146): `DELIVERED` to `RETURN_REQUESTED`, `RETURN_REQUESTED` to `RETURNED`, and `RETURN_REQUESTED` back to `DELIVERED` by an admin, whose note the shopper is told.
- **The parcel's moment of delivery is the moment of the move to `DELIVERED`** (#150): the listener `order.parcel_delivered` gives the move's own moment to `ShippingApi.markDelivered`.
- **A return under way keeps the account** (#167): `orders.is_under_way` names `RETURN_REQUESTED`.
- **A return keeps a shopper's right to review and their review** (#160, decisions.md, "Reviews from shoppers who received the product"). So this ticket touches no review.

## Why

A shopper whose new phone arrived cracked, does not switch on, or is not the model they ordered, must be able to send it back within 7 days.
At launch they ask the shop, by phone or email, and an admin records the request on the order's page.
The request must be refused after the window, and a double press, a lost answer or two admins at once must not record it twice.
A request that the shop cannot accept, such as a phone with a cracked screen that left the shop sealed and was then dropped, is declined with a reason that the shopper reads.

## The window

**Seven days, counted in days of India from the day of delivery.**
An order delivered on 2 January may be asked to return until the end of 9 January, IST.
The window ends at the first moment of 10 January, IST: a request at 23:59:59 on 9 January is recorded, and one at 00:00:00 on 10 January is refused.

- **The day of delivery** is the day, in IST, of the order's move from `SHIPPED` to `DELIVERED`, read from the order's own history.
  The parcel's `delivered_at` is the same moment (#150), so order asks no other service.
  **Since #455** it is the day that the admin gave with that move, `delivered_on` of its row, which may be earlier than the day of the press ([issue-455-day-of-delivery.md](issue-455-day-of-delivery.md)).
  A return that was declined moves the order back to `DELIVERED` too; that move does not start the window again.
- **The number of days is a setting,** `polluxkart.returns.days`, 7 in `application.yml`, from 1 to 30, so the server does not start with another value.
  It is no admin page, because it is a promise in the returns policy (#170): it changes together with that text, by a release.
- **The rule is pure:** `ReturnWindow.of(deliveredAt, days)` gives the last day and the first moment after it (since #455 `ReturnWindow.of(deliveredOn, days)`, from the day itself), and `isOpenAt(now)` compares, with no clock of its own. The request takes its moment from the shop's `Clock`, which a test fixes.

## Which reasons

`ReturnReason`, from the owner's answer, and nothing else:

| Reason | The admin's page says | The shopper's email says |
|---|---|---|
| `DAMAGED` | It arrived damaged | it arrived damaged |
| `FAULTY` | It does not work | it does not work as it should |
| `WRONG_ITEM` | It is not what was ordered | it is not what you ordered |

A change of mind is no reason, and the page offers none.
No photos: they need uploads, which the shop has only for product pictures. The admin's note can say what the shopper described.

## Asking for a return

`POST /api/v1/admin/orders/{number}/return-request`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body: `{"from": "DELIVERED", "reason": "DAMAGED", "note": "The screen is cracked, says the shopper."}`. The note is for the shop, at most 500 characters, and may be left out.
- The answer is `200` with `{"number": "...", "askedAt": "..."}`. A repeat with the same key gets the same answer, also after the order moved on and after the window ended.

`AdminReturns.ask` does this, in this order:

1. **The status.** Any `from` but `DELIVERED` is `409 illegal_transition`, before anything is read.
2. **The order.** No such number is `404 order_not_found`.
3. **The window,** unless this key asked already: the order's moment of delivery, and the shop's clock. After the window: `409 return_window_over`, and nothing changed.
4. **In one transaction:**
   1. **The move.** `OrderStates.move` from `DELIVERED` to `RETURN_REQUESTED`, by the admin, with the note and the key. It holds the order's row until the transaction ends. `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move or with another note.
   2. **The reason.** For a new move, one row of `orders.return_requests` with the move's id. For a repeat of the key, the row that the first press wrote: another reason is `400 move_key_reused`, and nothing changed.

So two presses at once with one key make one move; ten keys at once make one move, and nine get `409 order_status_changed`.

**Why the window is checked before the transaction and not under the lock:** the moment of delivery never changes once written, and the window is about the moment of the request.
A request that waits a second for another's lock at the window's very end is still the shopper's request of that moment.

## Declining a return

`POST /api/v1/admin/orders/{number}/return-decline`, with `Idempotency-Key`, and the body `{"from": "RETURN_REQUESTED", "note": "The screen was cracked after delivery: the box was sealed and undamaged."}`.

- The note is the reason, **and the shopper reads it in their email.** It is required: a note of spaces is none, `400 move_note_needed`. At most 500 characters.
- The answer is `200` with `{"number": "...", "declinedAt": "..."}`.

`AdminReturns.decline` checks the status first (`409 illegal_transition` for any `from` but `RETURN_REQUESTED`), then the order (`404 order_not_found`), then moves through `OrderStates.move` from `RETURN_REQUESTED` to `DELIVERED`.
Nothing else changes: the stock, the invoice, the payment and the parcel stay as they were at delivery.
The order may be asked to return again while its window is open, for example when the shopper sends a clearer description.

## What follows the moves

`ReturnEmails` in `order.internal`, two listeners, each with no transaction open, each safe to repeat:

| Listener | Event | Does |
|---|---|---|
| `order.return_requested_email` | `OrderReturnRequested` | One email "We have your request to return order ...", keyed `order.return_requested/<move id>` |
| `order.return_declined_email` | `OrderReturnDeclined` | One email "We could not accept the return of order ...", with the note of the move, keyed `order.return_declined/<move id>` |

Both events name the move now (`move`), as `OrderCancelled` does (#137), because one order can be asked to return, declined and asked again: each move gets its own email.
A shopper who deleted the account since (#167) is told nothing: `ShoppersApi.contactOf` answers null. A shopper cannot delete it while a return is asked for, so only a declined return can meet a deleted account.

## The emails

**Asked for** (`OrderReturnRequestedEmail`, templates `email/order-return-requested.txt` and `.html`):

- **Subject:** "We have your request to return order PK2612-00042".
- "You asked us to return your order PK2612-00042, because it arrived damaged."
- "We will get in touch to arrange how it comes back to us. You pay nothing for that."
- "Once it is back with us and checked, we write to you again."
- Then the order's lines and "See your order".

**Declined** (`OrderReturnDeclinedEmail`, templates `email/order-return-declined.txt` and `.html`):

- **Subject:** "We could not accept the return of order PK2612-00042".
- "We could not accept the return of your order PK2612-00042."
- "Why: " and the admin's note, as they typed it.
- "If you have sent it to us already, we send it back to you. If you think we are wrong, please write to us."
- Then the order's lines and "See your order".

The review of every email before launch (#174) reads both again.
**Who pays the way back** is the shop: the email promises it, and no fee is shown before the order is placed (asked on #151).

## The record of the reason

`orders.return_requests`: one row for each move to `RETURN_REQUESTED`.

| Rule | Says |
|---|---|
| Primary key `move_id`, a foreign key to the move's row of the history | One reason for each request, and never one without its move |
| `return_requests_reason_known` | `DAMAGED`, `FAULTY` or `WRONG_ITEM` |
| `return_requests_of_a_request` | The move is a move of the row's order to `RETURN_REQUESTED` |
| `order_status_history_return_asked_why` | Deferred, when the transaction ends: a move to `RETURN_REQUESTED` has its row |

The running shop (`pk_app`) may add rows and read them, and never changes or deletes one.
`ReturnRequests` in `order/internal/persistence` writes and reads them.
**Why a table of its own and not the history's `reason`:** that column is the reason of an admin's cancel, typed as `CancelReason` everywhere that reads it (#153). A return's reason is another list, and later requests from the shopper (E20-05) may carry more, such as photos.

## The change of who asks

`Transitions` and its copy `orders.status_moves` say that **an admin** moves an order from `DELIVERED` to `RETURN_REQUESTED`, not the shopper, at launch.
[order-lifecycle.md](../high-level/order-lifecycle.md) says so first.
E20-05 adds the shopper again, with its own address and the same window.

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets:

- `returnLastDay`: the last day of the window, such as `2027-01-09`, once the order was delivered. Null before.
- `returnWindowOpen`: whether a return may be asked for now. False before delivery and after the window.
- `returnAsked`: `{"reason": "DAMAGED", "askedAt": "..."}` while the order is `RETURN_REQUESTED`. Null otherwise.
- `allowedMoves` names `RETURN_REQUESTED` only while the window is open, so the page needs no rule of its own.

The order's page in admin (`/admin/orders/<number>`) shows:

- **"The return"**, for a delivered order: "A return may be asked for until 9 January 2027." or "The time to ask for a return ended on 9 January 2027."; for an order whose return is asked for: "Asked for on 5 January 2027: It arrived damaged."
- **"Record a return asked for"** while `allowedMoves` holds `RETURN_REQUESTED`.
  Its confirm dialog, "Record a return of order PK2612-00042?", asks why, from the three reasons, and a note for the shop, which the shopper never sees.
  It says until when a return may be asked for, that the shopper gets an email that the shop arranges the way back at no cost, and that the order waits for its return until an admin accepts or declines it.
  After it, the page reloads its data and says "The return is recorded as asked for." in a status region, which a screen reader reads out.
- **"Decline the return"** while `allowedMoves` holds `DELIVERED` from `RETURN_REQUESTED`.
  Its confirm dialog, "Decline the return of order PK2612-00042?", asks "Why, for the shopper", and says that the shopper reads it in an email, that the order is delivered again, and that nothing else changes.
  After it: "The return is declined."
- Each of those two sentences stands until the order takes another step, because a return can be declined and asked for again: an old "declined" must not stand beside a new request.
- "What happened" shows the request with the admin's note, and the decline with its reason.

A refusal shows its sentence from `explain.ts`; `return_window_over` reads "The time to ask for a return of this order has ended.".
`order_status_changed` and `illegal_transition` load the page again, so the admin sees where the order stands now.
Without JavaScript the buttons cannot work, and a line says so.

## What the shopper sees

The order's page has the badge and the sentence of `RETURN_REQUESTED` already (#136): "Return requested", and "You asked to return it, and we are looking at your request.".
A decline shows in its history as "Return not accepted".
A delivered order gets one line under where it stands: "If it arrived damaged, does not work or is not what you ordered, you can ask us to return it until 9 January 2027."
It comes from `returnLastDay` of the shopper's answer (`GET /api/v1/orders/{number}`), which the API names only while the order is `DELIVERED` and its window is open now, so the page needs no rule of its own.
While a return waits, and after the window, it says nothing.
How to ask is the shop's contact, which the footer names with #171.

The shopper's copy of their data (#166) shows the reason of each return asked for in the field `reason` of its history, beside an admin's cancel reason.

## Edge cases

| Situation | What happens |
|---|---|
| One key twice, or ten times at once | One move, one reason, one email; every answer the first one |
| Ten keys at once | One move; nine `409 order_status_changed` |
| `from` is not `DELIVERED` (asking) or `RETURN_REQUESTED` (declining) | `409 illegal_transition`, nothing read |
| The order was asked to return already since the page showed it delivered | `409 order_status_changed` |
| One second before the window ends; at its end | Recorded; `409 return_window_over` |
| The same key again after the window ended | The first answer |
| The same key with another reason or another note | `400 move_key_reused`; nothing changed |
| No reason, an unknown reason, a note of 501 characters | `400 validation_failed` or `400 malformed_body`; nothing changed |
| Declining without a note | `400 move_note_needed` |
| Declined, then asked again within the window | A second request, a second email; the window is still counted from the delivery |
| A cash order whose cash is not recorded yet | Asked for and declined as any other; the cash may still be recorded (#150) |
| A listener fails | The order stays where it moved; the event is handed to the listener again, which sends its email once |
| The shopper deleted the account after a decline | No email |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked ten questions. The owner had answered five of them on #169 on 2026-12-22.
The others touch money or consumer law only through #401 to #403, or are small, so they are settled with the recommended option, and the three that touch money or the law were asked on #151 on 2026-12-28; nobody waits for the answer.
All are written in [decisions.md](../../platform/decisions.md), "Returns (2026-12-22)" and "A return asked for and declined (2026-12-28)".

1. **The window:** 7 days from delivery (owner, #169). Counted in days of India, to the end of the seventh day after the day of delivery.
2. **Which products:** every product, for the three reasons (owner, #169).
3. **How a shopper asks at launch:** by contacting the shop, and an admin records it, as the launch scope says.
4. **The reasons:** damaged, faulty or the wrong item (owner, #169). No photos.
5. **Who pays the way back (asked):** the shop arranges it and pays.
6. **A full refund (owner, #169), delivery included:** #401.
7. **When the refund starts:** within 2 working days of receiving the returned item (owner, #169): #401.
8. **An item that fails the check (asked):** a return whose item the shopper damaged is declined with the reason, and the item goes back to the shopper; a unit of an accepted return that fails the check is written off, as #152 does: #401.
9. **Some items of an order:** whole-order returns only at launch, as the commerce skill's table says. The shopper's choice of a replacement is #403.
10. **The emails:** as above; the accepted one is #401's. The review of #174 reads them.

Settled while building it, also delegated:

11. **The window is a setting of the server, not an admin page,** because the returns policy promises it.
12. **The window is counted from the order's own move to `DELIVERED`,** not by asking shipping.
13. **The reason has a table of its own,** for the reasons above.
14. **A decline's note is the reason that the shopper reads,** as the table of moves says, so the dialog says so plainly.
15. **A decline may be followed by another request within the window.**

## What later tickets must do

- **#401 (accepting):** `AdminReturns.accept` from `RETURN_REQUESTED`, with the check of each line (`SentBackCheck`), a reservation status for a return beside `SENT_BACK`, the movement `RETURN`, a credit note with `RETURNED`, the refund keyed by order and attempt, and its email. Refuse a cash order whose cash is not recorded; move an order in cash to `REFUND_PENDING` in the move's transaction. Read the reason from `returnAsked`.
- **#402 (cash paid back):** move a returned cash order from `REFUND_PENDING` to `REFUNDED` once an admin records that the cash went back; the shopper's UPI ID or bank account is personal data, for the copy (#166) and the deletion (#167).
- **#403 (replacement):** the choice beside the refund, with its invoice, which the CA (chartered accountant) answers.
- **#170 (legal pages):** the returns policy names 7 days, the three reasons, the shop paying the way back, and how to ask.
- **#171 (seller details):** the contact that the shopper's page leads to.
- **#174 (the review before launch):** read both emails and both dialogs.
- **E20-05 (self-service returns):** the shopper's own request, with the same window and reasons, through `AdminReturns`' rules.

## What is cut

- **Accepting a return, its money and its stock** (#401, #402) and **replacements** (#403).
- **Photos, and a shopper's own button** (E20-05).
- **Partial returns, exchanges for another item, return pickup booking with a courier, and warranty claims.**
- **Undoing a decline.**

## See also (do not follow recursively)

- [issue-152-returned-to-origin.md](issue-152-returned-to-origin.md) - a move by an admin with a record in its transaction, and listeners after it
- [issue-153-admin-cancels-with-refund.md](issue-153-admin-cancels-with-refund.md) - a move by an admin with a reason
- [issue-150-mark-delivered-and-cash-collected.md](issue-150-mark-delivered-and-cash-collected.md) - the moment of delivery
- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - the table of moves
