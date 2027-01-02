# E14-16 A packing slip to print

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2027-01-02), in `web/` only.**
Ticket: #454 (E14-16), part of epic #24.
Test plan: [../test/issue-454-packing-slip.md](../test/issue-454-packing-slip.md)

## Words used below

- **Packing slip:** one sheet of paper that goes into the box with the goods.
  It says where the parcel goes and what is in it, line by line, and never what anything cost.
- **Line:** one product of the order with its choices, such as "Galaxy A56, Black", and how many of it.
- **Replacement:** the same items sent again in place of a refund, once a return was accepted (#403, #435).
- **A4:** the usual paper size in India, 210 by 297 millimetres.
- **Print rules:** the part of a style sheet that counts only on paper (`@media print`, and in Tailwind the prefix `print:`).
  `@page` sets the paper's size and its margin, the empty border that a printer leaves.
- **Frame:** the admin's menu and, on a phone, the bar at the top, which stand around every admin page (#424).
- **Next step:** the box on the order's page with the one step that moves the order on (#424).

## What was already decided before this document

- **The owner said yes on 2026-12-30,** answering #423, new part 3: "Yes: one page with the address and what goes in the box, without prices" ([decisions.md](../../platform/decisions.md), "The look of admin: side menu and next step").
  This supersedes the line "no packing slip, unless the owner asks" of "Packing and shipping an order (2026-12-25)", because the owner asked.
- **The drawing of the pick** (board "New", part 3) shows the logo with the shop's name and "Packing slip", the order's number and the day it was placed beside the address, each line with a box to tick and how many, and the sentence "Put in the box with it: the GST invoice, printed when the order is shipped."
- **Look B of the order's page** ([issue-424-admin-orders-look.md](issue-424-admin-orders-look.md)): the box "Next step" with its title from `nextStepOf`, and the frame around every admin page.
- **Who may see an order:** only admins, through `GET /api/v1/admin/orders/{number}` ([issue-147-admin-order-list-and-detail.md](issue-147-admin-order-list-and-detail.md)).
- **A replacement is every unit of every line again** (#403): the stock of the replacement is "every unit of every line of the order, as it was sold", and it travels with a delivery challan (#434, #435).

## Why

Whoever packs an order needs to see, on paper beside the box, where it goes and what goes in.
The shopper, or whoever opens the box at home, can check what came against the same paper.
The paper never says what anything cost, because the box may be a present, or may be opened by somebody else in the house.

## What the admin does

1. On the order's page, the box "Next step" shows the link **"Print the packing slip"**, with a printer's sign, while a parcel is being made up:
   - the step is "Pack it" (the order is confirmed),
   - the step is "Give it to the courier, and ship it" (the order is packed),
   - or the step is "Ship the replacement".
   It stands under the sentence of the step, above its button, and is a link, not a button.
   It opens `/admin/orders/<number>/packing-slip` in the same tab.
2. The page shows the slip as it will stand on paper, with **"Print it"** and "Back to the order" above it.
   "Print it" opens the browser's own print window.
   Without JavaScript the page says to print with the browser's menu instead.
3. On paper only the slip is printed: no menu, no title of the page, no buttons.

## The page

`web/src/app/admin/orders/[number]/packing-slip/page.tsx`, inside the admin's frame and its `AdminFrame`.

### On the screen, above the slip (not printed)

- **Where you are:** Orders, then "Order PK2612-00042", then the page.
- **The title:** "Packing slip", or "Packing slip of the replacement".
  The quiet line under it: "What goes in the box of order PK2612-00042, and where it goes. It shows no price."
- **"Print it"** (the page's main button) and **"Back to the order"**.
- **How to use it,** in two sentences: "Tick each line as it goes into the box, and put the slip in with it." and, for the sale, "The invoice is made when you ship the order: print it then from the order's page, and put it with the parcel." or, for a replacement, "The delivery challan is made when you ship the replacement: print it then from the order's page, and put it with the parcel."
  The invoice or the challan must travel with the goods (Rule 138A(1) of the CGST Rules), and the drawing said so on the slip itself; on the screen it reaches the packer without telling the shopper what to do with papers they never see.

### The slip

One sheet, drawn for A4, as the drawing of the pick shows it:

```
[p] PolluxKart                                   Packing slip
                                                 (of the replacement)
Order PK2612-00042            Deliver to
Placed 22 December 2026       Priya Sharma
                              Flat 4B, Lotus Apartments
                              Gomti Nagar
                              Near the park
                              Lucknow 226010
                              Uttar Pradesh
                              Phone 98765 43210

What goes in the box                                 3 items
+--------+------------------------------------+----------+
| Packed | Product                            | How many |
+--------+------------------------------------+----------+
|  [ ]   | SAMSUNG Galaxy A56, Black          |    2     |
|  [ ]   | SPIGEN Clear Case                  |    1     |
+--------+------------------------------------+----------+

Something missing? Write to care@... or call 98765 43210, with the order number.
```

- **The shop:** the logo in its one colour form (`oneColour`, the form for paper, #354), and the shop's name from `SHOP_NAME`, in ink.
  At the right, "Packing slip", and under it "of the replacement" for a replacement.
- **The order:** its number, large, and "Placed" with the day in India, without the time.
- **Deliver to:** the name, the lines of the address as they stand on a parcel (`linesOf`, as the order's page shows them), and "Phone" with the number in two groups (`readablePhone`).
- **What goes in the box:** a table of three columns: "Packed" with an empty square to tick by hand, "Product" with the brand in small capitals before the name and its choices, and "How many", large.
  The brand stands on the same line as the name, so that most lines take one line on paper.
  At the right of the heading, how many items there are in all (`itemsIn(order.units)`, such as "3 items").
  The lines stand in the order of the order, which never changes.
  A replacement has the same lines and the same numbers, because it is every unit of every line again (#403).
- **Something missing?** The shop's customer care, from `sellerIfAny()` (#171): "Something missing? Write to <email> or call <phone>, with the order number."
  While admins have not typed the seller in, the line is left out, and the slip stays whole.

It never shows: an amount in rupees, a total, a tax, a discount or coupon, a fee, the way to pay or whether it is paid, the number of an invoice, a credit note or a challan, the shopper's account or email address, the history, the courier or the tracking number, and no picture.
The title of the tab is "Packing slip", and names neither the order nor a price.
The test plan looks for the signs of money in the whole page, also in what only a screen reader hears.

### On paper

- **`@page { size: A4; margin: 12mm; }`** in `globals.css`: the paper and its margin.
  It counts for every page of the shop that somebody prints, which is what an Indian printer holds anyway.
- **The frame's menu and bar** (`AdminMenu`'s `<header>`) are `print:hidden`, on every admin page.
- **`AdminFrame`** loses its room at the sides and its greatest width on paper (`print:max-w-none print:p-0`), so the paper's margin is the only one.
- **Everything above the slip** on this page is `print:hidden`.
- **The slip** loses its border, its round corners and its room inside on paper, so it fills the width between the margins.
- **A line never breaks across two sheets** (`break-inside-avoid`), and the heads of the table repeat at the top of a second sheet, which a browser does by itself for a table's `<thead>`.
- **An order of up to 10 lines fits one sheet,** even when every name takes two lines on paper.
  A browser test lays out an order of 10 such lines at the size of A4 inside its margins on every device, and Chromium prints it as a PDF of one A4 page.
  An order of more lines goes on to a second sheet with the heads again, and nothing is cut.
- **Colours:** the slip is ink on white, with its lines in the border colour, so it reads the same on a printer without colour.
- **A name, a brand or an address without spaces** breaks anywhere (`wrap-anywhere`), on the screen and on paper.

### Orders that have no slip

| The order | What the page says | Printed |
|---|---|---|
| Waits for its payment | "This order waits for its payment, so nothing is packed yet. Its packing slip is here once it is paid." | Nothing |
| Cancelled | "This order was cancelled, so nothing goes out and it has no packing slip." | Nothing |
| Its replacement is due, on its way or delivered | The slip of the replacement | The slip |
| Any other | The slip of the sale | The slip |

So a packer with an old link in a tab never prints a slip for an order that must not go out.
The page's own rule is `slipOf(order)` in `packing-slip/slip.ts`, which reads only the status.
The link on the order's page follows what the API allows (`MAY.printSlip` in `steps.ts`: packing, shipping, or shipping the replacement), so it shows exactly while a parcel is being made up; the page itself still opens afterwards, to print again what went out.

## Who may open it

- **Only admins.** The page reads the order from `GET /api/v1/admin/orders/{number}`, the same answer as the order's page, which the API gives to admins only.
  A visitor who is not signed in is sent to sign in, and comes back to the slip after it (`PageFailed`, `/login?next=...`).
  A shopper reads "We could not find this page", with status 404, as on every admin page.
  An admin without their second step (the code of their app) is sent to type it.
- **A number that no order has** answers "not found", with status 404, at once: the page has no loading state above it, as the order's page has none (#147).
- **Nothing new in the API.** The admin's answer already names each line's brand, name, choices and quantity, the address with its phone, the status, and the units.
- **Nothing is written.** Printing changes nothing of the order, so no history entry is kept, as reading an order keeps none.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The API does not answer | The page says what went wrong, with the reference and "Try again", and nothing to print |
| The seller's details are not typed in, or their read fails | The slip without the line "Something missing?" |
| A line without choices | Its name alone, without a comma |
| A very long name, or one without spaces | It breaks inside its cell; the page is never wider than a phone |
| 20 lines | Two sheets, the heads again on the second, no line cut in half |
| A phone | The slip on the screen in one column, as wide as the phone; printing from a phone works the same |
| Printed twice | The same paper; nothing is kept |

## Questions on the ticket, and how they were settled

As delegated choices (2027-01-02) in [decisions.md](../../platform/decisions.md), "The packing slip (2027-01-02)".

1. **A page for the browser's "Print", or a PDF from the API?** A page for printing.
   A slip holds no tax and needs no number of its own, so nothing has to be kept or numbered, and the API needs nothing new.
   Also possible: a PDF made by the API as the invoice is (#156), which would add a template, a printer, a store and a download for a paper that nobody keeps.
2. **Does a replacement get a slip of its own?** Yes: the same page with the replacement's lines, titled "of the replacement", while the replacement is due, on its way or delivered.
   Its lines are those of the sale, because a replacement is every unit of every line again (#403).

Settled while building it:

3. **Where the link stands:** in the box "Next step", while the step is packing, shipping, or shipping the replacement.
   The ticket proposed "The parcel" too, once the order is packed; that box shows only once a parcel left the shop, when the box is closed, so the link stays in "Next step", where the parcel is made up.
4. **A link, not a button,** so it is plainly a way to another page, and the older browser tests that list every button of the order's page stay as they are.
5. **The how-to stands on the screen, not on the slip:** "tick each line" and "print the invoice then" are for the packer, and the shopper reads the slip.
6. **Customer care on the slip,** when the seller is typed in: whoever finds something missing knows whom to tell.
   No returns rule and no days are named there: those are the legal pages' (#170).
7. **No pictures of the products:** a picture costs ink and room on the sheet, and the brand, name and choices say what to take from the shelf.

## What later tickets must do

- **Shipping several orders at once** (new part 2 of #423, not at launch) may print one slip for each of them from the same parts.
- **A courier's label or a barcode** would be a page of its own; the slip stays as it is.

## What is cut

- Labels for couriers, barcodes, and slips for several orders at once (the ticket's scope).
- A number or a history of slips: nothing is kept.
- A slip in Hindi.

## See also (do not follow recursively)

- [issue-424-admin-orders-look.md](issue-424-admin-orders-look.md)
- [issue-149-pack-and-ship.md](issue-149-pack-and-ship.md)
- [issue-435-ship-replacement.md](issue-435-ship-replacement.md)
- [../../platform/decisions.md](../../platform/decisions.md), "The packing slip (2027-01-02)"
