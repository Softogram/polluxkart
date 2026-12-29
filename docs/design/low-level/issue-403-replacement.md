# E14-11 Returns: a replacement of the same item in place of a refund

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-29), in `api/order/`, `api/inventory/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #403 (E14-11), part of epic #24.
Its two later parts: #434 (E14-13, the delivery challan) and #435 (E14-14, shipping and delivering the replacement).
Test plan: [../test/issue-403-replacement.md](../test/issue-403-replacement.md)

## Words used below

- **Return:** a shopper sends a delivered order back to the shop, because something is wrong with it (#151).
- **Accepting a return:** an admin has the item back, has checked it, and agrees to what the shopper chose (#401).
- **Replacement:** the shop sends the same item again, at no charge, in place of giving the money back.
- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Reservation:** the units of stock that the shop holds for an order (#123). It begins `ACTIVE` for a short hold, becomes `COMMITTED` when it must stay, and `CONSUMED` when its parcel leaves (#149).
- **Stock movement:** one change of a stock number, a row that is never changed or deleted (#119).
- **The check:** what an admin does with an item that came back: open it and look whether each unit can be sold again. A unit that fails it is **written off**.
- **GST:** India's goods and services tax. A **GST invoice** is the paper of a sale, and a **credit note** the paper that takes an invoice back (#157).
- **Delivery challan:** a GST paper that goes with goods that move without a sale (Rule 55 of the CGST Rules, India's rules on GST).
- **E-way bill:** a permit from the government's portal that goods worth more than ₹50,000 need before they travel (Rule 138).
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written. A **deferred** one runs when the transaction ends.

## What was already decided before this document

- **A shopper whose item arrived damaged, faulty or wrong chooses a replacement of the same item or a full refund; exchanges only as that replacement** (owner decision, 2026-12-22, on #169).
- **The GST papers of a replacement** (delegated choice, 2026-12-29, [answer on #403](https://github.com/Softogram/polluxkart/issues/403#issuecomment-8175134410), because the shop has no chartered accountant; owner: "you do what is correct and market accepts it"):
  - the first invoice stays: no credit note, no new invoice, no GST and no reversal of input tax credit (the GST that the shop paid on its stock), from CBIC Circulars 195/07/2023-GST and 216/10/2024-GST;
  - only the same item at no charge: the same product, HSN code and tax rate. Another item, or any extra money, is a new sale;
  - the replacement unit travels with a delivery challan from a number series of the shop's own, for each financial year, counted in table 13 of the GSTR-1 export (#158);
  - the unit that comes back is no sales return for GST, so no credit note. It is checked as any return is (#401);
  - a challan worth more than ₹50,000 needs an e-way bill, which is #431.
- **Accepting a return with a refund is built** (#401): the move `RETURN_REQUESTED` to `RETURNED`, the record of the check in `orders.returned_lines`, the credit note, the units back on sale, the refund and the email. A cash order is accepted only once its cash is recorded.
- **An order's status changes only through `OrderStates.move`, and its amounts and lines never change after it is placed** (#133, #146).
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).

## Why

A shopper's phone arrived with a cracked screen, and they would rather have a whole phone than their money.
The shop has the cracked one back and has looked at it.
Now it must hold one more phone for this shopper, put back on sale whatever of the returned one can be sold, and tell the shopper, each exactly once.
It must give no money back and take the invoice back by no credit note, because nothing was un-sold.
A double click, a lost answer, a restart of the server, or two admins pressing at the same moment must not hold two phones, and must never also refund.

## One ticket is three

The replacement holds more than #401 did: a choice beside the refund, stock held for a second time, a new paper with a series of its own, its PDF and its row in the GSTR-1 export, a second parcel, and the emails.
That is three sessions of work, so it is split, as #151 was (delegated choice, 2026-12-29):

| Ticket | Builds | Depends on |
|---|---|---|
| **#403 (E14-11), this document** | The choice: an admin accepts the return with a replacement. The order moves to `REPLACEMENT_DUE`, the check of what came back is recorded, the replacement's units are held in stock, the returned units that passed go back on sale, and the shopper gets one email. No money moves and no paper is issued | #401 |
| **#434 (E14-13)** | The delivery challan: its number series for each financial year, issuing one for an order's replacement, its PDF, and its row in table 13 of the GSTR-1 export | #403, #158 |
| **#435 (E14-14)** | Shipping the replacement with a courier and a tracking number, which issues its challan and lets its units leave, and marking it delivered; their emails | #403, #434 |

The split keeps the paper and the parcel together: nothing can ship a replacement before #435, and #435 issues the challan in the same step that ships it.
Until #435 is merged, an order that waits for its replacement stays at `REPLACEMENT_DUE` with its units held, and its page says that the replacement waits to be shipped.
No real shopper meets that, because the shop opens only after all three (#186).

## A second parcel of the same order

**The replacement belongs to the order whose item came back** (delegated choice, 2026-12-29).
It gets no order of its own and no number of its own.

- Its paper is a challan that names the first invoice, and the first invoice belongs to this order.
- An order of its own would be an order of ₹0, which the rules of an order refuse: every order adds up to what was paid, and every invoice line is worth something.
- The shopper sees one order with its whole story: delivered, returned, a replacement on its way, delivered again.

Also possible: a new order with its own number, which the ticket asked about. It would carry no money, take no payment, and stand in the shopper's list as a second order that they never placed.

## The new status

`REPLACEMENT_DUE`: the shop accepted the return with a replacement, holds the replacement's units, and owes the shopper a parcel.

| From | To | Who | Note | Event |
|---|---|---|---|---|
| `RETURN_REQUESTED` | `REPLACEMENT_DUE` | Admin | none | `OrderReplacementDue` |

- **No move leads out of it yet.** #435 adds `REPLACEMENT_DUE` to `REPLACEMENT_SHIPPED` and on to `REPLACED`.
- **It is a status of the order, not of the payment.** The payment stays as it is: `CAPTURED` for an order paid online, `COD_COLLECTED` for one in cash.
- **It is under way** (`orders.is_under_way`, `Unfinished`): a shopper who waits for a parcel cannot delete the account (#167), as with any order not yet delivered.
- **It left the shop once,** so the daily check of #149 does not name its invoice (`InvoicesOfUnshippedOrders`).
- **It is no open cash order** (`orders.open_cash_orders`, #134): its cash was paid.

The event names the order, because an order is accepted at most once: `RETURN_REQUESTED` leads only to `RETURNED`, `REPLACEMENT_DUE` or back to `DELIVERED`, and the first two are never left for another return.

## The request

`POST /api/v1/admin/orders/{number}/return-replacement`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body is the one of #401's accept: the status that the page showed, the units of each line that passed the check, and a note:
  `{"from": "RETURN_REQUESTED", "unitsBack": [0, 1], "note": "The screen of the first is cracked, as the shopper said."}`.
- The answer is `200` with `{"number": "...", "acceptedAt": "..."}`. A repeat with the same key gets the same answer, also after the order moved on.

**A separate address, not a field of #401's,** because it is another move with another answer and other refusals, and a field that changes what an accept does would let one key mean two things.

`AdminReplacements.replace` does this, in this order:

1. **The status.** Any `from` but `RETURN_REQUESTED` is `409 illegal_transition`, before anything is read.
2. **The order.** No such number is `404 order_not_found`.
3. **The check.** `UnitsCheck.of`, as for #401: `400 units_back_invalid` or `400 write_off_note_needed`.
4. **A key that moved this order already** goes straight to step 6, which answers as the first press did or refuses the key. It holds no stock, so a repeat never holds a second replacement.
5. **The stock of the replacement.** `InventoryApi.reserve` holds every unit of every line of the order, as it was sold, for 30 minutes, under a key made from the order and the admin's key (`AdminReplacements.stockKeyOf`).
   - Too few units of any line: `409 replacement_out_of_stock`, and nothing changed. The admin can tell the shopper, and accept with a refund instead.
   - The order holds another replacement's stock already (`order_holds_stock`), because another admin is pressing at this moment: `409 replacement_in_progress`.
     When the order has moved on from the status that the page showed, it is `409 order_status_changed` instead, because nothing is in progress any more.
   - The key's stock was given back after an earlier refusal: `409 order_status_changed`, because that press is over. The page opens a new dialog with a new key.
6. **In one transaction:**
   1. **The move.** `OrderStates.move` from `RETURN_REQUESTED` to `REPLACEMENT_DUE`, by the admin, with the note and the key. It holds the order's row until the transaction ends. `order_status_changed` when somebody moved the order since, `move_key_reused` for a key of another move or with another note.
   2. **What passed the check.** For a new move, one row of `orders.returned_lines` for each line, as #401 writes them. For a repeat, the rows that the first press wrote: other units are `400 move_key_reused`.
   3. **The cash.** For an order in cash, its payment status is read under the move's lock: `COD_COLLECTED` goes on, `COD_PENDING` is `409 cash_not_recorded`, and the whole transaction is undone. As for #401, the shop sends a second unit only for an order whose money it holds.
   4. **The replacement.** One row of `orders.replacements` with the move and the reservation.
7. **When step 6 refused,** the reservation of step 5 is given back (`InventoryApi.release`), unless it is the one that `orders.replacements` names: a second press with the same key whose first press won holds the same reservation, and must keep it.
   If the release itself fails, the hold ends by itself after 30 minutes, when the sweeper gives the units back (#124).

So two presses at once with one key make one move and hold one reservation, and both get the same answer.
Ten keys at once make one move and hold one reservation: the other nine get `409 replacement_in_progress` at the stock, or `409 order_status_changed` at the move, and give back what they held.
"Replace", "Accept" and "Decline" at the same moment ask for the same row: exactly one wins, and a replacement that lost gives its units back.

**Why the stock is held before the move, and not by a listener after it:** an admin must learn at the press that the shop has no replacement to send, while the shopper can still be offered the refund.
A listener could only find it out later, and the order would wait for a unit that nobody holds.

**Why its stock is a second reservation of the same order:** inventory knows an order only by its id (#123).
The order's first reservation was consumed when the parcel left, so it holds no stock any more.
The rule that an order holds stock with one reservation at a time now counts only reservations that hold stock: `ACTIVE` and `COMMITTED` (`stock_reservations_one_per_order`).
Before, it counted every reservation that was not given back, also consumed ones, which hold nothing.
So a replacement is held for the same order, and no order ever holds stock twice at once.

## What follows the move

Three listeners of `OrderReplacementDue`, in `ReplacementsDue`, each with no transaction open, each safe to repeat:

| Listener | Does | A repeat |
|---|---|---|
| `order.hold_replacement_stock` | `InventoryApi.commit` of the replacement's reservation, so that the sweeper never gives it back | A committed reservation stays committed |
| `order.restock_replaced_order` | `InventoryApi.takeBack` of the order's first reservation with the units of each version that passed the check, as #401 does | A reservation that came back changes nothing |
| `order.replacement_due_email` | One email to the shopper, keyed `order.replacement_due/<order id>`; none for a shopper who deleted the account since (#167) | The outbox keeps the key once |

**Nothing asks for a credit note or a refund.** The listeners of `OrderReturned` (#401) never hear of a replacement, because it is another move with another event.
The first invoice stays as it is, and so does the payment.

**When the commit comes too late:** the reservation is held for 30 minutes, and the sweeper gives it back only 15 minutes after that (#124).
A commit that found it given back writes the error line `replacement_lost_its_stock` with the order and the reservation, for the alarm of #177, as `cash_order_lost_its_stock` does for a cash order.
#435 then finds no stock to send, and says so to the admin.

**The units that come back:** the first reservation moves from `CONSUMED` to `RETURNED` with one `RETURN` movement for each version with a unit back, exactly as for a return with a refund (#401).
The replacement's units are a reservation of their own, so the two never mix: the units back go on sale, and the units held for the replacement stay held.
The same code puts the units back for both (`ReturnedOrders.putBack`).

## The record of the replacement

`orders.replacements`: one row for each order that waits for, or got, its replacement.

| Column | Holds |
|---|---|
| `order_id` | The order, its primary key: one replacement for each order |
| `move_id` | The move to `REPLACEMENT_DUE`, unique |
| `reservation_id` | The replacement's reservation in inventory, unique |

| Rule | Says |
|---|---|
| `replacements_as_moved` | A row is written only for an order that is `REPLACEMENT_DUE`, and names that order's move to it |
| `replacements_hold_new_stock` | Its reservation is not the order's first one |
| `order_status_history_replacement_held` | Deferred, when the transaction ends: a move to `REPLACEMENT_DUE` has its row |

The running shop (`pk_app`) adds rows and reads them, and never changes or deletes one.
#435 records the replacement's parcel and challan beside it.

**The record of the check is #401's,** `orders.returned_lines`, because the item came back either way.
Its rules now hold for `REPLACEMENT_DUE` as for `RETURNED`: a row only for an order at one of the two, and a move to either has a row for every line, with a note when a unit is written off (`returned_lines_of_an_order_returned`, `order_status_history_return_checked`).

**The cash, as a second door:** `orders_cash_collected_when_replacing`, deferred, when the transaction ends: an order in cash at `REPLACEMENT_DUE` has its cash collected.
With `orders_cash_owed_when_returned` (#401), a cash order owes its cash back exactly when it is `RETURNED`, so a replaced one never does.

## The email

`ReplacementDueEmail` in `notification.api`, with the templates `email/replacement-due.txt` and `.html`:

- **Subject:** "We are sending a replacement for order PK2612-00042".
- "Your order PK2612-00042 is back with us, and we have accepted its return."
- "As you chose, we are sending you the same item again, at no charge. You keep what you paid, and nothing is refunded."
- "We email you again when it is on its way."
- Then the order's lines and "See your order".

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`):

