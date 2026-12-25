# E15-07 The credit note as a PDF, and its download

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25), in `api/invoice/`, `api/order/`, `web/src/components/orders/` and `web/src/app/admin/invoices/`.**
Nothing issues a credit note yet: a parcel that comes back does with #152, and an accepted return with #151.
Ticket: #388 (E15-07), part of epic #25.
Test plan: [../test/issue-388-credit-note-pdf.md](../test/issue-388-credit-note-pdf.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **GSTIN:** the number under which a shop is registered for GST.
- **HSN code:** the number of a kind of goods, which the tax office uses everywhere.
- **Invoice:** the paper that GST wants for each sale (#155).
- **Credit note:** the paper of GST that takes a whole invoice back (#157).
- **PDF:** a file that looks the same on every screen and on paper.
- **SHA-256:** a fingerprint of a file. The same file always has the same one, and another file has another one.
- **Store:** where the PDFs lie: a private bucket at Amazon on a server, or a folder on your own machine.
- **Template:** a page with places that the program fills in.
- **Event:** a message that one part of the program leaves for another one, saved together with the change that it tells of.
- **Rule 53(1A):** the rule of the CGST Rules, India's rules on GST, that lists what a credit note must say.

## What was already decided before this document

- **An invoice has one PDF,** made once, kept under its SHA-256 and handed out only to its buyer and to admins ([#156](issue-156-invoice-pdf-download.md)).
- **A credit note takes back the whole invoice,** with copies of its sums and lines, and never changes ([#157](issue-157-credit-notes.md)).
- **Nothing works a tax out again.** What was sold is reversed with the stored amounts ([#130](issue-130-gst-tax-engine.md)).
- **Services are independent** (owner decision, 2026-09-13): `invoice` never calls `order`, and only `order` knows whose order it is.

## Why

The law speaks of issuing a credit note to the buyer, and a row in our database is no paper.
Without the PDF, a shopper whose parcel came back would hold an invoice over goods that they do not have, and nothing that takes it back.
The accountant needs the paper too, beside each invoice that no longer counts.

## What stands on it

Everything that [Rule 53(1A)](https://taxinformation.cbic.gov.in/content/html/tax_repository/gst/rules/cgst_rules/active/chapter6/rule53_v1.00.html) lists (read on 2026-12-25):

| Part | What it says | Point of the rule |
|---|---|---|
| Head | The logo and the shop's name, "Credit note" | (b) |
| Sold by | Legal name, address, state with its GST number, GSTIN | (a) |
| The credit note | Its number and its day | (c), (d) |
| The invoice | The number and the day of the invoice that it takes back | (g) |
| Buyer, and address of delivery | Name and address of the order, state with its GST number | (f) |
| Each line | Name, brand and choices, HSN code, quantity, price, discount if there is one, taxable value, each tax with its rate, total | (h) |
| Total | Every column added up, and the total in words | (h) |
| Foot | "For" the legal name with the signature | (i) |

Point (e) is about a buyer who is registered for GST. The shop sells to people, so it has no place for a buyer's GSTIN.

**Three things stand on it beyond the rule,** because they help whoever reads it: the order's number, the place of supply, and the reason.

| Reason | On the paper |
|---|---|
| `SENT_BACK` | The parcel came back undelivered |
| `RETURNED` | Goods returned by the buyer |

**Four things of the invoice are missing on purpose:** "Original for recipient", "Tax is not payable on reverse charge", the day of the order, and the way to pay.
The rules ask for the first two on an invoice, and Rule 53(1A) names none of the four.

**It speaks of no money that somebody gets.**
A cash order that came back gets a credit note too, and nobody ever paid for it.
Whether money goes back is the refund's business (#145), and the shopper reads that on the order's page.

**The shop on it is the one of the invoice.**
Name, GSTIN, address and signature are those that the invoice copied when it was issued, also when the shop moved since.
It takes back exactly that invoice.

## How the paper is made

- **`credit-note.html`** is the template. What it shares with the invoice stands in `parts.html`: the style, the head, the seller, the buyer, the table of lines, and the end with the signature.
  `invoice.html` now takes the same parts.
- **The bytes of an invoice are the same as before.** Nine invoices were printed before the change and after it, with every column, with Hindi and with more pages than one, and all nine files were equal byte for byte.
- **`Paper`** holds the words and the amounts of both papers, and **`TakingBack`** the number, the day and the reason of the credit note.
- **The amounts are the credit note's own copies,** read from `credit_notes` and `credit_note_lines`. The database compared each of them with the invoice when the credit note was issued.
- **The same credit note always gives the same bytes.** The PDF is dated as the credit note, and not with the clock.
- **Names in every script of India, and everything about safety,** work as for the invoice, because it is the same code: [#156](issue-156-invoice-pdf-download.md), "What keeps it safe".

## When it is made, and where it is kept

1. A credit note is issued, and the event `CreditNoteIssued` is saved with it.
2. After that, `MakeCreditNotePdf` hears the event and makes the PDF. The file goes into the store first, and its row is written after it.
3. When the store does not answer, the credit note stands all the same, and the event is tried again later.
4. Whoever asks before the PDF is there gets it made at once.

So **issuing a credit note never waits for its PDF**, and no connection to the database is held while the store works.

- **`credit_note_pdfs`:** `credit_note_id` (one row for a credit note), `sha256`, `stored_at`, as `invoice_pdfs` has it.
  Nobody changes or deletes a row, not even the owner of the tables (`issued_stays`).
- **The same store as the invoices.** A file is called by its SHA-256, so the two never meet.
- **One service makes both kinds:** `InvoicePdfs` takes the kind of paper, `PaperKind`, and so both are checked, kept and refused in the same way.
- **A file that does not fit its SHA-256 is never handed out, and never made anew.** The log names it with `credit_note_pdf_changed` and the number of the credit note.

## The API

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/orders/{number}/credit-note` | The PDF, for the shopper whose order it is | `application/pdf`, to be saved |
| `GET /api/v1/admin/invoices/{prefix}/{year}/{running}/pdf` | The PDF of any invoice or credit note, by its number, for admins | The same |
| `GET /api/v1/orders/{number}` | Names the credit note in `creditNoteNumber`, null while the invoice stands | JSON |

**Admins use one address for both papers,** because no invoice may begin with `CN` (#157). So a number names its kind.

| Code | Status | Means |
|---|---|---|
| `order_not_found` | 404 | No such order, or another shopper's: the same answer, letter by letter |
| `credit_note_not_found` | 404 | The order has no credit note, or no credit note has this number |
| `credit_note_unavailable` | 503 | The store does not answer, or its file is not the one that was made |

- **`order` asks for the number and the shopper together,** and only then asks `invoice` for the file. So `invoice` is not even asked about somebody else's order.
- **No name in a file name, an address, an error or the log.** The file is called `credit-note-CN-26-27-000012.pdf`.
- **The answer may not be kept** by a browser or anything on the way (`no-store`).
- **A page of an order asks for its credit note only when it has an invoice,** because nothing else can be taken back.

## What the shopper and the admin see

- **The shopper, on the page of the order,** under "GST invoice" and below "Download invoice": "Credit note number CN/26-27/000012. It takes the whole invoice back, because the order came back to the shop." and the button "Download credit note".
- **An admin, in the list of invoices,** under "Taken back by credit note ...": the same button.
- **When it fails,** the page says so in a sentence, and the button may be pressed again.

The invoice stays, and so does its button: both papers belong to the sale.

## Edge cases

- **The shop moved since:** the paper shows the shop of the invoice.
- **The buyer changed their name or address since:** the paper shows those of the invoice.
- **Eight people ask at once, beside the event:** one row, one file, and everybody gets the same bytes.
- **The program stops between the file and its row:** the next try makes the same bytes, and so the same file.
- **The store lost the file:** `credit_note_unavailable`. It is put back from the bucket's older versions, and never made anew.
- **A number such as `CN/26-27/1`:** no credit note has it, so 404.

## Questions on the ticket, and how they were settled

**Asked on #388 (2026-12-25), because they are about the law.** Nobody waits for the answers, and both are built as recommended:

1. **The shop as it stands on the invoice?** Yes, also when it moved since.
2. **Is what stands on it everything?** Built as in "What stands on it" above.

**The shopper gets the PDF at all:** question 5 on #157, asked on 2026-12-25 and built as recommended.

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "The credit note as a PDF (2026-12-25)"): one address for admins, the address beside the invoice for shoppers, the shared parts of the template, and the words of the two reasons.

**An answer that changes the paper changes only later ones.** A PDF that was made stays, so the answers are needed before the first credit note of the real shop.

## What later tickets must do

- **#152, a parcel that came back, and #151, returns:** nothing for the PDF. It is made by itself once they call `issueCreditNote`.
  An email that tells the shopper may lead to the order's page. It attaches nothing, as the one about shipping.
- **#152 and #151 may show the credit note on the admin's page of an order too,** beside the invoice. `OrderInvoices.creditNoteFor` gives its number, and `DownloadCreditNote` is the button.
- **#158, the export:** it needs no PDF.
- **Whoever builds the servers:** watch the log for `credit_note_pdf_changed` too, beside `invoice_pdf_changed`.
- **Credit notes over a part of an invoice, if they ever come:** the sentence "It takes back the whole of invoice ..." in `credit-note.html` must change with them.

## What is cut

- **Issuing credit notes** (#157, #151, #152) and **the export** (#158).
- **The credit note on the admin's page of an order.** Admins have it in the list of invoices, where the search for `CN` finds all of them.
- **An email with the PDF inside.**
