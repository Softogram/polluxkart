# E14-12 The e-way bill of a parcel worth ₹50,000 or more

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-30), in `api/order/`, `api/app/` and `web/`.**
Ticket: #431 (E14-12), part of epic #24.
Test plan: [../test/issue-431-e-way-bills.md](../test/issue-431-e-way-bills.md)

## Words used below

- **E-way bill:** a permit that the seller makes on the government's e-way bill portal before goods of a high value travel (Rule 138 of the CGST Rules, 2017).
  The portal gives it a number of twelve digits, the *e-way bill number*.
- **Portal:** the government's website for e-way bills.
- **Part A and part B:** the two halves of an e-way bill.
  Part A says what travels, from whom, to whom and on which paper; the seller fills it in.
  Part B says which vehicle carries it; the courier fills it in.
- **Consignment value:** the value that decides whether goods need an e-way bill, as Rule 138 defines it (below).
- **Delivery challan:** the paper that goes with goods that leave the shop without being sold, here a replacement (#434).
- **Ship request:** the row that an admin's press writes first, under the order's lock, before anything that cannot be taken back (#149, #435).
- **Idempotency key:** a random id that the admin's page sends with each press, so a second press after a lost answer is the same press, not a new one.
- **Second door:** a rule that the database keeps too, so a mistake in the code cannot break it.

## What was already decided before this document

- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md): how a sale ships: the ship request first, then the invoice, the parcel, the sale of the units and the move to `SHIPPED`, each once.
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md): how a replacement ships, the same way, with a delivery challan.
- [issue-434-delivery-challan.md](issue-434-delivery-challan.md): the challan lists the goods at their taxable value and charges no GST, and leaves the e-way bill to this ticket.
- The owner, 2026-12-29, on #403: the shop has no chartered accountant, and a question of GST is settled by "what is correct and the market accepts".
- The owner's go-ahead for this work, 2026-12-20: "yes merge all of them and continue on next task with rules for sessions".

## Why

The shop sells electronics, so one order can be worth more than ₹50,000.
Goods of that value travel only with an e-way bill, for a sale and for a replacement alike.
A parcel without one can be held on the road, and the shop fined.
Until now an admin recorded a courier and a tracking number, and nothing said that the e-way bill was made.

## What the law asks

