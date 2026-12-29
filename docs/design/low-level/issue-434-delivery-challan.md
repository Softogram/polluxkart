# E14-13 The delivery challan of a replacement

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-29), in `api/invoice/` and `web/src/app/admin/invoices/`.**
Nothing issues a challan yet: the step that ships a replacement does, with #435.
Ticket: #434 (E14-13), part of epic #24.
Test plan: [../test/issue-434-delivery-challan.md](../test/issue-434-delivery-challan.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **GSTIN:** the number under which a shop is registered for GST.
- **HSN code:** the number of a kind of goods, which the tax office uses everywhere.
- **Invoice:** the paper that GST wants for each sale (#155).
- **Credit note:** the paper of GST that takes a whole invoice back (#157).
- **Replacement:** the same item sent again at no charge, in place of a refund, after a return (#403).
- **Delivery challan:** a paper that goes with goods that leave the shop without being sold. Here, "challan" for short.
- **Consigner and consignee:** whoever sends the goods, here the shop, and whoever gets them, here the shopper.
- **Financial year:** India's year of accounts, from 1 April to 31 March, by the clocks in India.
- **PDF:** a file that looks the same on every screen and on paper.
- **SHA-256:** a fingerprint of a file. The same file always has the same one, and another file has another one.
- **Event:** a message that one part of the program leaves for another one, saved together with the change that it tells of.
- **Rule 55:** the rule of the CGST Rules, India's rules on GST, that says when a challan is issued and what it says.
- **GSTR-1:** the return in which a shop tells the tax office what it sold. Its table 13 lists the numbers of every paper that the shop issued (#158).
- **E-way bill:** a record on the government's portal that goods worth more than ₹50,000 need while they travel.

## What was already decided before this document

- **The GST papers of a replacement** (delegated choice, 2026-12-29, [decisions.md](../../platform/decisions.md)): the first invoice stays, with no credit note, no new invoice and no GST.
  The goods travel with a challan of the shop's own series, `DC/26-27/000001`, that names the first invoice.
  It is safe to repeat, and #435 calls it outside a transaction when it ships the replacement.
- **Numbers without a gap in each financial year,** one lock for every paper, and the database as a second door ([#155](issue-155-issue-invoices-gapless-numbering.md), [#157](issue-157-credit-notes.md)).
- **One PDF of each paper,** made once after it is issued and kept under its SHA-256 ([#156](issue-156-invoice-pdf-download.md), [#388](issue-388-credit-note-pdf.md)).
- **Rule 7** (owner decision, 2026-12-19): `invoice` never calls `order`, and does not hear its events. Only `order` knows that an order is replaced.

## Why

The replacement leaves the shop as goods, and GST wants a paper with every movement of goods.
It is no sale, because the shopper already paid on the first invoice, so the paper is no invoice.
Rule 55(1)(c) gives the paper for it: a delivery challan "for transportation of goods for reasons other than by way of supply".
Without it, the courier would carry goods with no paper, and table 13 of GSTR-1 would miss the numbers that the shop used.

## What stands on it

Everything that [Rule 55(1)](https://taxinformation.cbic.gov.in/content/html/tax_repository/gst/rules/cgst_rules/active/chapter6/rule55_v1.00.html) lists (read on 2026-12-29):

| Rule 55(1) | On the challan |
|---|---|
| (i) date and number of the delivery challan | `DC/26-27/000001`, and the day in India |
| (ii) name, address and GSTIN of the consigner | The shop's legal name, registered address and GSTIN, as the tax settings say when the challan is issued |
| (iii) name, address and GSTIN of the consignee, if registered | The buyer's name and the address of delivery, from the first invoice. Shoppers are not registered, so there is no GSTIN |
| (iv) HSN code and description of goods | Each line of goods of the first invoice: its name, brand, choices and HSN code |
| (v) quantity | As on the invoice |
| (vi) taxable value | The taxable value of each of those lines on the invoice, and their sum |
| (vii) tax rate and tax amount, "where the transportation is for supply to the consignee" | None, because this is no supply. The paper says that no GST is charged |
| (viii) place of supply, in case of inter-State movement | The state of delivery with its code, always |
| (ix) signature | The shop's signature, as the settings hold it when the challan is issued |

It also names the first invoice with its day, the order, and the reason: goods sent again free of charge in place of the goods sold on that invoice.

- **The fees are left out.** The delivery fee and the fee for cash are services, and no service travels.
- **One copy, with no mark.** Rule 55(2) asks for three copies marked for the consignee, the transporter and the consigner "in case of supply of goods", and this is none.
- **The e-way bill of Rule 55(3)** belongs to #431.

## The number

`DC/26-27/000001`: `DC`, the financial year, and the place of the challan in it.

- **A series of its own in each financial year,** beside those of the invoices and of the credit notes. It begins at 1 on 1 April, by the clocks in India.
- **At most 16 signs,** as for every paper: six digits, then seven. From the ten millionth challan of a year on, it is refused with `invoice_numbers_used_up`.
- **No invoice begins with `DC`.** An admin who types it in as the prefix of invoices is refused with `invoice_prefix_reserved`, and so is the database.

## Issuing one

`InvoiceApi.issueChallan(order)`, in one transaction:

1. Hold the row of the tax settings, the one lock of every paper (#155). So papers are issued one after another, and each sees the last number of its series.
2. When the order's invoice has a challan, give that one back. A lost answer, and two calls at once, get the same challan.
3. Refuse with `invoice_not_found` when the order has no invoice.
4. Refuse with `invoice_taken_back` when a credit note took the invoice back. Nothing stands that a replacement could replace.
5. Refuse with `invoice_settings_incomplete` when the details or the signature are missing.
6. Take the moment, cut to microseconds, its financial year and the next number.
7. Save the challan, its lines and the copies of the consigner, and publish `ChallanIssued` with the order, the number and the moment.

A refusal saves nothing and counts no number.
Call it outside a transaction, because the lock is held until the transaction ends, as for `issue` and `issueCreditNote`.

- **The consigner is the shop of today.** A challan records goods that leave now, so it copies the tax settings of its own moment, and not the seller of the invoice.
  A shop that moved to another state since the sale sends the replacement under its new GSTIN.
  `invoice_state_changed` is not asked, because no tax depends on the state.
- **Whether the order is replaced is for `order` to know.** `invoice` cannot ask it (Rule 7).
  The challan is issued for the order that its caller names, and #435 calls it only from the step that ships a replacement, under the order's lock, for an order at `REPLACEMENT_DUE`.
  So an order that is not replaced is refused there, and its test plan tests it.
- **One challan for each replacement.** It is one for each invoice: an order has one invoice and at most one replacement, because a replacement of a replacement is cut (#403).

## What is kept

Four tables in the schema `invoice`:

- **`challan_sequences`:** one row for each financial year with its `last_number`.
- **`challans`:** the invoice, the number, the financial year, the place in it, the moment, the copies of the consigner, the signature, and the taxable value of the goods.
- **`challan_lines`:** a copy of each line of goods of the invoice: its position there, name, brand, choices, HSN code, quantity and taxable value.
- **`challan_pdfs`:** which file holds the PDF.

The consignee and the place of supply are not copied: they stand on the invoice, which nobody can change.
The consigner is copied, because it is today's, and the settings change.

## The database is a second door

| Rule | Says |
|---|---|
| `challans_no_gap` | A saved challan must have exactly the next number of its year |
| `challans_one_for_an_invoice`, `challans_number_once` | One challan for an invoice; no number twice |
| `challans_number_fits_its_parts`, `challans_number_length` | `DC`, its year and its place in the one form, and at most 16 signs |
| `challans_year_fits_the_day` | The financial year is that of the day in India |
| `challans_after_the_invoice` | It is not older than its invoice |
| `challans_of_a_standing_invoice` | No credit note took its invoice back |
| `challans_carry_the_goods_of_the_invoice` | Its lines are the lines of goods of the invoice in every copied column, and its value is their sum; checked when the transaction ends |
| `issued_stays` | Nobody changes or deletes a challan, one of its lines, or the row of its PDF |
| `invoices_number_not_of_a_challan`, `store_settings_invoice_prefix_not_reserved` | No invoice begins with `DC`, nor with `CN` |

- **The counter moves by itself.** The trigger `count_the_challan` moves `last_number` when a challan is saved. The running shop (`pk_app`) has no right to write there.
- **The running shop may only add and read.**
- **A credit note after a challan is not refused.** A replacement parcel that comes back undelivered may still have to take the sale back, and #435 decides it.

## The PDF

Made, kept and handed out as the PDF of a credit note (#388):

- **After the challan,** by the listener `invoice.make_challan_pdf` of `ChallanIssued`, outside any transaction. So a challan is issued also while the store of the files does not answer, and the PDF is made at the latest when somebody asks for it.
- **The same bytes every time,** dated by the moment of the challan.
- **Named `delivery-challan-DC-26-27-000001.pdf`,** which names no person.
- **From `delivery-challan.html`,** which shares the style, the foot, the head, the consigner, the consignee and the end with the invoice. The part of the seller takes its heading now, so the invoice and the credit note pass "Sold by" and the challan "Consigner". Their bytes stay the same, and the test plan shows it.
- **Its table has four columns:** the number of the line, the item with its HSN code, the quantity and the taxable value, with their sum. It has no column of tax.

| Code | Status | Means |
|---|---|---|
| `challan_not_found` | 404 | The order has no challan, or no challan has this number |
| `challan_unavailable` | 503 | The store does not answer, or the stored file does not fit its SHA-256 |

## The API

- **`InvoiceApi.issueChallan(order)`** gives `IssuedChallan`: the order, the number, the moment, the number and moment of the first invoice, and the value of the goods.
- **`InvoiceApi.challansOf(orders)`** gives the challans of these orders, the oldest first.
- **`InvoiceApi.challanPdfOf(order)`** gives the name of the file and the PDF, as `creditNotePdfOf` does.
- **The event `ChallanIssued`** has the order, the number and the moment, and no person.

| Code | Status | Means |
|---|---|---|
| `invoice_taken_back` | 409 | A credit note took the order's invoice back, so it gets no challan |

`invoice_not_found`, `invoice_settings_incomplete` and `invoice_numbers_used_up` refuse as for the other papers.

## What admins see

`GET /api/v1/admin/invoices`, the list of #155, gives each invoice one more field, `challan`, which is null until a replacement leaves:

```
"challan": {"number": "DC/26-27/000001", "issuedAt": "2026-12-29T09:30:00Z"}
```

- **The search by number also finds the number of a challan.** So `DC` finds every invoice whose goods were sent again.
- **It is still one query,** and it names no person.
- **`GET /api/v1/admin/invoices/DC/26-27/000001/pdf`** gives the challan's PDF, because the address routes by the prefix.

On `/admin/invoices`, under such an invoice: "Goods sent again free of charge with delivery challan DC/26-27/000001 on 29 December 2026.", with a button that downloads it.
It is one more line beside the credit note's, so it adds no new look.

## GSTR-1

- **Table 13 gets a third row,** "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)", row 12 of the table in the form itself, with the unbroken runs of the challans issued in the period.
- **No challan stands in tables 5, 7, 9B or 12,** because none is a sale, and nothing of the sums that are checked changes.
- **`summary.csv` counts them** in a row of their own, with their value, and `read-me.txt` says why they are in table 13 only.
- **They are read by a query of their own,** in the same read-only transaction as the invoices and credit notes, at REPEATABLE READ. That is the mode of PostgreSQL in which each query of a transaction sees the database as the first one saw it, so the export still shows one moment, as #158 promised.
- **A GSTIN that issued only challans in a period gets its files too.** That is a shop that moved to another state, and still sends replacements of its old sales.
- **They are read in a query of their own.** The challans count nothing that the other tables count, so the two queries need not be of the same moment.

## Edge cases

- **One order asked for many times at once:** the others wait, and get the challan of the first.
- **Invoices, credit notes and challans at the same moment:** one lock, three series, and none loses a number.
- **The last moment of 31 March:** the clock is cut to microseconds first, as for the other papers.
- **The shop moved to another state since the sale:** the challan has the new consigner, and the invoice the old seller. Each counts in the GSTR-1 of its own GSTIN.
- **The settings lack the signature on the day of the replacement:** refused, and #435's ship step says so, as shipping a sale does.
- **A replacement of goods worth more than ₹50,000:** the challan is issued all the same. The e-way bill is #431's.

## Questions on the ticket, and how they were settled

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "The delivery challan of a replacement (2026-12-29)"):
the consigner of today, the lines of goods only, one copy with no mark, the place of supply always shown, the refusal of an invoice that was taken back, and what moves to #435.
None is about money, because a challan charges nothing.
The accountant's look at the paper and at the GSTR-1 row belongs to #159, with the invoices and the credit notes.

## What later tickets must do

- **#435, shipping the replacement:** call `issueChallan(order)` outside a transaction, from the ship step of an order at `REPLACEMENT_DUE`, after the request and before the shipment, and repeat it after a lost answer.
  Answer `invoice_taken_back` and `invoice_settings_incomplete` on the admin's page.
  Build what the shopper gets of a challan: the download at `GET /api/v1/orders/{number}/delivery-challan`, its number in the order's answers and on the order's pages, and the part `deliveryChallans` of the shopper's copy of their data (#166).
  Test that an order that is not at `REPLACEMENT_DUE` gets no challan.
- **#431, e-way bills:** the challan of a replacement worth more than ₹50,000, from `challans` and `challan_lines`.
- **#159, the accountant's look:** the paper, and the row of table 13.

## What is cut

- **Shipping the replacement,** its parcel, its stock and its emails (#435).
- **What the shopper gets of a challan:** the download, the order's pages and the copy of their data (#435). No challan can exist before #435 issues it.
- **Challans for other reasons,** such as goods sent for repair or on approval.
- **A challan of only some lines,** because a replacement is of the whole order (#403).
- **The challans in `documents.csv`** of GSTR-1, which lists the papers with their GST rates. The challans have none, and `summary.csv` counts them.

## See also (do not follow recursively)

- [issue-403-replacement.md](issue-403-replacement.md) - the replacement that this challan sends
- [issue-157-credit-notes.md](issue-157-credit-notes.md) - the series that this one follows
- [issue-388-credit-note-pdf.md](issue-388-credit-note-pdf.md) - the PDF that this one follows
- [issue-158-gstr1-export.md](issue-158-gstr1-export.md) - the export that gets the row of table 13
