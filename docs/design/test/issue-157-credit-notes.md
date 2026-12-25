# Test plan: E15-04 Credit notes

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25), every row passed.**
Ticket: #157 (E15-04).
Design: [../low-level/issue-157-credit-notes.md](../low-level/issue-157-credit-notes.md)

## Words used below

- **Credit note:** the paper of GST (India's tax on sales) that takes an issued invoice back.
- **Financial year:** India's tax year, 1 April to 31 March.
- **Gap:** a number of a year that no credit note has.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, person, address and GSTIN in the tests is made up.**

**Nobody can delete a credit note, not even a test.**
So each test takes a financial year of its own for its credit notes, from 2030 on, with a clock that stands in it.
The invoices that they take back all lie in 2005-06, which these tests share.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `InvoiceNumberTest`, `TaxSettingsTest` in `api/invoice/`; `DataExportsTest` in `api/app/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `CreditNoteNumbersTest`, `CreditNotesTest`, `CreditNoteRulesTest`, `AdminInvoicesTest`, `TaxSettingsAdminTest`, `DataExportTest`, all in `api/app/` | `make ci-heavy`, or one class with `./mvnw -B test -pl app -am -Dtest=...` |
| Component | `web/src/app/admin/invoices/`, `web/src/app/admin/tax-settings/DetailsForm.test.tsx` | `pnpm test` in `web/` |
| Browser | `web/e2e/invoices.spec.ts` | `make ci-heavy` |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| One credit note for an invoiced order, with the invoice's number and day; a repeat gives the same one | C1, C4, N3, D6 |
| Numbers without a gap in their own series, with many at once and one that fails | N1, N2, N5, N7, D3, D4 |
| No number that an invoice could have | Y3, D11 |
| Every amount the invoice's, to the paisa | C1, C2, D7, D8, D9 |
| An order without an invoice is refused with a code that stays | C6, N7 |
| The invoice and its PDF are unchanged | C3 |
| The financial year at midnight on 31 March in India | N4, D5 |
| The rule for the deadline of the law | Y2, C9, A2 |

## The number, the deadline and the prefix (`InvoiceNumberTest`, `TaxSettingsTest`)

| Id | Case | Expected |
|---|---|---|
| Y1 | Number 12, and number 9,999,999 | `CN/26-27/000012`; 16 signs |
| Y2 | Moments around midnight in India after 30 November | Late from the first moment of 1 December |
| Y3 | `CN` as the prefix of invoices | `invoice_prefix_reserved` |

## The numbers under load (`CreditNoteNumbersTest`)

| Id | Case | Expected |
|---|---|---|
| N1 | The first credit notes of a year that has invoices | Numbers 1 and 2; the invoices go on with their own |
| N2 | Twelve at once in a year without one, and one of them fails in its last step, in five rounds | Eleven with the numbers 1 to 11, nothing of the failed one, and its repeat is number 12 |
| N3 | One order asked for eight times at once, with both reasons, in five rounds | One credit note, and everybody gets it |
| N4 | The last moment of 31 March and the first of 1 April in India | The last number of the old year; number 1 of the new one |
| N5 | Six invoices and six credit notes at once, in five rounds | Neither series has a gap |
| N6 | Number 9,999,999, and the one after it | 16 signs; `invoice_numbers_used_up`, and nothing is counted |
| N7 | A refusal between two credit notes | The next one has the next number |

## One credit note (`CreditNotesTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | An invoice over two products and two fees, with a discount and two GST rates: every column read back from the tables | The invoice's sums and lines, its number and its moment |
| C2 | An invoice to another state | IGST, and no CGST or SGST |
| C3 | The invoice, its lines, its signature, its PDF and the PDF's row, before and after | The same; asked for again, the same invoice |
| C4 | A repeat with another reason, in another year, after the shop moved | The same credit note, with its first reason |
| C5 | A shop without any tax settings | Issued |
| C6 | An order without an invoice | `invoice_not_found`, and nothing is counted |
| C7 | The event `CreditNoteIssued` | One for each; none for a repeat or a failure |
| C8 | The credit notes of some orders | Those only, the oldest first |
| C9 | One in the last second of 30 November, and one in the first moment of 1 December | Both issued; the log names the late one only, and no person |

## The database as a second door (`CreditNoteRulesTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | The rights of the running shop | Adds and reads; neither changes nor deletes; does not write the counter |
| D2 | The owner of the tables changes or deletes a credit note, or a line | `issued_stays` |
| D3 | A copy with the next number, over another invoice | Saved, so each refusal below has its own reason |
| D4 | A number left out, taken twice, of another form, series or year, of 17 signs | Refused by the name of its rule |
| D5 | A year that is not that of the day in India | `credit_notes_year_fits_the_day` |
| D6 | A second one for an invoice; an unknown reason | Refused by name |
| D7 | Each sum alone one paisa beside the invoice | `credit_notes_equal_the_invoice` |
| D8 | Each column of a line alone with another value | `credit_notes_equal_the_invoice` |
| D9 | One without lines; a line that joins a saved one | `credit_notes_equal_the_invoice` |
| D10 | One at the moment of its invoice, and a microsecond before | Saved; `credit_notes_after_the_invoice` |
| D11 | `CN` as the prefix of invoices, over HTTP and by hand; an invoice that begins with `CN` | `invoice_prefix_reserved`; refused by name |

## The list of invoices over HTTP (`AdminInvoicesTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | An invoice that stands, one taken back in time, one too late; searches by each number and by `CN` | `creditNote` is null, or has exactly the fields of the design; `CN` finds those that were taken back |
| A2 | The same two | `late` is false and true |

The rows L1 to L9 of [#155](issue-155-issue-invoices-gapless-numbering.md) hold as before: one query for a page, and no person in it.

## The shopper's copy (`DataExportTest`, `DataExportsTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | Two shoppers with a credit note each, and a new account | Each copy has only its own; none for the new account |
| E2 | invoice answers with a credit note of another order | It stays out |
| E3 | invoice does not answer | No half file; the request is written down as failed |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | An invoice that stands, one that came back, one returned too late | Nothing; the number, the day in India and why; also the advice to ask the accountant. All three keep their download |
| W2 | `invoice_prefix_reserved` in the tax settings | Its sentence at the prefix |

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The answer of `issueCreditNote` gets lost | The same credit note when asked again (C4, N3) |
| A step in the middle of issuing | Nothing is saved and no number is lost (N2) |
| The order has no invoice | The sentence for `invoice_not_found`; #151 and #152 show it |

## The reachability check

E1 issues credit notes through the interface of the running shop and reads them in the shoppers' own copies over HTTP.
A1 reads them as an admin over HTTP.
Nobody can issue one over HTTP yet, because #151 and #152 build that.

## Seen failing

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.
The build stops at the first part whose tests fail, so a mistake that a unit test notices may have more rows that would notice it.

**The API: 69 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| No lock; a repeat not looked for, or looked for before the lock | N2, N3, N5; N3, C4, C7; N3 |
| Numbers that begin at 2, that follow the invoices' or the invoice's year; no transaction | N1 to N5 and more |
| The clock not cut to microseconds | N4 |
| Another prefix; `CN` allowed for invoices, in the settings, by the database or on an invoice | Y1, Y3; Y3; D11 |
| No event, or one for a repeat | N2, C7; C7 |
| The number or the moment of the invoice lost | C1, C4, N4 and more |
| Refused in a shop without settings; another code for an order without an invoice | C5; C6 |
| Late a day too early or too late, in the wrong year, or by the server's clock | Y2 |
| The log never says late, always does, or takes the wrong year | C9 |
| Always the same reason, sums that changed places, a line or a discount lost | C1, N3, A1 |
| The newest first, or the years mixed | N4, C8 |
| The list: the search knows no credit notes, invoices that stand are lost, the wrong moment, never or always late | A1, A2, and L1 to L4 of #155 |
| The database takes a gap, a number twice, 17 signs, other parts, the year of UTC | D4, D5, N4 |
| The database takes two for an invoice, any reason, one older than its invoice, or none at the moment of its invoice | D6, D10 |
| The running shop or the owner of the tables may change something | D1, D2 |
| Any one sum not compared with the invoice, other lines, a missing or a later line | D7, D8, D9 |
| The copy of a shopper with others' credit notes, without any, or with the wrong number | E2; E1, E3; E1 |

**The website: 9 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| Nothing said of a credit note, its number lost, the moment as the API writes it, the reasons changed places | W1 |
| Always or never too late; no download any more once taken back | W1 |
| The refused prefix without its sentence, or not at its field | W2 |

## Also repaired

GitHub's slower machine showed two tests that could fail without a fault of the shop. Neither is about credit notes.

**Counting what a page asks.** Two helpers count what a page asks: `Statements` the questions to the database, `ServiceCalls` those to other services.
Both also counted the listeners of earlier tests, which work on threads of their own.
On GitHub's slower machine one of them was still at work while `OrderConfirmationTest` counted, and that test failed.
Both leave listeners out now. `CountingTest` failed before the repair and passes after it.

**A damaged PDF of an invoice** (row A8 of [#156](issue-156-invoice-pdf-download.md)).
The shopper's download and the listener may make the same PDF at the same moment, which is allowed because both write the same bytes.
The test damaged the file after the download, and the listener then wrote the good one over it.
It waits for the listener now. With a listener that was held back on purpose, it failed before the repair and passes after it.

## Not covered, and why

- **A parcel that comes back, or a return, that asks for the credit note:** #152 and #151.
- **A credit note in a real browser:** no address makes one before those tickets. W1 draws the row, and it was looked at by hand in the running shop.
- **The PDF:** #388.