- `allowedMoves` names `REPLACEMENT_DUE` beside `RETURNED`, for an order paid online and for one in cash whose cash is recorded (`AdminReturns.mayAccept`, the one rule for both).
- `returned` holds each line's units back and written off for `REPLACEMENT_DUE` too.

The order's page in admin (`/admin/orders/<number>`), beside "Accept the return" and "Decline the return":

- **"Send a replacement"** while `allowedMoves` holds `REPLACEMENT_DUE` and the order is `RETURN_REQUESTED`.
  It opens the dialog of #401 for a replacement: "Send a replacement for order PK2612-00042?".
  The same fields, each empty when the dialog opens: "Units back on sale" for each line, and the note for the shop when any is written off.
  Its words: the shopper chose a replacement of the same item; one more of each line is held in stock for it now; the payment and the invoice stay, nothing goes back and no credit note is issued; the shopper gets an email; it cannot be undone.
  After it, the page reloads its data and says "The return is accepted with a replacement." in a status region, which a screen reader reads out.
- **"Record the cash first":** for an order in cash whose cash is not recorded, the line of #401 stands, and neither button.
- **"What came back"**, as for `RETURNED`.
- **The badge** "Replacement coming", the word that the shopper reads too, as each status has one word on both sides.
- **"The return"** says "Accepted with a replacement of the same item at no charge. It is held in stock, and waits to be shipped.".
- **The record of changes** (#197) names the status "Replacement due".

A refusal shows its sentence from `explain.ts`.
`replacement_out_of_stock` reads "The shop has too few in stock to send a replacement now. The shopper can have a refund instead.".
`replacement_in_progress` reads "Somebody is accepting a replacement of this order just now. Please look at the order again.".
`replacement_in_progress`, `order_status_changed`, `illegal_transition` and `cash_not_recorded` load the page again, so the admin sees where the order stands now.

**No new look:** the dialog, its fields, its buttons and its status region are those that the admin's order page has already (#401), so the owner's approval of page designs (2026-12-29) is not needed for it.

## What the shopper sees

The order's page shows the badge "Replacement coming" and "We have your return, and we are sending you the same item again." under it.
The payment reads as it read before the return: "Paid online." or "Paid in cash on delivery.".
The invoice stays there to download, and no credit note is offered.

## The e-way bill meanwhile

#403 sends nothing anywhere, so it needs no e-way bill.
#435 ships a replacement as #149 ships a sale, with no e-way bill, until #431 refuses both a sale and a challan worth more than ₹50,000 without one.
All of them come before the shop opens.

## Edge cases

| Situation | What happens |
|---|---|
| One key twice, or ten times at once | One move, one record of the check, one reservation held, one return of the units, one email; every answer the first one |
| Ten keys at once | One move and one reservation; nine `409 replacement_in_progress` or `409 order_status_changed`, each giving back what it held |
| "Send a replacement", "Accept the return" and "Decline the return" at the same moment | Exactly one of the three; the others `409 order_status_changed`; no refund and no credit note unless the accept won; no units held unless the replacement won |
| Too few in stock for any line | `409 replacement_out_of_stock`; nothing changed; the admin may accept with a refund |
| A cash order whose cash is not recorded | `409 cash_not_recorded`; nothing changed, and the units held for it go back |
| A cash order whose cash is recorded | `REPLACEMENT_DUE`, its payment still `COD_COLLECTED`; nothing is owed |
| An order paid online | `REPLACEMENT_DUE`, its payment still `CAPTURED`; no refund |
| The same key with other units or another note | `400 move_key_reused`; nothing changed, and nothing held |
| The same key with other units, at the same moment as its first press | One wins; the other waits for the order's row, then gets `400 move_key_reused`, and keeps the units held, because by then `orders.replacements` names them |
| A key whose press was refused before | `409 order_status_changed`; nothing held |
| Every unit written off | The first reservation comes back with no movement; the replacement is held all the same |
| A listener fails, such as when inventory is away | The order stays `REPLACEMENT_DUE`; the event is handed to the listener again, which does its part once |
| The commit comes after the sweeper gave the units back | The error line `replacement_lost_its_stock`; #435 says that there is no stock to send |
| The server stops between the hold and the move | The units go back by themselves within 45 minutes; meanwhile another admin's press gets `409 replacement_in_progress` |
| The shopper deleted the account | Not possible while the return is asked for or the replacement is due (#167); a listener that finds no contact writes no email |
| An order that took a coupon | Its use stays used, and the replacement costs nothing either way |
| An order paid twice | The second payment went back by itself (#144); this one keeps the first |
| No such number | `404 order_not_found` |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked two.
The first, which papers, was settled on 2026-12-29 as a delegated choice with its sources (above, and the answer on #403).
The second and the choices made while designing it are delegated choices too, in [decisions.md](../../platform/decisions.md), "A replacement in place of a refund (2026-12-29)":

1. **A second parcel of the same order,** not a new order.
2. **Three tickets,** #403, #434 and #435, so that no session ships a replacement without its challan.
3. **The admin records the shopper's choice when accepting,** in a dialog of its own beside "Accept the return": the shopper asks by phone or email at launch, and may change their mind until the item is back.
4. **A replacement of a cash order waits for its cash,** as a refund does.
5. **The replacement's units are held at the press,** for the whole order, and committed by a listener.
6. **A second reservation of the same order,** with the rule of one reservation at a time counting only those that hold stock.
7. **A status of its own, `REPLACEMENT_DUE`,** in place of a mark on `RETURNED`, which is an end and whose rules say that the money goes back.
8. **A separate address,** `return-replacement`.

## What later tickets must do

- **#434 (the challan):** BUILT (2026-12-29): [issue-434-delivery-challan.md](issue-434-delivery-challan.md). A series `DC/26-27/000001` for each financial year, as the credit notes have `CN` (#157), with no invoice prefix allowed to be `DC`. `InvoiceApi.issueChallan(order)` issues one for an order whose invoice exists, with the lines of that invoice at their taxable value and no tax, the first invoice's number, and the reason "free replacement of goods sold on that invoice", safe to repeat. What Rule 55 lists, read in the rule itself. Its PDF beside the invoices' (#156, #388), and a third row in `docs.csv`, the challans counted for reasons other than a sale.
- **#435 (shipping the replacement):** BUILT (2026-12-30): [issue-435-ship-replacement.md](issue-435-ship-replacement.md). `REPLACEMENT_DUE` to `REPLACEMENT_SHIPPED` with a courier and a tracking number, as #149 ships a sale: a request of its own first under the order's lock, then the challan, the second parcel, `InventoryApi.consume` of the replacement's reservation, and the move; then `REPLACEMENT_SHIPPED` to `REPLACED` when it is delivered, each parcel marked by its own key. Units that the sweeper gave back (`replacement_lost_its_stock`) are held again by the ship step, or refused with `replacement_out_of_stock`. The shopper's page, the challan's download and the two emails.
  Its table test T6 shows that nothing lets an order leave `REPLACEMENT_DUE` before its replacement row in one transaction, so `replacements_as_moved` has no gap.
- **#431 (e-way bills):** the challan of a replacement worth more than ₹50,000, as a sale.
- **#158 (the export):** nothing for #403; #434 added the challans.
- **#174 (the review before launch):** read the email and the dialog.
- **#177 (alarms):** an alarm on `replacement_lost_its_stock`, and when one of the three listeners gives up.
- **E20-05 (self-service returns):** the shopper's own choice on the order's page; accepting stays the admin's.

## What is cut

- **The challan** (#434) and **the parcel** (#435).
- **An exchange for another item, any extra money, partial returns,** and a replacement of only some lines: a return is of the whole order (#401).
- **Changing a replacement into a refund** after it was accepted, and a second replacement of a replacement.
- **Undoing the move.**

## See also (do not follow recursively)

- [issue-401-accept-returns.md](issue-401-accept-returns.md) - accepting a return with a refund: the model of this ticket
- [issue-151-returns.md](issue-151-returns.md) - a return asked for, and declined
- [issue-123-stock-reservations.md](issue-123-stock-reservations.md) - reservations and the sweeper
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md) - shipping a parcel, which #435 follows
- [issue-157-credit-notes.md](issue-157-credit-notes.md) - the series that #434 follows
