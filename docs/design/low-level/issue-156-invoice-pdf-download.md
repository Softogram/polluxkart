# E15-03 The invoice as a PDF, and its download

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/invoice/`, `api/order/` and `web/src/components/orders/`.**
Until orders are shipped (#149), nothing issues an invoice, so no shopper sees the button yet.
Ticket: #156 (E15-03), part of epic #25.
Test plan: [../test/issue-156-invoice-pdf-download.md](../test/issue-156-invoice-pdf-download.md)

## Words used below

- **PDF:** a file that looks the same on every screen and on paper.
- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **CGST and SGST, or IGST:** GST in two halves when the goods stay in the shop's state, or in one part when they go to another one.
- **Rule 46:** the rule of GST that lists what an invoice must say.
- **Place of supply:** the state that the goods go to.
- **HSN code:** the tax office's number for a kind of goods.
- **Template:** a page with gaps, which the program fills with the values of one invoice.
- **SHA-256:** a fingerprint of a file. Another file, also one with a single other letter, has another fingerprint.
- **Store:** where the files lie. On a server a private bucket (a folder at Amazon), on your own machine a folder.
- **Event:** a note that one part of the program leaves for others, saved with the change it tells of, and tried again until it was worked on.
- **Script:** the letters of a language, such as Devanagari, in which Hindi is written.
- **Shaping:** letters that change their form or place beside others, as they do in every script of India.
- **Base64:** a way to write any file with letters and digits only.

## What was already decided before this document

- **An invoice copies everything that it says when it is issued,** and never changes afterwards ([issue-155](issue-155-issue-invoices-gapless-numbering.md)).
- **The PDF comes from an HTML template,** so an accountant can read it: Thymeleaf fills it, and OpenHTMLtoPDF makes the PDF ([stack.md](../../platform/stack.md)).
- **It lies in a private store with its SHA-256,** and goes out only through an address that checks who asks ([invoice](../../services/invoice/README.md)).
- **The logo is the power p in one dark colour** ([issue-354-logo.md](issue-354-logo.md)).
- **The colours and the fonts of the shop are fixed** (owner decision, 2026-09-13).
- **Services are independent** (owner decision, 2026-09-13): order may ask invoice, and invoice never asks order.

## Why

A shopper needs the invoice for a warranty, and GST wants the shop to give one with every sale.
An invoice holds somebody's name and address, so nobody but its buyer and the shop's admins may read it.

## The way of an invoice

1. **It is issued** (#155), and its event `InvoiceIssued` is saved in the same transaction.
2. **`MakeInvoicePdf` hears of it** and makes the PDF: reads the invoice, fills the template, stores the file under its SHA-256, and writes the SHA-256 down.
3. **Somebody asks for it.** The API reads the file, compares it with the SHA-256, and hands it out.

**Shipping never waits for the PDF.** When the store does not answer, the invoice stands, and the event is tried again, eight times in about two hours.
**A download heals what is missing.** When an invoice has no PDF yet, whoever asks first makes it, so an event that gave up needs nobody's help.

## One PDF for one invoice, for ever

- **The same invoice gives the same bytes.**
  A PDF usually says when it was made, and has a random id. Here both come from the invoice.
  So two that make it at the same moment make the same file, under the same name.
- **The table takes one row for an invoice.** The first one stays, and everybody hands out that one.
- **The file is stored first, and written down after it.** A stop in between leaves a file that the next try makes again, byte for byte.
- **A file that does not fit its SHA-256 is never handed out,** and never made anew.
  Somebody or something changed it, so a person must look. The log says which invoice, and the shopper reads that it cannot be fetched just now.
- **A better template changes no old invoice.** Only invoices without a PDF get the new look.

## What stands on it

Everything of Rule 46 ([compliance](../../product/compliance.md), section 5), each from the copies of the invoice:

| Part | What it says |
|---|---|
| Head | The logo and the shop's name, "Tax invoice", "Original for recipient" |
| Sold by | Legal name, address, state with its GST number, GSTIN |
| The invoice | Its number and day, the order's number and day, how it is paid, the place of supply |
| Billed and delivered to | Name and address of the order, state with its GST number |
| Each line | Name, brand and choices, HSN code, quantity in PCS (pieces), price with GST, discount if the invoice has one, taxable value, each tax with its rate, total |
| Total | Every column added up, as the invoice stores it, and the total in words |
| Foot | "Tax is not payable on reverse charge", "For" the legal name with the signature, the invoice's number and the page |

- **It works nothing out,** except the rate of each half: CGST and SGST are each half of the GST rate.
- **Amounts are grouped as India writes them,** 1,18,000.00, always with their paise.
- **Days are those in India.**
- **Inside the state there are two columns of tax, to another state one.** A column of discounts stands there only when there is one.
- **The columns of amounts are as wide as their largest amount needs,** and the names get the rest. So sums above ten crore do not touch.
- **A long invoice goes on on the next page,** with the head of the table again. A line and the part with the total and the signature never break.
- **A program that reads aloud** finds the headings, the table, and a text for each picture.

## Names in every script of India

People may type their name in Hindi or Tamil, and admins may name a product so.
The library that makes the PDF puts one letter after another, and shapes none. We tried it: "प्रिया शर्मा" comes out wrong, and so do the other scripts of India.

So what somebody typed goes one of two ways (`Typed`):

- **Our font, Inter, has every letter:** it is written as text.
- **It lacks one:** Java draws the whole text, which shapes it rightly, and the picture stands in its place, with the text behind it for whoever has it read aloud.
  Ten more fonts, one for each script, lie in the program for this: Devanagari, Bengali, Gujarati, Gurmukhi, Tamil, Telugu, Kannada, Malayalam, Odia, and Arabic for Urdu.

A letter that no font has, such as a smiling face, becomes an empty box, and the rest stays readable.
A sign that no page can hold, such as `U+FFFF`, is left out. It would stop the whole invoice.

Every font may be used and passed on freely, and its licence lies beside it (`fonts/OFL.txt`).

## What keeps it safe

- **Nothing typed is ever code.** Values go into the template only with `th:text`, and a test refuses every other way.
- **Nothing is fetched.** The PDF may only use pictures that stand in the page itself, so an address in somebody's name leads nowhere.
- **Nothing is left out silently.** The library only warns when it cannot read a picture. Here every warning stops the PDF, so none is ever made without its signature.
- **No name reaches the log.** The library's own log is switched off, because its lines quote the page. Ours name the invoice's number only.
- **No name stands in an address or a file name.** The store knows only the SHA-256, and the shopper's file is called `invoice-PK-26-27-000123.pdf`.
- **The store has no public address,** and it is never the one with the pictures of products, which everybody may read.
- **The answer may not be kept** by a browser or anything on the way (`no-store`), as every answer of the API.

## What is kept

- **`invoice_pdfs`:** `invoice_id` (one row for an invoice), `sha256`, `stored_at`. The file's name in the store is the SHA-256 with `.pdf`.
  Nobody changes or deletes a row, not even the owner of the tables (`issued_stays`).
- **`invoices` got `ordered_at` and `payment_method`,** because the PDF prints both and must not ask order for them.
  Nothing had issued an invoice before, so no row lacks them. `IssueInvoice` asks for both.
  A local shop with made-up invoices needs `make db-reset` once.

## The API

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/orders/{number}/invoice` | The PDF, for the shopper whose order it is | `application/pdf`, to be saved |
| `GET /api/v1/admin/invoices/{prefix}/{year}/{running}/pdf` | The PDF of any invoice, for admins | The same file |

