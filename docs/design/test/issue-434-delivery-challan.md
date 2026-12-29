# Test plan: E14-13 The delivery challan of a replacement

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29).**
Ticket: #434 (E14-13).
Design: [../low-level/issue-434-delivery-challan.md](../low-level/issue-434-delivery-challan.md)

## Words used below

- **Delivery challan:** the paper that goes with goods that leave the shop without being sold, here a replacement. "Challan" for short.
- **Credit note:** the paper of GST (India's tax on sales) that takes an issued invoice back.
- **Financial year:** India's year of accounts, from 1 April to 31 March, by the clocks in India.
- **SHA-256:** a fingerprint of a file. Another file has another one.
- **Store:** where the PDFs lie: a private bucket at Amazon, or a folder on your own machine.
- **Event:** a message that one part of the program leaves for another one. It is tried again until it works.
- **GSTR-1:** the return in which a shop tells the tax office what it sold. Its table 13 lists the numbers that the shop used.
- **Golden text:** the whole text that a file must hold, written down by hand, and compared letter by letter.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test that draws one part of the website in a made-up browser, with a stand-in for the API.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, person, address and GSTIN in the tests is made up.**
Each test that issues challans takes financial years that no other test issues challans in, as the tests of credit notes do.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `ChallanPrinterTest`, `InvoicePrinterTest`, `CreditNotePrinterTest`, `Gstr1Test`, `Gstr1FilesTest`, `TaxSettingsTest` in `api/invoice/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `ChallansTest`, `ChallanNumbersTest`, `ChallanRulesTest`, `ChallanPdfsTest`, `AdminInvoicesTest`, `Gstr1ExportTest`, `InvoicesTest`, `TaxSettingsAdminTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `make ci-heavy`, or one class with `./mvnw -B test -pl app -am -Dtest=...` |
| Component | the test of the admin's list of invoices, in `web/src/app/admin/invoices/`, of the download buttons, in `web/src/components/orders/`, and of the sentences of refusals, `web/src/lib/api/explain.test.ts` | `pnpm test` in `web/` |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| A series of its own in each financial year, with no gap | N1, N2, N4, N5, N6, N7, D3, D4, D5 |
| Issued once for each replacement, also when asked twice at once or again after a lost answer | N3, C2, D6 |
| Everything that Rule 55 lists, from the first invoice, with no tax | C1, C4, P1, P2 |
| Refused when nothing stands that a replacement could replace | C3, D9, D10 |
| Its PDF, made once, beside the invoices' | M1 to M9, P1 to P5, S1, S2 |
| Its row in table 13 of GSTR-1, and in no other table | G1 to G4, X1, X2 |
| The list of papers for admins | L1 to L4, B1 to B4 |
| The invoice, the credit note and their PDFs stay as they are | C6, "The bytes of the other papers" |

## Issuing (`ChallansTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | An invoice with two lines of goods, a coupon and both fees, then its challan | Every column of the challan and of its lines read back from the tables; only the two lines of goods, at their taxable value; `IssuedChallan` and `challansOf` agree |
| C2 | The same order asked again, after the settings changed | The same challan, with the consigner of its own moment |
| C3 | An order without an invoice, one whose invoice was taken back, a shop without details or without a signature | `invoice_not_found`, `invoice_taken_back`, `invoice_settings_incomplete`; nothing saved, no number counted |
| C4 | The shop moved to another state and changed its signature after the sale | The challan has the new consigner, GSTIN and signature; the invoice keeps the old ones |
| C5 | A challan is issued | `ChallanIssued` once, after the transaction, with the order, the number and the moment; no name in the log |
| C6 | The invoice and its PDF before and after a challan | The same in every column and every byte |

## The numbers (`ChallanNumbersTest`)

| Id | Case | Expected |
|---|---|---|
| N1 | Invoices, credit notes and challans in one financial year | Three series, each from 1 |
| N2 | Twelve challans at once in a year without one, and one of them fails in its last step, five rounds | Numbers 1 to 11 with no gap; nothing of the failed one; its repeat gets 12 |
| N3 | One order asked eight times at once, five rounds | One challan, the same answer to all eight |
| N4 | The last moment of 31 March and the first of 1 April in India | The last number of one year and number 1 of the next; read back the oldest first |
| N5 | Invoices, credit notes and challans issued at the same moment, five rounds | All three series whole |
| N6 | A year that has 9,999,998 challans | Number 9,999,999 has 16 signs; the next is refused with `invoice_numbers_used_up` |
| N7 | A refusal between two challans | It takes no number |

## What the database refuses (`ChallanRulesTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | The rights of the running shop | Only add and read, on all four tables; no delete |
| D2 | The owner of the tables changes or deletes a challan, a line or the row of a PDF | `issued_stays` |
| D3 | A copy with the next number | Saved, and rolled back |
| D4 | Any other number, of another form, or of 17 signs | `challans_no_gap`, `challans_number_once`, `challans_number_fits_its_parts`, `challans_number_length` |
| D5 | A day of another financial year in India | `challans_year_fits_the_day` |
| D6 | A second challan for an invoice | `challans_one_for_an_invoice` |
| D7 | One paisa more in the value, another value in each column of a line, the delivery fee as a line, the cable missing | `challans_carry_the_goods_of_the_invoice` |
| D8 | A challan without its lines, and a line that joins one of yesterday | `challans_carry_the_goods_of_the_invoice` |
| D9 | A challan older than its invoice | `challans_after_the_invoice` |
| D10 | A challan for an invoice that was taken back | `challans_of_a_standing_invoice` |
| D11 | An invoice prefix `DC`, and an invoice whose number begins with `DC` | `store_settings_invoice_prefix_not_reserved`, `invoices_number_not_of_a_challan` |

`TaxSettingsTest` refuses `DC` as a prefix with `invoice_prefix_reserved`, and lists the three new codes among those that belong to no field.
`TaxSettingsAdminTest` shows the refusal at its field over HTTP.

## The paper (`ChallanPrinterTest`)

Each text is read back out of the PDF.

| Id | Case | Expected |
|---|---|---|
| P1 | A phone and a lamp sent again inside the state, from an invoice with a coupon and both fees | The golden text, with every point of Rule 55(1), the first invoice and the reason, no fee and no column of tax |
| P2 | To another state | The state of delivery with its code as the place of supply; still no tax |
| P3 | Thirty lines | More than one page, the number of the challan on each, one total |
| P4 | A name in Hindi, HTML and a sign of the template in what was typed | Drawn and read aloud; printed as it was typed |
| P5 | The words on it | No word that only an invoice or a credit note says: no "Tax invoice", no "Original for recipient", no way to pay |
| S1 | One challan printed twice, by two printers | The same bytes, dated as the challan |
| S2 | A signature that is no picture | No PDF, and an error without a name |

`InvoicePrinterTest` L1 reads every file of the templates, the new one too: the theme's colours only, no way to put in a value as code, no long dash.

## The bytes of the other papers

The part of the seller now takes its heading.
The invoices that `InvoicePrinterTest` leaves in `target/invoices/` and the credit notes of `CreditNotePrinterTest` are printed with the code before the change and after it, and compared byte for byte.

## Making and keeping it (`ChallanPdfsTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | A challan is issued | A file, a row with its SHA-256, the same bytes handed out, named `delivery-challan-DC-...pdf`; no name in the log |
| M2 | Eight ask at once, beside the event | One and the same file |
| M3 | The store is down while a challan is issued | The challan stands, no row; the event is tried again, and the PDF is there |
| M4 | The event failed, the shop changed its settings, and somebody asks | The PDF is made, and shows the consigner of the challan's moment |
| M5 | The stored file was changed | `challan_unavailable`, an error in the log; the invoice's PDF is still handed out |
| M6 | The stored file is gone | `challan_unavailable`, and no new file |
| M7 | The PDFs of the invoice and of a credit note of other orders | Unchanged; the challan's is another file |
| M8 | An order without a challan, a number that no challan has | `challan_not_found` |
| M9 | The shop moved and changed its signature before the challan, and changed again after it | Read back for the PDF: the consigner and signature of the challan's moment, only its goods, and the invoice's buyer, place of supply and number |

## The list of papers for admins (`AdminInvoicesTest`)

| Id | Case | Expected |
|---|---|---|
| L1 | An invoice with a challan, one with a credit note, one that stands | `challan` with its number and moment only on the first; the list names no person |
| L2 | A search for `DC`, and for the whole number of a challan | Only the invoices with a challan |
| L3 | An admin downloads the challan by its number | The same file as `challanPdfOf`, named `delivery-challan-DC-...pdf`; 404 `challan_not_found` for a number that no challan has |
| L4 | A stranger and a shopper at that address | 401 and 403, also in the sweep of `WhoMayCallWhatTest` |

## GSTR-1 (`Gstr1Test`, `Gstr1FilesTest`, `Gstr1ExportTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | Invoices, credit notes and challans of one period | `docs.csv` has three rows, the third "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)" with the first and last number and the count |
| G2 | Two runs of challans with a gap between them, because the other numbers are of another period, after a credit note whose number would follow | Two rows of challans, after the rows of the other papers; the tables of sales are those without challans |
| G3 | The same documents with and without challans | Every other file is the same, but `docs.csv` and `summary.csv`; `documents.csv` has no challan |
| G4 | A GSTIN with only challans in the period | Its own folder, with the row in `docs.csv` and empty tables of sales |
| X1 | A real export with challans issued by the shop's own code, one of them in the next month | The row and the count in the ZIP, the value in `summary.csv`; the sums of the sales are the database's; no file but `docs.csv` names a challan |
| X2 | A challan issued by another admin between the export's query of the invoices and its query of the challans | The export does not show it, because both queries see the database of one moment; the next export does |
| E7, E12 | The export of #158 | Two queries, whatever the size: one for the invoices and credit notes, one for the challans, in one transaction that sees one moment; an index of the challans by day |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| B1 | The admin's list with an invoice that has a challan | The sentence with the number and the day, and a button |
| B2 | An admin presses it | Asked by the number of the challan, and saved as `delivery-challan-DC-26-27-000001.pdf` |
| B3 | The download is refused | The two sentences of the table below, and nothing saved |
| B4 | `invoice_taken_back` | The sentence of the table below, whole |

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The store does not answer | The admin reads "The delivery challan cannot be fetched just now. Please try again in a moment." |
| No challan has the number | "There is no such delivery challan." |
| The invoice was taken back when a replacement ships | "A credit note took this invoice back, so its goods cannot be sent again with a delivery challan.", on the admin's page of #435 |
| The settings are incomplete when a replacement ships | The sentence of `invoice_settings_incomplete`, on the admin's page of #435 |

## The reachability check

`InvoiceApi.issueChallan` writes `challans`, `challan_lines` and `challan_sequences`, and C1 reads each back.
`challan_pdfs` is written by the listener, and M1 reads it back.
L1 and L3 read the list and the PDF over HTTP.
No address issues a challan yet, because #435 builds the step that ships a replacement.

## Seen failing

Every new test class ran alone first and passed, and then every older class that the change touches.
The 14 PDFs of the older printer tests were compared byte for byte with those made before the change, and all were the same.
Each group of planted mistakes began with a run without a mistake, and nothing failed in it.
Then 70 planted mistakes, one at a time in a throw-away copy of the branch: 56 in the API and 14 in the website.
A planted mistake is a small wrong change made on purpose, to see that a test notices it.

- **68 made a test fail at once.** Among them: each word of the paper that only a challan has, the heading "Consigner" on an invoice, a quantity without its unit, `DC` allowed as a prefix of invoices in the code and in the table, the challans left out of table 13 or joined to the run of another paper, other words for its row, the summary without their count or value, a GSTIN with only challans without its files and another GSTIN's challans mixed in, the read-me, a second challan for a repeat, each refusal skipped, the moment not cut to microseconds, a number skipped, no event or the invoice's moment in it, the settings not held, the fees carried or counted in the value, the invoice's seller as the consigner, every rule of the tables, the PDF made or named or logged as an invoice's, the invoice's signature, the buyer's city, the lines read the wrong way round (M9), the search and the list of admins without the challan, the period of the export read to its end or newest first, and in the website the line of the list, its words and day, its button, its label, the name and the address of each download, and the sentences of the new refusals.
- **1 failed after a closer test of the API:** the export's two queries in a transaction of the default mode, READ COMMITTED, in which each query sees what was saved before it.
  No test had changed the database between the two queries, so nothing noticed it.
  X2 now issues a challan on another thread just before the export asks for the challans, through `Statements.between`, and checks that the export does not show it.
- **1 failed after a closer test of the website:** the sentence of `invoice_taken_back`, which no page shows before #435.
  `explain.test.ts` now reads it whole.

The PDF was looked at in a picture, page by page.
Nothing in the running shop can issue a challan before #435, so this ticket was not tried there; its browser test belongs to #435.

## Not covered, and why

- **An order that is not replaced:** `invoice` cannot know it (Rule 7), so #435's ship step refuses it and tests it.
- **The shopper's download, and the challan on the order's pages:** #435.
- **A challan in real browsers:** no address makes one before #435.
- **Whether the paper and the row are right in the eyes of the law:** the accountant answers that with #159.
