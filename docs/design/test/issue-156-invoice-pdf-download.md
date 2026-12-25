# Test plan: E15-03 The invoice as a PDF, and its download

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25), every row passed.**
Ticket: #156 (E15-03).
Design: [../low-level/issue-156-invoice-pdf-download.md](../low-level/issue-156-invoice-pdf-download.md)

## Words used below

- **SHA-256:** a fingerprint of a file. Another file has another one.
- **Store:** where the PDFs lie: a private bucket at Amazon, or a folder on your own machine.
- **Script:** the letters of a language, such as those of Hindi.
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
| Unit | `InvoicePrinterTest`, `TypedTest`, `InWordsTest`, `InvoiceStoreTest` in `api/invoice/`; `MoneyTest` in `api/shared-kernel/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `InvoicePdfsTest`, `InvoiceDownloadTest`, `InvoicesTest`, `InvoiceRulesTest`, `SettingsTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `./mvnw -B test -pl app -am` |
| Component | `DownloadInvoice.test.tsx`, `OrderDetail.test.tsx`, and the tests of the admin's pages for invoices and one order, all in `web/src/`; `web/tests/logo-files.test.tsx` | `pnpm test` in `web/` |
| Browser | `web/e2e/invoices.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| One stored PDF for each invoice, whose SHA-256 fits | M1, M2, M9, S1 |
| Every field of Rule 46, and every amount as the invoice stores it | G1 to G5, I1 |
| Amounts grouped in lakhs and crores | G1, G2, P2, and the cases of `MoneyTest` |
| The owner downloads it; another shopper gets 404, a stranger 401 | A1, A2, A3 |
| An order without an invoice gets a clear code | A4, M8 |
| Signs of HTML in a name or an address are printed as text | P3, L1 |
| No public address of a file | F2, F4, A8 |

## The paper (`InvoicePrinterTest`)

Each text is read back out of the PDF.

| Id | Case | Expected |
|---|---|---|
| G1 | A phone for ₹1,18,000 inside the state | The golden text: value 1,00,000.00, CGST and SGST 9,000.00 each |
| G2 | The same phone to another state | The golden text: one column IGST, 18,000.00 |
| G3 | A cable for ₹999, whose tax has an odd paisa | 846.61, 76.20 and 76.19, as stored |
| G4 | Two rates, a coupon, both fees, in cash | A column for the discount; each fee a line without HSN and quantity; the sums |
| G5 | A rate of nothing, and one of a quarter of a percent | "0%", and "0.125%" for each half |
| P1 | Twenty lines with long names | More than one page, the head of the table on each with lines, each line whole, one total |
| P2 | Amounts near a hundred crore, with every column, and a name of 120 letters without a space | Every amount whole with room between; the name goes on in the next line |
| P3 | HTML, a script, an address to load, and `U+FFFF` in what was typed | Printed as it was typed, and `U+FFFF` left out |
| P4 | A name, an address and a town in Hindi | Pictures with their text for reading aloud; the state's number still stands below |
| P5 | The fonts, the paper, the links | Our three fonts inside; A4; no link |
| S1 | One invoice printed twice, by two printers | The same bytes, dated as the invoice |
| S2 | A signature that is no picture | No PDF, and an error without a name |
| L1 | The template | The theme's colours only; no way to put in a value as code; no long dash |

## What people typed (`TypedTest`), and the words (`InWordsTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | Letters that our font has, also `<`, `&`, `₹` and Polish or Turkish ones | Text, as typed |
| T2 | A name and a town in ten scripts of India | A picture with ink, and a font of ours for every letter |
| T3 | A sign that stands before its letter | Drawn joined, narrower than letter by letter |
| T4 | A long text | The next line, never wider than its place |
| T5 | Signs that no page can hold | Left out |
| T6 | Chinese and a smiling face | An empty box; the rest is there |
| W1 | From one paisa to more than a thousand crore | The words, with lakh and crore |

## The store (`InvoiceStoreTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | A file put into a folder twice | Read back; no half file stays |
| F2 | The rights of a file in the folder | Its owner only |
| F3 | A file that is not there | An error |
| F4 | A file put at Amazon | One `PUT` as a PDF, which asks for no public right |
| F5 | A file read at Amazon | One `GET`, the same bytes |
| F6 | Amazon refuses, or says nothing | An error in time, after one try |

