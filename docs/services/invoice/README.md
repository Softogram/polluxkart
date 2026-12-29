# invoice

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13), confirmed ticket by ticket. Built in slice S8.**
**Built so far: the shop's tax settings (#154), invoices with numbers that have no gap (#155), their PDFs with the download (#156), credit notes (#157), the PDFs of those (#388), all 2026-12-25, the GSTR-1 export (#158, 2026-12-28), who sells, in the footer of every page (#171), and the delivery challan of a replacement (#434), both 2026-12-29.**
The shipping of an order asks for its invoice (#149, 2026-12-25).
A parcel that came back asks for a credit note (#152, 2026-12-27), and an accepted return will with #151.
The shipping of a replacement will ask for its delivery challan (#435).

## Owns

The store's tax settings (legal name, GSTIN, address, state, invoice prefix, signature), how shoppers reach the shop (the email and mobile number of customer care, and the name and designation of the grievance officer), GST invoices, credit notes, delivery challans, financial-year number sequences, the PDFs of all three, and the GSTR-1 export.
Schema: `invoice`.

## Promises

- **One place for what an invoice says about the shop.** Admins type it in at `/admin/tax-settings`. Every change is in the history, and a GSTIN that is mistyped or belongs to another state is refused.
  **Built (#154, 2026-12-25)** as `TaxSettings`, `TaxSettingsAdmin` and `SignatureFile` in `invoice.internal`: [../../design/low-level/issue-154-store-tax-settings.md](../../design/low-level/issue-154-store-tax-settings.md).
- **The picture of the signature never has a public address.** Only an admin who entered their code, and later the invoice itself, gets it.
- **Every page for shoppers says who sells, from the same settings** (#171): the legal name, the registered address, the GSTIN, customer care and the grievance officer, as the Consumer Protection (E-Commerce) Rules, 2020 ask.
  All of it or nothing: until both the details and the contact are typed in, no page shows a seller, and `/admin/tax-settings` says what is missing.
  The contact has a table and a version of its own, so the form of the details never empties it.
  **Built (#171, 2026-12-29)** as `Contact`, `SellerDetails` and `ShownSeller` in `invoice.internal`: [../../design/low-level/issue-171-seller-details-footer.md](../../design/low-level/issue-171-seller-details-footer.md).
- An invoice is issued when an order is shipped, because GST requires it when goods leave. order asks for it just before saving the `SHIPPED` state (#149); the call is safe to repeat and always returns the one invoice for that order.
  **Built (#155, 2026-12-25)** as `Invoices`, `InvoiceNumber` and `FinancialYear` in `invoice.internal`: [../../design/low-level/issue-155-issue-invoices-gapless-numbering.md](../../design/low-level/issue-155-issue-invoices-gapless-numbering.md).
- Numbers run without gaps within each financial year (1 April to 31 March, decided in `Asia/Kolkata` time). Invoices are issued one after another, each while it holds the row of the tax settings, and the number is counted in the same transaction that writes the invoice. The database refuses any number but the next one. **Built (#155).**
- The number format is short enough for GST's 16-character limit, for example `PK/26-27/000123`. A longer number is refused, and the prefix stays once the financial year has an invoice. **Built (#155).**
- Each invoice carries every field GST Rule 46 requires, from snapshots taken at issue time, so later changes to settings, products or addresses never alter an issued invoice. **Built (#155).**
- Invoices are never edited, and the database refuses it to everybody (**built, #155**).
- A parcel that comes back, or an accepted return, gets one credit note: the paper that takes the whole invoice back. It copies the invoice's sums and lines to the paisa, and has a number of its own series without a gap, such as `CN/26-27/000012`. No invoice may begin with `CN`. Nobody changes or deletes a credit note either.
  **Built (#157, 2026-12-25)** as `CreditNotes` in `invoice.internal`: [../../design/low-level/issue-157-credit-notes.md](../../design/low-level/issue-157-credit-notes.md).
- The PDF is made from a template out of what the invoice keeps, stored once in a private store under its SHA-256 (a fingerprint of the file), and handed out only to the order's shopper and to admins.
  A file that does not fit its fingerprint is never handed out and never made anew.
  **Built (#156, 2026-12-25)** as `InvoicePdfs`, `MakeInvoicePdf`, `InvoicePrinter` and `InvoiceStore` in `invoice.internal`: [../../design/low-level/issue-156-invoice-pdf-download.md](../../design/low-level/issue-156-invoice-pdf-download.md).
- A credit note has a PDF too, made, kept and handed out in the same way, with the shop, the buyer and the signature of the invoice that it takes back. Issuing one never waits for it.
  **Built (#388, 2026-12-25)** in the same `InvoicePdfs` and `InvoicePrinter`, with `MakeCreditNotePdf` and `PaperKind`: [../../design/low-level/issue-388-credit-note-pdf.md](../../design/low-level/issue-388-credit-note-pdf.md).
- A replacement, the same item sent again at no charge (#403), travels with one delivery challan: the paper for goods that leave without being sold (Rule 55 of the CGST Rules).
  It has a number of its own series without a gap, such as `DC/26-27/000001`, the lines of goods of the first invoice at their taxable value, no GST, and the shop of its own moment as the consigner. No invoice may begin with `DC`. Nobody changes or deletes a challan, and its PDF is made and kept as the others.
  **Built (#434, 2026-12-29)** as `Challans` in `invoice.internal`: [../../design/low-level/issue-434-delivery-challan.md](../../design/low-level/issue-434-delivery-challan.md).
- The numbers of a month or a quarter for the accountant's return GSTR-1 come as one ZIP that adds up to the paisa to the invoices and credit notes issued in it, or not at all. It names no buyer and no product. The challans stand only in its table 13, because none is a sale (#434).
  **Built (#158, 2026-12-28)** as `Gstr1Exports`, `Gstr1Book` and the package `gstr1` in `invoice.internal`: [../../design/low-level/issue-158-gstr1-export.md](../../design/low-level/issue-158-gstr1-export.md).
- Shipping never waits for a PDF. It is made after the invoice, and at the latest when somebody asks for it. **Built (#156).**
- Invoices are kept for the GST retention period even when the shopper deletes their account.
- A chartered accountant signs off sample invoices before launch.

## Interface

**Built (#154):** `InvoiceApi.taxDetails()`: the shop's state, the seller (legal name, GSTIN and address, or null in a new shop), and whether everything that an invoice needs is there.
The checkout takes the state from it.

**Built (#155):** `InvoiceApi.issue(IssueInvoice)` issues the one invoice of an order, and gives the same one again when asked again. It refuses with `invoice_settings_incomplete`, `invoice_state_changed` or `invoice_numbers_used_up`, and then no number is lost.
`InvoiceApi.invoicesOf(orders)` gives the invoices of these orders, for the order's pages and for the shopper's copy of their data (#166).

**Built (#156):** `InvoiceApi.pdfOf(order)` gives the name of the file and the PDF, for whoever has checked that the caller may read this order. It refuses with `invoice_not_found` or `invoice_unavailable`.
`IssueInvoice` also carries the day of the order and the way to pay, because the PDF prints both.
**Built (#149):** `InvoiceApi.requireIssuable(order, state)` says whether an invoice could be issued now, with the same refusals as `issue`, and issues nothing: shipping asks it before it begins.
`InvoiceApi.invoicesAfter(number, most)` reads every invoice page by page in the order of their numbers, for the daily check of invoices whose order did not leave.

**Built (#157):** `InvoiceApi.issueCreditNote(order, reason)` takes the whole invoice of an order back, for the reason `SENT_BACK` or `RETURNED`, and gives the same credit note again when asked again. It refuses with `invoice_not_found` or `invoice_numbers_used_up`. Call it outside a transaction, as `issue`.
`InvoiceApi.creditNotesOf(orders)` gives the credit notes of these orders.

**Built (#388):** `InvoiceApi.creditNotePdfOf(order)` gives the name of the file and the PDF of the order's credit note, as `pdfOf` does for the invoice. It refuses with `credit_note_not_found` or `credit_note_unavailable`.

**Built (#434):** `InvoiceApi.issueChallan(order)` issues the one delivery challan of an order's invoice, and gives the same one again when asked again. It refuses with `invoice_not_found`, `invoice_taken_back`, `invoice_settings_incomplete` or `invoice_numbers_used_up`. Call it outside a transaction, as `issue`, and only for an order that is replaced: `invoice` cannot check that.
`InvoiceApi.challansOf(orders)` gives the challans of these orders, and `InvoiceApi.challanPdfOf(order)` the PDF, refused with `challan_not_found` or `challan_unavailable`.

## Endpoints

**Built (#154):** `GET` and `PUT /api/v1/admin/invoices/settings`, and the same for `/api/v1/admin/invoices/settings/signature`.
**Built (#155):** `GET /api/v1/admin/invoices`, the list of issued invoices with a search by number and day, which names no person. Since #157 each invoice names the credit note that took it back, since #434 its delivery challan, and the search finds the numbers of both too.

**Built (#156):** `GET /api/v1/admin/invoices/{prefix}/{year}/{running}/pdf`, the PDF of any invoice, since #388 of any credit note, whose number begins with `CN`, and since #434 of any delivery challan, whose number begins with `DC`.
The shopper's addresses, `GET /api/v1/orders/{number}/invoice` and `GET /api/v1/orders/{number}/credit-note`, belong to [order](../order/README.md), because only order knows whose order it is.

**Built (#171):** `PUT /api/v1/admin/invoices/settings/contact?version=N` changes how shoppers reach the shop, and the answer of `GET /api/v1/admin/invoices/settings` carries it as `contact`, with `shownOnPages`.
`GET /api/v1/seller` answers everybody with what every page shows, or `{"seller": null}` while a part is missing. It never names the invoice prefix or the signature.

**Built (#158):** `POST /api/v1/admin/invoices/gstr-1`, the ZIP for GSTR-1 of a month or of the quarter around it. Each one is written into the history of changes.
From which value a sale to another state is listed by itself is the setting `POLLUXKART_GSTR1_LARGE_SALE_ABOVE_RUPEES`.

## Events

Publishes `InvoiceIssued` (**built, #155**, with the order, the number and the moment), `CreditNoteIssued` (**built, #157**, with the same three), and `ChallanIssued` (**built, #434**, with the same three).
Publishes `SellerChanged` (**built, #171**, with the moment) when a page shows other seller details: a change of the contact, or of the legal name, the GSTIN, the address or the state. A new prefix or signature publishes nothing.
The program passes it on to catalog, which tells the website the tag `seller`.

## Where the files are

The setting `POLLUXKART_INVOICE_STORE` says it: a private bucket of its own at Amazon S3 on a server, and a folder on your own machine. The API does not start without it.
It is never the store with the pictures of products, which everybody may read.

## Refuses

- Issuing a second invoice for the same order.
- Editing an issued invoice or credit note.
- A second credit note for the same order.
- A second delivery challan for the same order, and one for an order whose invoice was taken back.
- A credit note for an order without an invoice.
- Downloading an invoice or a credit note for an order the caller does not own.

## See also (do not follow recursively)

- [../../product/compliance.md](../../product/compliance.md) - the legal requirements
