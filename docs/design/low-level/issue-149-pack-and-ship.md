# E14-04 An admin packs an order, then ships it with a courier and a tracking number

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/order/`, `api/shipping/`, `api/invoice/`, `api/notification/`, `api/app/` and `web/`.**
Ticket: #149 (E14-04), part of epic #24.
Test plan: [../test/issue-149-pack-and-ship.md](../test/issue-149-pack-and-ship.md)

## Words used below

- **Move:** one change of an order's status, made only by `OrderStates.move` (#146), with a row of the order's history, its event and an audit entry.
- **Idempotency key:** a random id that a request carries, so that the same request sent twice, after a double click or a lost answer, is done once.
- **Courier:** a company that carries the shop's parcels (#148). An admin adds them at `/admin/couriers`, and hides one that the shop no longer books.
- **Tracking number:** the number that a courier gives a parcel, also called the AWB (air waybill).
- **Tracking link:** the courier's web page for one parcel, made from the courier's tracking page and the number (#148).
- **Shipment:** the shop's record that a parcel left with a courier and a tracking number. The shipping service keeps it.
- **GST invoice:** the paper that the tax law wants for each sale, with a number that runs without a gap in each financial year (#155).
- **Reservation:** the units of stock that an order holds (#123). It is `COMMITTED` once the order is confirmed, and `CONSUMED` once the parcel leaves: then the units are sold, and both the units on hand and the held units fall.
- **Ship request:** the order service's own record that an admin began shipping a packed order, with the courier and the tracking number. Once it exists, the order can only be shipped.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Lock:** a row that one transaction holds, so that every other one that wants it waits.
- **Trigger:** a rule in the database that runs by itself when a row is written.
- **Event and listener:** a note that something happened, saved in the transaction of the change, and code that acts on it after the change is saved, tried again until it succeeds (#68).
- **Job:** something the shop does again and again by itself, on one server at a time (`Job`, #67).

## What was already decided before this document

- **Shipping is manual at launch:** the shop books couriers itself, and an admin types the courier and the tracking number (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md), "Shipping: manual at launch").
- **The moves are in the table already:** `CONFIRMED` to `PACKED` and `PACKED` to `SHIPPED`, both by an admin, without a note (#146).
- **An admin may cancel until the order is shipped, and nobody after** (#146, #153).
- **The invoice is issued when the order is shipped,** with a number that the next invoice cannot take twice, and the same invoice again for a repeat (delegated on #155, 2026-12-25; the law's questions are asked there).
- **An issued invoice never changes,** and an order that is cancelled after its invoice needs a credit note (#157).
- **Services call each other only through their interfaces, and never while a transaction is open** (owner decision, 2026-09-13).
- **A link to a parcel is made from the courier's tracking page whenever it is shown,** so a corrected page mends the links of old parcels too, and a hidden courier is not offered for new parcels (#148).

## Why

Shipping is the step where four services meet, and where a mistake is the hardest to undo.
Once an invoice number is given, it exists for ever: a second number for the same parcel, or a number for an order that never left, has to be explained to the tax office.
Once the units leave, the shelf must say so, once.
So "ship" must do each of its steps exactly once, also after a double click, a lost answer, a restart of the server in the middle, two admins pressing at the same moment, or another admin cancelling the same order.

## Packing

`POST /api/v1/admin/orders/{number}/packing`, for an admin with the code of their authenticator app, as every address under `/api/v1/admin/`.

- The header `Idempotency-Key` is a new UUID for each confirm dialog that the page opens.
- The body names the status that the page showed: `{"from": "CONFIRMED"}`.
- The answer is `200` with `{"number": "...", "packedAt": "..."}`. A repeat with the same key gets the same answer.

`AdminPacking.pack` checks the table first (`illegal_transition` for any `from` but `CONFIRMED`, before anything is read), finds the order (`order_not_found`), and makes one move from `CONFIRMED` to `PACKED` through `OrderStates.move`.
Nothing else changes: the units stay held, and the money is untouched.
From then on the shopper can no longer cancel the order themselves (#137); an admin still can (#153).

## Shipping

`POST /api/v1/admin/orders/{number}/shipment`, with the header `Idempotency-Key`, and a body that names the status that the page showed, the courier and the tracking number:
`{"from": "PACKED", "courierId": "<the courier's id>", "trackingNumber": "1234567890"}`.

The answer is `200` with the order's number, when it was shipped, the invoice's number, and the parcel as the shopper sees it:
`{"number": "...", "shippedAt": "...", "invoiceNumber": "PK/26-27/000123", "shipment": {"courier": "Delhivery", "trackingNumber": "1234567890", "trackingLink": "https://...", "shippedAt": "..."}}`.
The part `shipment` is the same record as the one on the shopper's page of the order, so both pages and the answer name a parcel alike.

### The ship request comes first

The invoice is the step that cannot be taken back, and the move to `SHIPPED` is the step that decides.
They live in two services, so no transaction holds both.
If the invoice came first and an admin's cancel won the move a moment later, a cancelled order would have an invoice.

So before anything leaves the order service, `AdminShipping.ship` writes the **ship request**, one row of `orders.ship_requests` for the order, under the order's lock:

1. **The table.** Any `from` but `PACKED` is `409 illegal_transition`, before anything is read.
2. **The order.** No such number is `404 order_not_found`.
3. **The parcel.** `ShippingApi.checkParcel` refuses an unknown courier (`404 courier_not_found`), a hidden one (`409 courier_hidden`) and a tracking number that is not 1 to 40 tidy signs (`400 tracking_number_invalid`). It answers the number as a form tidies it.
4. **The invoice, before it is asked for.** `InvoiceApi.requireIssuable` refuses as `issue` would, for an order taxed from the order's state: `409 invoice_settings_incomplete`, `invoice_state_changed` or `invoice_numbers_used_up`. It issues nothing and holds nothing.
5. **The request.** In one short transaction: hold the order's row (`FOR UPDATE`, the same lock as every move); if the order is no longer `PACKED`, `409 order_status_changed`; else write the request with the key, the courier, the tracking number, the admin and the moment.

From then on the order moves only to `SHIPPED`.
An admin's cancel holds the same row first, and finds the request: `409 order_being_shipped`.
So of a ship and a cancel at the same moment exactly one wins, and a cancelled order never has an invoice, because the invoice is asked for only after the request is saved.

Steps 3 and 4 refuse before the request, so a refusal there leaves the order as it was: an admin may still cancel it, or fix the settings and try again.

### The four steps after it

With no transaction open, each step safe to repeat:

| Step | Call | A repeat |
|---|---|---|
| 1. The invoice | `InvoiceApi.issue`, with everything that the order stored (below) | The order's invoice comes back, the same number |
| 2. The shipment | `ShippingApi.record`, with the request's key, courier and number | The same key gives the same shipment |
| 3. The sale of the units | `InventoryApi.consume` of the order's reservation | A consumed reservation stays consumed, and nothing falls twice |
| 4. The move | `OrderStates.move` from `PACKED` to `SHIPPED`, by the admin who asked, with the request's key | The same key gives the same move |

The move publishes `OrderShipped` in its transaction, and the email follows from it.

**A failure after any step** leaves what the steps before it did.
The order is still `PACKED`, with its request, so nobody can cancel it.
The page shows that shipping began and did not finish, with a button that finishes it (below), and every step done already is done again as a repeat: the same invoice, the same shipment, the units sold once.
A failure of the invoice after the request (only when the settings changed in the moment between steps 4 and 5 above) answers its own code, and the request stays: an admin fixes the settings and finishes the shipping.

**The database is a second door** for the rule that decides:

| Rule | Says |
|---|---|
| `ship_requests_of_packed_orders` | A request is written only for an order that is `PACKED` |
| `ship_requests_order_once`, `ship_requests_key_once` | One request for an order; a key for one request |
| `order_status_history_shipping_began` | An order with a request moves only to `SHIPPED` |
| `order_status_history_shipped_as_asked` | A move to `SHIPPED` needs the order's request, and carries its key |
| `shipments_key_once`, `shipments_one_active_for_an_order` | One shipment for each key, and one parcel on its way for each order |

The running shop (`pk_app`) cannot change or delete a request or a shipment.

### Repeats and two admins at once

| What arrives | What happens |
|---|---|
| The same key again, with the same courier and number | The steps run again as repeats; the first answer |
| The same key with another courier or number | `400 move_key_reused`; nothing changes |
| Another key, with the same courier and number as the request | The same parcel: the steps run again as repeats, and the answer is the same. This is how "Finish shipping" works, and how two admins who typed the same parcel both see it shipped |
| Another key with another courier or number, while the order is `PACKED` | `409 order_being_shipped`; nothing changes |
| The same, once the order is `SHIPPED` | `409 order_status_changed` |
| Two presses at the same moment, with two keys and two parcels | The first to hold the order's row writes the request; the other gets `409 order_being_shipped` |
| Two at once with the same parcel | One request; both run the steps, which wait for each other inside each service: one invoice, one shipment, one sale, one move, and both answers are the same |

The move is always made by the admin who wrote the request, with its key, so the history names who began the shipping, and a second admin's press never makes a second move.

### What the invoice is asked for

`ShippingInvoice.of` builds `IssueInvoice` from what the order stored, and works nothing out:

- the number, the shopper's name and address as the order kept them, the shop's state that the order was taxed from, and the place of supply;
- each line of goods as it was sold: name, brand, choices, HSN code, GST rate, price, quantity, amount, discount, value and each tax;
- the delivery fee and the fee for cash, each as one line for each GST rate of the goods, and no line for a fee of nothing.

The order kept each fee with its value and taxes, but not its parts by rate.
So the fee is split again across the lines exactly as the quote split it (`Charge.partsOf`, the same pure code as `Charge.of`), the parts of each rate are added up, and their sums must be the fee's stored value and taxes to the paisa.
When they are not, the order is refused with an exception and no invoice: a mistake in the code, never a guess on an invoice.

## What follows the move

`order.order_shipped_email`, a listener of `OrderShipped` with no transaction open, writes one email, keyed `order.order_shipped/<order id>`:

- **Subject:** "Your order PK2612-00042 is on its way".
- The courier, the tracking number, and "Follow your parcel" with the tracking link. A courier without a tracking page has no link, and the email says to ask the courier with the number.
- For an order in cash: "Please keep ₹29,999 ready for the courier, in cash."
- The invoice's number, and that the invoice is on the order's page, where the shopper downloads it (#156). The email attaches nothing.
- The order's lines, as every email of an order shows them, and "See your order".

It reads the shipment from shipping and the invoice from invoice when it runs, so it shows the link as the courier's page makes it now.

## What the admin sees

The answer of one order for admins (`GET /api/v1/admin/orders/{number}`) gets two fields:

- `shipRequest`: the courier's id, the tracking number, who asked and when. Null until an admin began shipping.
- `shipment`: the courier's name, the tracking number, the tracking link and when it was recorded. Null until the order left.

`allowedMoves` follows the request: once shipping began, it holds only `SHIPPED`, and `refundIfCancelledPaise` is null, because no cancel is possible.

The order's page in admin (`/admin/orders/<number>`) shows its buttons from `allowedMoves`, beside "Cancel this order":

- **"Mark as packed"** while it holds `PACKED`. Its confirm dialog says that the shopper can no longer cancel it themselves once it is packed.
- **"Ship this order"** while it holds `SHIPPED` and no request exists. Its dialog asks for the courier, from the couriers that the shop offers, and the tracking number, and says that the GST invoice is issued and the shopper gets an email, which cannot be undone. Without both fields, "Ship the order" sends nothing and says what is missing. Without any courier offered, the button is replaced by a sentence and the link "Add a courier" to `/admin/couriers/new`.
- **"Finish shipping"** while it holds `SHIPPED` and a request exists: the page says when shipping began, with which courier and number, and that it did not finish; the button sends the same courier and number with a new key.
- Once shipped, the parcel has a part of its own, "The parcel", under the buttons: the courier, the number, and "Follow the parcel", which opens the courier's page in a new tab.

The page reads the couriers only while the order can be shipped.
The sentence of a shipping that began is written by the server, because it names a moment as people in India read it, and a browser may write a moment a little differently.

A refusal shows its sentence from `explain.ts`.
`order_status_changed`, `illegal_transition` and `order_being_shipped` also load the page again, so the admin sees where the order stands now.
After "Ship the order", `courier_hidden` and `courier_not_found` load it again too, so the list of couriers is the shop's list of now.
A refusal of the tracking number stands under its field, and the dialog stays open.
Without JavaScript the buttons cannot work, and a line says so.

## What the shopper sees

The answer of the shopper's own order (`GET /api/v1/orders/{number}`) gets `shipment`, once the order left: the courier, the tracking number, the link and when.
The order's page shows it under "Buy again", in a part of its own, "The parcel": "On its way with Delhivery, tracking number 1234567890.", and "Follow your parcel", which opens the courier's page in a new tab.
A courier without a tracking page has no link.
The shopper's copy of their data (#166) gets the part `shipments`: the courier, the tracking number and when, for each of their orders that left.

## The daily check

The job `invoices_of_unshipped_orders` runs once a day and names every invoice whose order did not leave the shop: an order that is not `SHIPPED`, `DELIVERED`, `RTO`, `RETURN_REQUESTED` or `RETURNED`.

- It reads every invoice, 500 at a time in the order of their numbers (`InvoiceApi.invoicesAfter`), and the status of their orders with one query for each page.
- An invoice younger than an hour is left out, because its shipping may still be at work.
- Each one found is an error line `invoice_without_shipped_order` with the invoice's number, the order's number and its status, for the alarm of #177. The run's count is how many it found.

In this design only a shipping that stopped after its invoice can leave one, and "Finish shipping" mends it.
The check is there for whatever nobody foresaw, such as a person who changed the database by hand.

## Edge cases

| Situation | What happens |
|---|---|
| The same key twice, or ten times at once | One request, one invoice, one shipment, one sale, one move, one email; every answer the first one |
| Ten keys at once, each with its own parcel | One request; nine `409 order_being_shipped` |
| A ship and an admin's cancel at the same moment | Exactly one wins; a cancelled order has no invoice, no shipment and its units back |
| `from` is not `PACKED` for a ship, or not `CONFIRMED` for a pack | `409 illegal_transition`, nothing read |
| The order was cancelled since the page showed it as packed | `409 order_status_changed` |
| No courier, no tracking number, a number of spaces or of 41 signs | `400` with the field; nothing changes |
| An unknown courier, a hidden one | `404 courier_not_found`, `409 courier_hidden`; nothing changes |
| The tax settings are incomplete, or the shop moved to another state | `409` with invoice's code before the request; the order can still be cancelled |
| A failure after the invoice, after the shipment, after the sale, or of the move | The order stays `PACKED` with its request; "Finish shipping" repeats every step done and does the rest, with the same invoice number |
| A courier hidden after the request | The request finishes with it: it was offered when the admin chose it |
| The courier's tracking page is corrected later | Every link shown from then on, in admin, on the shopper's page and in a later email, is the corrected one |
| A courier without a tracking page | The shipment has no link; the email and the pages give the courier's name and the number |
| A shopper, a stranger, or an admin without the code | `403`, `401` and `403`, as for every admin address |

## Questions on the ticket, and how they were settled

The ticket asked seven questions.
None moves money or touches the law, so each is a delegated choice ([decisions.md](../../platform/decisions.md), "Packing and shipping an order (2026-12-25)"):

1. **Is "packed" its own step?** Yes. The table of moves has it, and an admin's cancel of a packed order gives the units back as they are on the shelf (#153).
2. **What does an admin type?** The courier and the tracking number. Weight, boxes and a ship date are for an aggregator such as Shiprocket later (E20-02).
3. **Does the email attach the invoice?** No: it names the invoice and leads to the order's page, where the shopper downloads it after signing in (#156). An attachment would put a person's address into every mailbox it passes.
4. **What does the email say?** As above. The review of #174 reads it before launch.
5. **May an admin correct a mistyped tracking number?** Not in this ticket. It changes the shopper's link and needs its own history; it is a wish for a later ticket.
6. **Several orders at once?** No, unless the owner asks.
7. **A packing slip?** No, unless the owner asks. **Superseded on 2026-12-30:** the owner asked for one on #423, and #454 builds it ([issue-454-packing-slip.md](issue-454-packing-slip.md)).

When an invoice is issued was asked on #155 already, and is not asked again.

Settled while building it, also delegated:

8. **The ship request before the invoice,** so that the move cannot be lost to a cancel after the invoice. Also possible: the invoice first and a credit note when a cancel wins, which gives the tax office an invoice for an order that never left.
9. **"Finish shipping" sends the same parcel with a new key,** and the same parcel continues the request, rather than the page keeping the first key. Two admins who typed the same parcel then both see it shipped.
10. **The fee is split again as the quote split it,** and checked against what the order stored, rather than stored in parts at placing, which would change every order of the shop.

## What later tickets must do

- **#150 (delivered):** the move `SHIPPED` to `DELIVERED` adds `DELIVERED` to `shipments_status_known` and lets `pk_app` change a shipment's status. The shipment's `IN_TRANSIT` is what `shipments_one_active_for_an_order` counts.
- **#152 (back to the shop):** an RTO keeps its invoice and gets a credit note (#157 built its side). It is the first to ask for credit notes, so with it the daily check leaves out an invoice that a credit note answers (`InvoiceApi.creditNotesOf`). A parcel sent again after an RTO is a second shipment of the same order, which the partial index allows once the first is no longer `IN_TRANSIT`; the ship request stays one for each order and would need its own design.
- **#156 (the PDF), merged before this:** the invoice carries the day of the order and the way to pay, the email leads to the order's page, and the browser test downloads the invoice that shipping issued.
- **#177 (alarms):** an alarm on `invoice_without_shipped_order`.
- **E20-02 (Shiprocket):** books the parcel in `ShippingProvider`, and gives the tracking number back to the ship request in place of the admin's.
- **Later, if wanted:** correcting a tracking number, shipping several orders at once, a packing slip, and a tile of packed orders on the dashboard (#163).

## What is cut

- **Delivered** (#150), **returns** (#151), **parcels that came back** (#152) and **credit notes** (#157). The invoice's PDF is #156's.
- **Tracking from the couriers by themselves** (E20-02).
- **Correcting a shipment,** and shipping part of an order.
- **Weight, boxes, a ship date and a packing slip.**

## See also (do not follow recursively)

- [issue-146-order-state-machine.md](issue-146-order-state-machine.md) - the moves and `OrderStates.move`
- [issue-148-couriers-and-tracking-links.md](issue-148-couriers-and-tracking-links.md) - couriers and their links
- [issue-155-issue-invoices-gapless-numbering.md](issue-155-issue-invoices-gapless-numbering.md) - issuing the invoice
- [issue-153-admin-cancels-with-refund.md](issue-153-admin-cancels-with-refund.md) - the cancel that a ship races
- [issue-123-stock-reservations.md](issue-123-stock-reservations.md) - `consume`