## Making and keeping it (`InvoicePdfsTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | An invoice is issued | A file, a row with its SHA-256, and the same bytes handed out; no name in the log |
| M2 | Eight ask at once, beside the event | One and the same file |
| M3 | The store is down while an invoice is issued | The invoice stands, no row; the event is tried again, and the PDF is there |
| M4 | The event failed, and somebody asks | The PDF is made, and stays |
| M5 | The stored file was changed | `invoice_unavailable`, an error in the log, and no new file |
| M6 | The stored file is gone, and comes back | `invoice_unavailable`; then the same PDF as before |
| M7 | The shop moves before a late PDF | The shop as it was |
| M8 | An order without an invoice | `invoice_not_found` |
| M9 | A second row for an invoice, a wrong fingerprint, an invoice that does not exist | Refused by the name of each rule |
| M10 | The shop, and the owner of the tables, change or delete a row | No right; `issued_stays` |
| M11 | The answer between services written into a log | The file's name alone |
| M12 | An invoice with four lines to another state, read back after the shop moved and changed its signature | Every field as it was issued |
| M13 | Two more PDFs than the shop has connections to the database, while the store is slow | None of them holds a connection, the next invoice is issued, and all PDFs come |

`InvoiceRulesTest` D1 also lists the shop's rights on the new table, and `InvoicesTest` I1 the two new columns.

## Who may download it (`InvoiceDownloadTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | The buyer, twice | The PDF with the order's own amounts, a file name without a person, not to be kept; no name in the log |
| A2 | Another shopper, and an admin at the shopper's address | 404 `order_not_found`, letter by letter as for no order; invoice is not asked |
| A3 | Somebody who is not signed in | 401 at both addresses |
| A4 | An order that was not shipped | No number on its page; 404 `invoice_not_found` |
| A5 | An order with an invoice | Its number, to the shopper and to admins |
| A6 | An admin, by the number; and four numbers that no invoice has | The same file; 404 `invoice_not_found` |
| A7 | The buyer at the admin's address | 403 |
| A8 | The file cannot be used | 503 `invoice_unavailable` at both addresses, without a name or a place |

`WhoMayCallWhatTest` calls both addresses as every kind of visitor, and `SettingsTest` starts the API without the setting and with wrong ones.

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| B1 | The shopper presses the button | One request, a PDF saved as `invoice-PK-26-27-000123.pdf`, and a sentence |
| B2 | An admin presses it | Asked by the number of the invoice |
| B3 | Each refusal | Its sentence, nothing saved, the focus stays, and the next press works |
| B4 | Two presses at once; the page before its script | One request; the button says that it cannot be pressed |
| B5 | An order with an invoice, pressed, and two orders without | The part under the amounts, which asks for this order and never as an admin; no word of an invoice |
| B6 | The admin's list, and an order with and without an invoice | A button on each row and on the order; none |

## In real browsers

- **`invoices.spec.ts`:** a stranger gets 401 at the admin's address of a PDF, a shopper 403, an admin 404 for a number that no invoice has.
- **Looked at once by hand (2026-12-25), on a laptop, a phone and an iPhone:** a real order of the running shop with a name in Hindi got its invoice by hand, because nothing issues one yet.
  The shopper downloaded it, two places of the admin gave the same file, another shopper got 404, and no address of the shop served the file.
  The PDF from inside the container shows Hindi and Bengali as they are written, and `<b>` as it was typed.
  From #149 on, a browser test does this with a shipped order.

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The store does not answer | "The invoice cannot be fetched just now. Please try again in a moment." |
| The order was not shipped yet | No button. Whoever asks all the same reads "There is no invoice yet. An order gets it when it is shipped." |
| The session is over | The sentence that asks to sign in |
| The network is gone | "We could not reach" the shop, and to try again |

## Planted mistakes

**In the API, 148.** Among them each value that the template puts in, left out once, and amounts, names and days that changed places.
Eleven were not noticed at first, or cannot be:

- **Five led to a better test or template.**
  The template's example had the same GSTIN and the same order number as the tests, so a lost value was not seen. Its examples differ now.
  The signature of today, the lines in another order and the shop's state as the buyer's were not seen when the invoice is read back. M12 reads all of it.
- **Two were lines that never did anything,** and are gone: the words for a total of nothing, which the database refuses, and a text for the log that held no name anyway.
- **Two change only how the columns share the space** that is left: the width of IGST and that of the total.
- **Two take away one of two doors.** One of the two limits of time at Amazon was taken away, and the other one still ended the call. Without both, the test never ends.
  The rule that nothing is fetched cannot be reached through what somebody types, because that is always text. With a picture from another address put into the template by hand, the PDF was refused and the address was never asked. Without the rule it was asked three times.

**In the website, 22.** Two were not noticed at first: the shopper's page that asks at the admin's address, and the sentence for a browser without JavaScript. B5 looks at both now.

## What is not tested here

- **Amazon's real storage.** A stand-in plays it. The first real file is a step before launch.
- **How it looks on paper.** Looked at by eye; the accountant and the owner see real ones before launch.
- **Whether the text satisfies the law.** That is the accountant's to say.
- **The way from shipping to the PDF** in a browser: #149.
