# Test plan: E14-16 A packing slip to print

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2027-01-02), every row passed.**
Ticket: #454 (E14-16).
Design: [../low-level/issue-454-packing-slip.md](../low-level/issue-454-packing-slip.md)

## Words used below

- **Slip:** the packing slip, the one sheet that goes into the box with the goods.
- **Print media:** what a browser uses when it prints; a test can ask for it on the screen (`emulateMedia`), and Chromium can print a page to a PDF file (`page.pdf`).
- **Stand-in API:** the component tests' fake of the API, which answers only what a test told it, and fails the test on any other call.
- **Digest:** the code inside the error that Next.js throws to send a browser elsewhere, or to answer "not found".

## The flow

- **`GET /admin/orders/<number>/packing-slip`:** a page of the website, which reads `GET /api/v1/admin/orders/{number}` and, for an order that has a slip, `GET /api/v1/seller`.
  It writes nothing, so there is no table to read back, and no concurrency or replay to test: two admins who print the same slip get the same paper.
- **The link "Print the packing slip"** in the box "Next step" of the order's page leads there.
- **Fixtures:** in the component tests, answers of the stand-in API typed as the API's description has them; in the browser test, products put on sale and ordered through the admin's and the shopper's real addresses (`onSale`, `sell`, `ordered`).

## The acceptance criteria of the ticket

| Criterion | Tests |
|---|---|
| An admin prints the slip from the order's page | W3, W9, B1 |
| It fits one A4 sheet for up to 10 lines | W8, B2 |
| It shows no price, no total, no GST and no way to pay | W2, B1 |
| Only admins open it | W7, B1, B3 |

## The website (Vitest)

In `web/src/app/admin/orders/[number]/packing-slip/page.test.tsx` unless named.

- **W1:** an order to pack, in cash with a coupon, of two lines (one without choices), to an address with every line: the slip names the shop, "Packing slip", "Order PK2612-00042", "Placed 30 December 2026", the address line by line with "Phone 98765 43210", a table "What goes in the box" with the heads Packed, Product and How many, each line with an empty square that a screen reader does not hear, its brand in capitals, its name with its choices, and how many, "3 items", and the customer care's email and phone.
- **W2:** a replacement of an order with an invoice and a credit note: no sign of rupees, no amount of the answer written either way, no coupon code, no invoice, credit note or GSTIN number anywhere in the page's HTML, also in what only a screen reader hears; no word of money or payment in its text; no picture; no link and no name of a paper on the slip itself; the tab's title is "Packing slip", and its description names no price.
- **W3:** where you are (Orders, the order), the title, the quiet line "It shows no price", the two sentences of how to use it, "Back to the order", and the sentence shown only without JavaScript; "Print it" opens the browser's print window once; everything above the slip is `print:hidden`, and the slip is not, and loses its border and room on paper.
- **W4:** an order whose replacement is due, on its way or delivered has "Packing slip of the replacement", "of the replacement" on the slip, the sale's lines and units, and the challan's sentence in place of the invoice's; a packed, shipped, delivered, returned or come-back order, or one whose return was asked for, keeps the sale's slip.
- **W5:** an order that waits for its payment, and a cancelled one, say why they have no slip, with no slip, no table, no button and "Back to the order"; who sells is not even read.
- **W6:** while who sells is not typed in, and when its read fails, the slip is whole without "Something missing?", and the failed read is written down.
- **W7:** a visitor who is not signed in is sent to sign in with the slip's address to come back to; an admin without their code to type it; a shopper (`forbidden`) and a number that no order has get "not found"; an API that does not answer gives the page of a failure with its reference, and nothing to print.
- **W8:** `globals.css` holds `@page` of A4 with a margin of 12 mm; every line of the table keeps to one sheet (`break-inside-avoid`); the slip is ink on white; the admin's menu is `print:hidden`, and `AdminFrame` loses its room and its width on paper (`AdminMenu.test.tsx`).
- **W9:** "Print the packing slip" stands in "Next step", under the step's sentence, for an order to pack and to ship, and leads to the slip; none once no parcel is made up; the rule is true for packing, shipping and shipping the replacement only (`page.next-step.test.tsx`, `steps.test.ts`).
- **W10:** the server builds the page with the heading "Packing slip" and the tab "Packing slip | PolluxKart"; a number that no order has answers 404 (`tests/addresses.test.ts`).

## The whole shop (`web/e2e/admin-packing-slip.spec.ts`)

