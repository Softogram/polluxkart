# Test plan: E15-07 The credit note as a PDF, and its download

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: READY (2026-12-25).**
Ticket: #388 (E15-07).
Design: [../low-level/issue-388-credit-note-pdf.md](../low-level/issue-388-credit-note-pdf.md)

## Words used below

- **Credit note:** the paper of GST (India's tax on sales) that takes an issued invoice back.
- **SHA-256:** a fingerprint of a file. Another file has another one.
- **Store:** where the PDFs lie: a private bucket at Amazon, or a folder on your own machine.
- **Event:** a message that one part of the program leaves for another one. It is tried again until it works.
- **Golden text:** the whole text that a file must hold, written down by hand, and compared letter by letter.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test that draws one part of the website in a made-up browser, with a stand-in for the API.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, person, address and GSTIN in the tests is made up.**
Whoever wants to look at the PDFs finds them in `api/invoice/target/invoices/` after the unit tests.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `CreditNotePrinterTest`, `InvoicePrinterTest` in `api/invoice/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `CreditNotePdfsTest`, `CreditNoteDownloadTest`, `CreditNoteRulesTest`, `InvoicesTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `make ci-heavy`, or one class with `./mvnw -B test -pl app -am -Dtest=...` |
| Component | `DownloadInvoice.test.tsx`, `OrderDetail.test.tsx`, and the test of the admin's list of invoices, all in `web/src/` | `pnpm test` in `web/` |
| Browser | `web/e2e/invoices.spec.ts` | `make ci-heavy` |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| Every amount on the paper is the invoice's, to the paisa | P1, P2, P3, M9, A1 |
| The same credit note always gives the same file, and the invoice's own PDF never changes | S1, M1, M2, M6, M7, M8, A1, and "The invoice's bytes" below |
| Another shopper gets the same answer as for an order that does not exist; a stranger 401 | A2, A3, A7 |
| Issuing a credit note never waits for its PDF | M3, M4, M5 |
| No name or address of a person in a log, a file name or an error | M1, M6, S2, A1, A8 |

## The paper (`CreditNotePrinterTest`)

Each text is read back out of the PDF.

| Id | Case | Expected |
|---|---|---|
| P1 | A phone that was returned, inside the state | The golden text, with every point of Rule 53(1A) |
| P2 | A parcel that came back from another state | One column IGST, that state as the place of supply, "The parcel came back undelivered" |
| P3 | Two rates, a coupon, an odd paisa and both fees, printed as an invoice and as its credit note | The table, the totals and the words are the same, letter by letter |
| P4 | A cash order, with both reasons | No word of a refund or a payment, and none that only an invoice says |
| P5 | Thirty lines | More than one page, the number of the credit note on each, one total |
| P6 | A name in Hindi, HTML and a sign of the template in what was typed | Drawn and read aloud; printed as it was typed |
| S1 | One credit note printed twice, by two printers | The same bytes, dated as the credit note |
| S2 | A signature that is no picture | No PDF, and an error without a name |

`InvoicePrinterTest` L1 now reads all four files of the template: the theme's colours only, no way to put in a value as code, no long dash.

## The invoice's bytes

The template of the invoice was taken apart, so that the two papers share their parts.
Nine invoices were printed with the code before the change and with the code after it, and compared byte for byte: all nine are the same.
They are the nine that `InvoicePrinterTest` leaves in `target/invoices/`: inside a state and to another one, an odd paisa, two rates with a coupon and both fees, unusual rates, twenty lines, very large amounts, HTML in what was typed, and Hindi.

## Making and keeping it (`CreditNotePdfsTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | A credit note is issued | A file, a row with its SHA-256, and the same bytes handed out; no name in the log |
| M2 | Eight ask at once, beside the event | One and the same file |
| M3 | The store is down while a credit note is issued | The credit note stands, no row; the event is tried again, and the PDF is there |
| M4 | The event failed, the shop moved, and somebody asks | The PDF is made, stays, and shows the shop as it was |
| M5 | Two more PDFs than the shop has connections to the database, while the store is slow | None of them holds a connection, and all PDFs come |
| M6 | The stored file was changed | `credit_note_unavailable`, an error in the log, no new file; the invoice's PDF is still handed out |
| M7 | The stored file is gone, and comes back | `credit_note_unavailable`; then the same PDF as before |
| M8 | The PDF of the invoice and its row, before and after | The same; the credit note's is another file |
| M9 | A credit note with four lines to another state, read back after the shop moved and changed its signature | Every field as it was issued |
| M10 | An order whose invoice stands, and one that was not shipped | `credit_note_not_found` |
| M11 | A second row for a credit note, a wrong fingerprint, a credit note that does not exist | Refused by the name of each rule |
| M12 | The shop, and the owner of the tables, change or delete a row | No right; `issued_stays` |

`CreditNoteRulesTest` D1 also lists the shop's rights on the new table, and `InvoicesTest` I7 the new method.

## Who may download it (`CreditNoteDownloadTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | The buyer, twice | The PDF with the order's own amounts, a file name without a person, not to be kept; no name in the log |
| A2 | Another shopper, and an admin at the shopper's address | 404 `order_not_found`, letter by letter as for no order; invoice is not asked |
| A3 | Somebody who is not signed in | 401 at both addresses |
| A4 | An order whose invoice stands | No number on its page; 404 `credit_note_not_found` |
| A5 | An order that was taken back | Both numbers on its page |
| A6 | An admin, by the number; and three numbers that no credit note has | The same file; 404 `credit_note_not_found` |
| A7 | The buyer at the admin's address | 403 |
| A8 | The file cannot be used | 503 `credit_note_unavailable` at both addresses, without a name or a place |

`WhoMayCallWhatTest` calls both addresses as every kind of visitor.

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| B1 | The shopper presses "Download credit note" | One request for this order, a PDF saved as `credit-note-CN-26-27-000012.pdf`, and a sentence |
| B2 | An admin presses it | Asked by the number of the credit note |
| B3 | Each refusal | Its sentence, and nothing saved |
| B4 | The page of an order that was taken back, and of one whose invoice stands | Both buttons in the part "GST invoice"; no word of a credit note |
| B5 | The admin's list with two invoices that were taken back and one that stands | A button at each of the two, with its own number |

## In real browsers

- **`invoices.spec.ts`:** at the admin's address of a credit note's PDF, a stranger gets 401, a shopper 403, and an admin 404 for a number that no credit note has.

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The store does not answer | "The credit note cannot be fetched just now. Please try again in a moment." |
| The invoice stands | No button. Whoever asks all the same reads "There is no credit note. An order gets one when it comes back and its invoice is taken back." |
| The session is over | The sentence that asks to sign in |