Read on 2026-12-30 in [Rule 138 of the CGST Rules](https://cbic-gst.gov.in/ewaybill-rules.html), and in CBIC's leaflet [Electronic Way Bill in GST](https://www.gstcouncil.gov.in/sites/default/files/2024-02/electronic-way-bill-050819.pdf).
CBIC is the government's board for GST and customs.

- **Who and when (Rule 138(1)):** before goods of a consignment value of more than ₹50,000 move, the registered person who causes the move fills in part A on the portal.
  This holds for a supply and "for reasons other than supply", so for a replacement too.
- **What counts (the explanation to Rule 138(1)):** the value of the goods declared in the invoice, the bill of supply or the delivery challan, with the central tax, the state tax, the integrated tax and the cess charged, and without the value of goods exempt from tax.
- **Below the limit:** a seller may make one anyway.
- **The courier (Rules 138(2) and 138(3)):** part B, the vehicle, belongs to whoever carries the goods.
  A seller may let the courier fill in part A too.
- **Inside one state (Rule 138(14)(d)):** a state may exempt goods that stay inside it.
  That is how some states ask for an e-way bill inside them only from a higher value.
  The rule gives a state no way to ask for one below ₹50,000, and a parcel to another state always needs one above it.
- **On the road (Rule 138A):** the goods travel with their invoice or challan and with the e-way bill or its number.
- **A mistake:** an e-way bill can be cancelled on the portal within 24 hours, and not changed.

Tables of the states' limits, published by tax publishers, list the shop's own state at the same ₹50,000 for goods inside it.
Its notification itself could not be read on 2026-12-30.
The private notes of the business name the state and these sources, because this repository is public and does not say where the shop is.
The choice below does not depend on them: no state asks for an e-way bill below ₹50,000, so a limit of ₹50,000 is never too high, and a state that asks only from more inside it makes the shop ask for one that it could have skipped, which breaks no law.

## The limit, in one setting

One row, `orders.eway_bill_rule`, holds `from_paise`: from what consignment value, tax included, a parcel needs an e-way bill.
It starts at ₹50,000, and the database refuses a value outside ₹1 to ₹50,000.
The shop's code reads it, and so do the database's rules, so there is one number for both doors.
Only a migration changes it: the shop's own database role may read the row, and never write it.

- **One number for every parcel,** never above ₹50,000, because the shop cannot ask less than the law of a parcel to another state.
  If the shop's state ever asks for e-way bills inside it only from a higher value, parcels that stay inside the state could get a second setting; until then, one number is right for both.
- **From ₹50,000 itself, not from one paisa more,** though the rule says "more than".
  A parcel of exactly ₹50,000 with an e-way bill breaks no law, and one held on the road costs far more than a few minutes on the portal.

## The consignment value of each parcel

- **A sale:** the order's total, which its invoice prints: the goods, the delivery fee and the fee for cash, GST included, after any coupon.
  The law counts what the invoice declares as the value of the supply, and counting the fees too errs on the safe side.
  The shop sells only taxable goods, so nothing is left out as exempt.
- **A replacement:** its challan prints the goods at their taxable value, with no GST, because nothing is sold.
  The shop counts the same goods with the GST that the order's invoice charged for them: the taxable value and the tax of every line, after any coupon, and without the fees.
  That is never less than the challan's value, so a replacement whose challan says ₹45,000 and whose goods sold for ₹53,100 travels with an e-way bill.
  An officer on the road may well value the goods so, and the rule names the tax among what counts.

Both values are read from the order's rows, which never change after it was placed.

## The e-way bill number

- Twelve digits, as the portal gives them.
  Spaces, dashes and brackets are taken out first, as for a pincode, so a number copied with them is accepted; anything else is `eway_bill_number_invalid`.
- An empty field is no number.
- **One number, one parcel:** a number that another parcel of any order already names is `eway_bill_number_used`.
  A sale and its replacement are two papers, so they need two e-way bills.
- **Taken also below the limit,** because the law allows one there; the admin's page offers the field only when the parcel needs it.

## Shipping with it

Both ship steps, `AdminShipping` (a sale) and `AdminReplacementShipping` (a replacement), take the number beside the courier and the tracking number, and treat it the same way.

1. **Before the request,** after the courier and the tracking number are checked, and before the invoice or the challan is checked:
   - a number that is not twelve digits is `eway_bill_number_invalid`;
   - a parcel whose consignment value is at least the limit, with no number, is `eway_bill_needed`.

   Both refuse before anything is written, so the order can still wait, be packed again or be cancelled.
2. **The request** holds the number, or none.
   A number already in use is refused there, under the order's lock, as `eway_bill_number_used`, and nothing is written.
3. **The same parcel is the same courier, the same tracking number and the same e-way bill number** (or none on both).
   A press that asks for the same parcel continues a request, whatever its key, as before.
   A press with another number is another parcel: `move_key_reused` with the request's key, `order_being_shipped` with another key while the order waits, and `order_status_changed` once it left.
4. **The limit is not asked again once the request is written.**
   The request decides what leaves, so a shipping that stopped halfway finishes with the number it began with, also if a migration changed the limit since.
5. Nothing after the request changes: the invoice or the challan, the parcel, the units and the move are as #149 and #435 made them.

"Finish shipping" on the admin's page sends the request's courier, tracking number and e-way bill number, so it always asks for the same parcel.

## What is kept

- `orders.ship_requests.eway_bill_number` and `orders.replacement_ship_requests.eway_bill_number`: the number, or null for a parcel that was asked without one.
  Requests written before #431 have none; the live shop has none, because it has not opened.
- `orders.eway_bill_numbers`: every number that a request names, once, with its order.
  Its key makes "one number, one parcel" hold across both tables, also when two admins press at once.
- `orders.eway_bill_rule`: the limit.

Nothing of it leaves the order service, and the shopper never sees it.
A deleted account keeps its orders, and so their numbers, as it keeps its invoices.

## The database is a second door

- `ship_requests_eway_bill_number_digits` and `replacement_ship_requests_eway_bill_number_digits`: a number is twelve digits.
- The triggers `ship_requests_with_eway_bill` and `replacement_ship_requests_with_eway_bill`, after each new request, refuse one without a number when its consignment value is at least the limit (`ship_requests_eway_bill_needed`, `replacement_ship_requests_eway_bill_needed`), and write its number into `orders.eway_bill_numbers`.
  They run after the request's other rules, so an order at the wrong status hears that first.
- `eway_bill_numbers_pkey`: one number, one parcel.
- `eway_bill_rule_one_row` and `eway_bill_rule_from_range`: one limit, from ₹1 to ₹50,000.
- The shop's role cannot change the limit, nor change or delete a number once written.

## What the admin sees

- **The API:** the admin's answer of an order gains `consignment`, `{valuePaise, ewayBillNeeded}`, for the parcel that may be shipped next: the sale's while the order is packed, the replacement's while it is due.
  It is null while no ship move is allowed, so no other order costs a query more.
  `shipRequest` and `replacementShipRequest` each gain `ewayBillNumber`.
  The body of both ship addresses gains `ewayBillNumber`, which may be left out.
- **The dialogs "Ship the order" and "Ship the replacement":** when `ewayBillNeeded`, a field "E-way bill number" follows the tracking number, with the parcel's value: "This parcel is worth ₹53,100 with GST, so it needs an e-way bill. Make it on the e-way bill portal first, then type its twelve digits."
  Otherwise the dialog is as before.
- **"Finish shipping":** its sentence names the e-way bill number too, when the request has one.
- **The parcel on the admin's page:** "E-way bill" and the number, under the tracking number, for each parcel that has one.
  The shopper's page shows nothing of it.

No new look: one field in a dialog that exists, and one line in a part that exists.

## Refusals that the admin's page explains

| Code | Status | Field | What the page says |
|---|---|---|---|
| `eway_bill_needed` | 400 | E-way bill number, or above the page when the dialog did not ask, which then loads the order again | This parcel needs an e-way bill. Make it on the e-way bill portal, then type its number. |
| `eway_bill_number_invalid` | 400 | E-way bill number | An e-way bill number has twelve digits. Please type it as the portal shows it. |
| `eway_bill_number_used` | 409 | E-way bill number | Another parcel has this e-way bill number already. Please check the number on the portal. |

## Edge cases

- **A number typed for a parcel below the limit:** checked and kept, as one above it.
- **Two admins at once with one number, for two orders, or for the sale of one and the replacement of another:** one request is written; the other hears `eway_bill_number_used`.
- **Two presses at once on one order with the same number:** one request, and both answers say the same, as before.
- **A wrong number of twelve digits:** the shop cannot know.
  Once the request is written, the parcel leaves with it, as with a wrong tracking number (#149).
  The admin cancels the wrong e-way bill on the portal within 24 hours; correcting a parcel's details is a later ticket.
- **A shipping refused after its request,** for an invoice that cannot be issued: the request keeps its number, and the same parcel finishes it once the settings are mended.
- **A sale and then its replacement:** two numbers, because the second paper is a challan.
- **An order of many units:** they travel in one parcel, with one tracking number, so the whole order counts.

## Questions on the ticket, and how they were settled

- **Which state's limit applies inside the shop's state** (smaller, settled with the recommended option): ₹50,000, which the published tables give the shop's state for goods inside it, and which is the law's for goods to another state.
  One setting, never above ₹50,000, which is right whatever the state asks inside it. Delegated choice, 2026-12-30.
- **What the shop's courier asks:** the repository names no courier contract, and couriers are added by an admin.
  The e-way bill is the law's, so the shop asks for it whatever a courier asks.
- **What counts as the value:** settled above, and recorded as delegated choices in [decisions.md](../../platform/decisions.md).

## What later tickets must do

- **Making the e-way bill from the shop,** through the portal's API, comes later (out of scope here).
  It needs the shop's login on the portal, which is the owner's account.
- **Correcting a parcel's details** after its request, such as a wrong tracking number or e-way bill number.
- **Printing the number on the invoice or the challan,** if a courier asks for it: the law asks only that they travel together.

## What is cut

- Part B, the vehicle, which the courier fills in.
- How long an e-way bill stays valid, and making it again for a parcel that waits too long.
- Cancelling an e-way bill from the shop.
- Any change to the invoice, the challan, their PDFs or the shopper's emails.

## See also (do not follow recursively)

- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md)
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md)
- [issue-434-delivery-challan.md](issue-434-delivery-challan.md)
- [../../platform/decisions.md](../../platform/decisions.md), "E-way bills (2026-12-30)"