Each on the phone, the iPhone and the laptop.

- **B1:** a shopper orders a charger in cash; the admin finds "Print the packing slip" in "Next step" beside the one button "Mark as packed", opens the slip, and reads the address and the line with its quantity, without a price; the slip is never wider than the screen; "Print it" opens the print window; in print media only the slip shows, over the whole width; once the order is packed the link is still there; the shopper who ordered it gets 404 at the slip's address.
  The page is looked at (axe and the size of what a thumb presses) on the order's page and on the slip.
- **B2:** an order of 10 lines, each with a name long enough to take two lines, laid out at the size of A4 inside its margins in print media: every line is taller than one line of text, and nothing goes past the sheet; Chromium prints it as a PDF of one A4 page.
- **B3:** a visitor who is not signed in is led to sign in, with the slip's address to come back to.

## When something fails

| Dependency | What the admin gets | Test |
|---|---|---|
| The API does not answer, or fails | The page of a failure with its reference and "Try again", and nothing to print | W7 |
| The seller's read fails | The slip without "Something missing?" | W6 |
| The API refuses: signed out, no code, not an admin, no such order | Sign in, type the code, or "not found" | W7, B1, B3 |

## Seen failing

Every new test ran alone first and passed, and then every older test file of the order's page and of the admin's menu.
Then 47 planted mistakes in the website, one at a time in a throw-away copy of the branch.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.
The run began with a copy without a mistake, and nothing failed in it.

- **46 made a test fail at once:** a slip for an unpaid or a cancelled order, a replacement with the sale's slip, title or sentence, each part of the slip left out or changed (the name, the phone, the day, the brand and its capitals, the quantity, the count of items, the tick box and its border, the care line), a price on a line, the tab naming a total, the slip's address, signing in leading elsewhere, who sells read for an order without a slip, every print rule (the menu, the frame, the top of the page, the slip itself, its border, a line across two sheets, the paper's size and margin), the button that does not print, the sentence for a browser without JavaScript, and each rule of the link and the link itself.
- **1 could not fail:** the printer's sign in the link without `aria-hidden`, because the icons' library (lucide) writes `aria-hidden="true"` on every icon by itself, so the page stays the same.

## Seen in a real browser

The shop ran in containers on the laptop, from this branch, with an empty database.
Photos on a laptop showed the link under the step "Pack it", the page with the slip, and the slip at the size of A4 in print media: an order of 10 lines, one of them a name of 120 signs without a space, filled about nine tenths of the sheet.

The browser tests then ran on the phone, the iPhone and the laptop, one after the other.
B1 and B3 passed on all three, and B2 on the iPhone.
On the two devices with Chromium, B2 failed at the PDF: two pages.
The PDF showed the whole page with the screen's look: the test had set the media back to "screen" before it printed, and Playwright then prints with the screen's rules on purpose.
The test now takes its choice of media back (`media: null`), as a browser without a test does.
The photos also showed the slip in the middle of the room on a laptop while everything above it stands at the left; it stands at the left now too.

**An older bug of the shop, found on the way.**
The photos of the phone never came: their order has one product whose name is 120 signs without a space, as long as the catalog allows, and the shopper's "Place order" could never be pressed.
The checkout wrote a product's name to break only between words (`break-words`), so the name kept its whole width, the column of lines grew with it, and on a phone that column lay over the button.
A new browser test in `e2e/checkout.spec.ts` buys such a product on every device and looks at the cart, the checkout, the confirmation and the order's page; before the fix it failed at the first of them, the cart, 831 pixels wider than the phone.
The cart, the checkout and the lines of an order (the confirmation, the shopper's and the admin's order page) now break such a name anywhere when they must (`wrap-anywhere`).

The full light check then found one pair of colours that its list did not name, the slip's ink (`foreground`) on the card; the slip takes the card's own ink now (`card-foreground`), a pair that the list names.

The last run, with both fixes: photos on the phone and the laptop, each page as wide as its screen and each PDF one A4 page; then B1, B2 and B3, and both tests of `e2e/checkout.spec.ts`, passed on the phone, the iPhone and the laptop.

## Not covered, and why

- **The browser's own print window and a real printer:** a test cannot see them; B1 stands in for the window, and B2's PDF is what Chromium's "Save as PDF" makes.
- **Safari's PDF:** only Chromium makes one for a test; B2 lays the slip out at the size of A4 on the iPhone too.
- **Courier labels, barcodes and slips for several orders:** cut by the ticket.
