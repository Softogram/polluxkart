# Test plan: E14-16 A packing slip to print

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2027-01-02).**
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

## Not covered, and why

- **The browser's own print window and a real printer:** a test cannot see them; B1 stands in for the window, and B2's PDF is what Chromium's "Save as PDF" makes.
- **Safari's PDF:** only Chromium makes one for a test; B2 lays the slip out at the size of A4 on the iPhone too.
- **Courier labels, barcodes and slips for several orders:** cut by the ticket.
