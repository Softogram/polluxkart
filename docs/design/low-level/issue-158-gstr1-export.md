# E15-05 The GSTR-1 export for the accountant

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-28), in `api/invoice/`, `api/app/` and `web/src/app/admin/invoices/gstr-1/`.**
Ticket: #158 (E15-05), part of epic #25.
Test plan: [../test/issue-158-gstr1-export.md](../test/issue-158-gstr1-export.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales, inside every price of the shop.
- **CGST and SGST, or IGST:** GST in two halves when the goods stay in the shop's state, or in one part when they go to another one.
- **Taxable value:** a price without its GST.
- **GSTR-1:** the regular return in which a shop tells the tax office what it sold. It has numbered tables.
- **GSTIN:** the number under which a shop is registered for GST. Each GSTIN files its own return.
- **HSN code:** the tax office's number for a kind of goods.
- **Place of supply:** the state that a sale is taxed in, which is where the goods go.
- **Credit note:** the paper that takes a whole invoice back (#157). Here, a **paper** is an invoice or a credit note.
- **CSV:** a table as plain text, one line for each row, which every spreadsheet opens.
- **ZIP:** several files packed into one.
- **Offline tool:** a program of the government, the "Returns Offline Tool", in which an accountant prepares a return.
- **Paisa:** a hundredth of a rupee. Every amount is a whole number of them.

## What was already decided before this document

- **The shop issues GST invoices** (owner decision, 2026-09-13).
- **An issued paper never changes** ([#155](issue-155-issue-invoices-gapless-numbering.md), [#157](issue-157-credit-notes.md)).
- **Nothing works a tax out again** ([#130](issue-130-gst-tax-engine.md)). Every amount below is a sum of stored ones.
- **The shop files nothing itself,** and never connects to the government's portal (the ticket).

## Why

The accountant needs every sale of a month or a quarter for GSTR-1.
Copying them from the PDFs by hand takes hours and invites mistakes.
The shop knows each number already, so it hands them over in one file that adds up.

## What the law wants today

Looked up on 2026-12-28, because these rules changed several times since 2024.

| Table | Holds | Says |
|---|---|---|
| 5 | Each sale to another state above ₹1 lakh, GST included, one by one | [Rule 59(4)](https://taxinformation.cbic.gov.in/content/html/tax_repository/gst/rules/cgst_rules/active/chapter8/rule59_v1.00.html), changed by [Notification 12/2024](https://www.gstcouncil.gov.in/sites/default/files/2024-09/central-tax-12-2024-11072024.pdf) from 1 August 2024. It was ₹2.5 lakh before |
| 7 | All other sales to people without a GSTIN, summed by state and rate, "net of debit notes and credit notes" | The same notification, and [the GST Council's leaflet](https://www.gstcouncil.gov.in/sites/default/files/e-version-gst-flyers/51_GST_Flyer_Chapter33.pdf) |
| 9B | Credit notes over sales of table 5, one by one | [The portal's manual](https://tutorial.gst.gov.in/userguide/returns/Creation_of_Outward_Supplies_Return_in_GSTR-1.htm): for people without a GSTIN it takes only those and exports |
| 12 | The same sales summed by HSN code and rate. Since May 2025 those to people without a GSTIN stand apart, and the portal compares them with tables 5, 7 and 9B | The portal's manual, and [the advisory of May 2025](https://taxguru.in/goods-and-service-tax/hsn-codes-reporting-table-12-documents-listing-table-13-gstr-1-1a.html) |
| 13 | The numbers that were used: from, to, and how many. A must since May 2025 | The same advisory |

- **Exactly ₹1 lakh is not listed one by one,** and neither is a sale inside the shop's state, however large.
- **The columns** are those of [the offline tool's manual](https://tutorial.gst.gov.in/downloads/invoiceuploadofflineutility.pdf).

## The period

- **A month, or a quarter:** January to March, April to June, July to September, October to December.
- **It begins and ends at midnight in India,** which is 18:30 the day before in UTC, by which the servers' clocks run.
- **A paper counts in the period in which it was issued.** So a credit note of April over an invoice of March counts in April.
- **A period that is not over yet can be exported too,** to look at it early. The page and the file say that more can follow.
- **A period without a paper gives files with headings only.** The accountant files a return for it all the same.

The request names a month and says whether it wants that month or the quarter around it.
So nobody can ask for three months that are no quarter.

## Where each paper counts

| Paper | Table |
|---|---|
| An invoice to another state above the limit | 5, `b2cl.csv` |
| Every other invoice | 7, `b2cs.csv` |
| A credit note over an invoice of table 5 | 9B, `cdnur.csv` |
| Every other credit note | 7, taken off the sums |
| A credit note after the law's deadline (30 November after the financial year of its invoice) | None. It is marked `late`, and the accountant decides |

- **The limit is a setting,** `POLLUXKART_GSTR1_LARGE_SALE_ABOVE_RUPEES`, 100000 unless somebody sets it, because the law has changed it before.
  It holds for every period. When the law changes it from some day on, a period before that day needs the old limit, and then the setting has to learn about days.
- **A late credit note stands in no table,** because Section 34 no longer lets it lower the tax. Counting it would claim tax back that the shop may not claim.

## The file

One ZIP, such as `gstr-1-2026-12.zip` or `gstr-1-2026-10-to-2026-12.zip`, with eight files:

| File | Holds |
|---|---|
| `b2cl.csv`, `b2cs.csv`, `cdnur.csv`, `hsn(b2c).csv`, `docs.csv` | Tables 5, 7, 9B, 12 and 13, with the names and the columns of the offline tool |
| `documents.csv` | Every paper, one row for each GST rate in it, with the table that it counts in. Credit notes have a minus |
| `summary.csv` | How many papers there are and their sums, beside the sums of the tables |
| `read-me.txt` | The period, the GSTIN, what each file is, and what the accountant should look at |

- **Amounts are rupees with two digits after the point,** without commas, such as `118000.00`. Days are `28-Dec-2026`, and states `09-Uttar Pradesh`, as the offline tool writes them.
- **A sum can be below zero,** when more came back from a state than was sold there. It stands there with a minus.
  The GST Council's leaflet allows it in table 7. The tool's manual says that it takes none, and shows some in its own example. Asked on #158.
- **A sum that comes to nothing has no row,** when everything that a state bought came back in the same period.
- **Goods are counted in pieces,** `PCS-PIECES`, as the invoice says.
- **A fee has no HSN code** (question 3 on #156), so it gets a row of its own in `hsn(b2c).csv` with "Delivery fee" or "Fee for cash on delivery", the unit `NA`, the quantity 0 and an empty code, which the accountant fills in. Leaving it out would make table 12 differ from the others.
- **The numbers that were used stand as unbroken runs** in `docs.csv`: one row for the invoices and one for the credit notes. So "to" minus "from" plus one is always the count. No paper of the shop is ever cancelled: a credit note takes it back.
- **Two GSTINs in one period** get a folder each, named after it, because each files its own return. That happens when the shop moves to another state, or puts a wrong GSTIN right.

**Left out on purpose:**

- **The buyer's name and address.** The return does not want them, and the shop shares no more than it must.
- **The names of products.** People type them, and a spreadsheet runs a cell that begins with `=`, `+`, `-` or `@` as a formula.
  `Csv` also refuses every cell that is neither a number nor plain words, so none can come in later without somebody noticing.
- **Table 8,** for goods without GST. The shop sells none. If it ever does, they stand in the other tables with the rate `0.00`.
- **Sales to businesses with a GSTIN** (E20-04) and files for accounting software (E20-12).

## It adds up, or there is no file

`Gstr1` works everything out from the lines of the papers, in memory, without a database or a clock.
Before anybody gets the file, it compares two sums that come from different places:

- the sums that stand on the papers themselves, invoices minus credit notes,
- the rows of tables 5, 7 and 9B, and the late credit notes, which come from the lines.

Table 12 must equal tables 5, 7 and 9B too.
When one paisa differs, the export fails with an error in the log, because a wrong return is worse than none.
`summary.csv` shows the same sums to the accountant.

**The taxes are those of the invoices.** The portal works tax out from the sum and the rate, which can differ by some paise. `summary.csv` and `documents.csv` have the taxes that the shop really charged.

## The API

`POST /api/v1/admin/invoices/gstr-1`, for admins who entered their code:

```
{"month": "2026-12", "span": "QUARTER"}
```

It answers with the ZIP (`application/zip`), which nobody may keep on the way.
It is a `POST` because each export is written down, and no `GET` may change anything.

| Code | Status | Means |
|---|---|---|
| `validation_failed` | 400 | The month is missing, or is not one between 2000-01 and 2099-12 |
| `malformed_body` | 400 | The span is neither `MONTH` nor `QUARTER` |

- **One query reads everything,** whatever the number of papers. So all of it comes from the same moment, also while an order is being shipped.
  #434 added a second query, for the delivery challans. Both run in one read-only transaction at REPEATABLE READ, the mode of PostgreSQL in which each query of a transaction sees the database as the first one saw it. So everything still comes from one moment.
- **Every line of the period is in memory at once.** Ten thousand invoices are a few megabytes.
- **A new index finds credit notes by their day,** as the one of the invoices does.

## The history of changes

Each export writes one entry, `GSTR1_EXPORTED`, with the admin and the period, such as `2026-10 to 2026-12`.
It is written after the file is made, so an export that failed leaves none.

## What admins see

- **`/admin/invoices`** has a link, "Numbers for your accountant (GSTR-1)".
- **`/admin/invoices/gstr-1`** has one list to choose from and one button.
  The list has the months and the quarters of this financial year and of the one before. The last month that is over is chosen already.
  A period that still runs says "not over".
  The names are short, such as "Oct to Dec 2026 (not over)", because a list cuts off what does not fit on a phone.
- **When it fails,** the page says why in words, and the button works again.

An older period is not in the list. The address takes every month since 2000, and the page can offer more when somebody needs it.

## What this ticket does not do

- **The accountant's look at the first real export** belongs to #159, because no real invoice exists before the shop opens. Whether the offline tool takes the files as they are is seen there too: only its manual was read here.
- **No sign-in for the accountant** (E20-11, #200). The owner downloads the file and sends it.

## Choices

They are in [decisions.md](../../platform/decisions.md), "The GSTR-1 export (2026-12-28)".
The five questions for the accountant stand on #158.

## See also (do not follow recursively)

- [issue-155-issue-invoices-gapless-numbering.md](issue-155-issue-invoices-gapless-numbering.md) and [issue-157-credit-notes.md](issue-157-credit-notes.md) - the papers that it reads
- [../../product/compliance.md](../../product/compliance.md) - section 5, what the law asks of the shop