- **The first one belongs to order,** because only order knows whose order it is. It looks for the order with the shopper in the query, and asks invoice only after that.
- **The number of an invoice holds slashes,** so in the admin's address it is three parts: `/PK/26-27/000123/pdf`.
- **One order now says its `invoiceNumber`,** to its shopper and to admins. It is empty before the order was shipped.

| Code | Status | Means |
|---|---|---|
| `order_not_found` | 404 | No such order, or another shopper's: the answer is the same |
| `invoice_not_found` | 404 | The order was not shipped yet, or no invoice has this number |
| `invoice_unavailable` | 503 | The store does not answer, or the file does not fit its SHA-256 |
| `unauthenticated` | 401 | Nobody is signed in |

**`InvoiceApi.pdfOf(order)`** gives the file's name and the file in Base64, because a call between services holds no bytes: one day it may travel as JSON.
A PDF has about 50 kilobytes, so that costs little.

## What people see

- **The shopper:** on the page of an order that was shipped, "GST invoice" under the amounts, with its number and "Download invoice".
- **An admin:** the same button on each row of the list of invoices, and on the page of an order.
- **It is a button and not a link.** A link would show a page of code when the file cannot be fetched. The button says it in words, and may be pressed again.

## The setting

`POLLUXKART_INVOICE_STORE` says where the files lie, and the API does not start without it:

- on a server `s3://ap-south-1/name-of-the-private-bucket`, a bucket of its own that is private and keeps every version;
- on your own machine `file:///...`. `make up` keeps them in a part of Docker's disk that only the API sees, and Caddy, which serves the pictures, does not.

On a server the API's role needs to put files there and to read them, and never to delete one.

## Edge cases

- **Many invoices at once, and a slow store:** whoever makes a PDF holds no connection to the database while it is drawn and stored. The shop has ten, and ten slow PDFs would stop it.
  Spring kept one for the whole run of every listener that works without a transaction, also for those that wait for Razorpay. `DatabaseConfiguration` now lets only a real transaction keep one.
  The first run on GitHub's slower machine showed it.
- **Many ask at once, beside the event:** each may make the same bytes. One row, one file, and everybody gets it.
- **The shop moves, or changes its signature, before a late PDF is made:** the PDF shows the shop as it was when the invoice was issued.
- **The store loses the file:** the shopper reads that it cannot be fetched. The file has to come back from the store's own versions, because a new one would be another document if the template has changed since.
- **An older copy of the database is brought back:** invoices without a row get their PDF again, the same as long as the template is the same.
- **An invoice for cash:** the paper says "Cash on delivery", and does not say whether it was paid, because it is issued before.
- **A product without choices or a brand without a name:** nothing stands in their place, and no comma is left.

## Questions on the ticket, and how they were settled

**Asked on #156 (2026-12-25), because they are about the law,** in one question with four parts. Nobody waits, and each is built as recommended:

1. **What helps the shopper beyond the law:** the order's number and day, how it is paid, and the total in words. A contact joins with #171.
2. **"Original for recipient" and "Tax is not payable on reverse charge":** both stand there.
3. **Fees have no HSN code.**
4. **The unit is "PCS".**

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "The invoice as a PDF (2026-12-25)"): a link in the shipped email and no attachment, the logo in one colour, A4 in English, shipping that does not wait, and an issued invoice that keeps its PDF.

## What later tickets must do

- **#149, shipping:**
  - Give `IssueInvoice` the order's `placed_at` and its way to pay.
  - Lead the shipped email to the order's page, where the invoice is. Attach nothing.
  - Its browser test presses "Download invoice" on a real order. Here no test in a browser could, because nothing issues an invoice yet.
- **#388, the PDF of a credit note:** built (2026-12-25). It has a template and a table of its own, and shares `Paper`, `Typed`, `Fonts`, the store and `parts.html`, the parts of the template: [issue-388-credit-note-pdf.md](issue-388-credit-note-pdf.md).
- **#167, deleting an account:** BUILT (2026-12-27). The PDFs stay as they are, as the invoices. Its shopper cannot download them any more, and the page says so before.
- **#171, the footer:** when the shop has a contact, add it to the foot of the template. Old PDFs stay as they are.
- **Whoever builds the servers:** a bucket of its own for invoices, private, with versions, in Mumbai, and `POLLUXKART_INVOICE_STORE`. Watch the log for `invoice_pdf_changed`.
- **Before launch:** the chartered accountant looks at PDFs of real orders ([road-to-launch.md](../high-level/road-to-launch.md)).

## What is cut

- **Credit notes** (#157) and **the export** (#158).
- **The invoice in Hindi or another language.** What people typed stands there in their script, and the words of the paper are English.
- **A digital signature of the PDF** (a proof by a certificate). GST asks for it only when the signature is not on the paper.
- **Making an old PDF anew.** Nobody can, on purpose.
- **Shaping inside the text of the PDF,** so a name in Hindi cannot be copied out of it. It is a picture, with its text for reading aloud.
