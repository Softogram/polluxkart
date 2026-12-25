# Test plan: E15-02 GST invoices with numbers that have no gap

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25), every row passed.**
Ticket: #155 (E15-02).
Design: [../low-level/issue-155-issue-invoices-gapless-numbering.md](../low-level/issue-155-issue-invoices-gapless-numbering.md)

## Words used below

- **Financial year:** India's tax year, 1 April to 31 March.
- **Running number:** the place of an invoice in its financial year. A **gap** is one that no invoice has.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, person, address and GSTIN in the tests is made up.**

**Nobody can delete an invoice, not even a test.**
So each test that needs an empty financial year takes one of its own, from 2030 on, with a clock that stands in it.
Only the tests over the running shop's own clock share a year, and they look at their own invoices only.
The settings are put back after each test as a new shop has them.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `InvoiceNumberTest`, `IssueInvoiceTest` in `api/invoice/`; `DataExportsTest` in `api/app/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `InvoiceNumbersTest`, `InvoicesTest`, `InvoiceRulesTest`, `AdminInvoicesTest`, `DataExportTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/invoices/`, `web/src/app/admin/page.test.tsx`, `web/src/app/admin/tax-settings/DetailsForm.test.tsx`, `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/invoices.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| One invoice for each order, also when asked many times at once | N3, I3, D6 |
| No gap and no number twice with many at once, one of them taken back | N2, N5, D4 |
| The last second of 31 March and the first of 1 April in India | Y1, N4, D5 |
| The first invoice of an empty database, and of each year | N1 |
| Every amount equal to the order's, to the paisa | A2, I2, I8, D7, D8 |
| Nothing that changes later alters an issued invoice | I1, I3, I8 |
| No way to edit or delete one | I7, D1, D2, L8 |
| Never more than 16 signs | Y2, Y3, N6, D4 |
| The prefix stays once the year has an invoice | N7, N8, L9, W7 |
| Nothing is issued while the settings lack something | I4 |

## The number (`InvoiceNumberTest`)

| Id | Case | Expected |
|---|---|---|
| Y1 | Moments around midnight in India on 31 March and 1 April, and of a century's end | The year of the day in India |
| Y2 | Prefixes of 1 to 3 signs with small and large running numbers | At least six digits, and a seventh where 16 signs have room |
| Y3 | A number of 17 signs | `invoice_numbers_used_up` |
| Y4 | The days of the list's search | From midnight to midnight in India |

## What a caller may ask for (`IssueInvoiceTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | An order that adds up | Taken |
| A2 | Each sum one paisa beside that of the lines | Refused |
| A3 | No line of goods | Refused |
| A4 | IGST inside one state, CGST and SGST between two | Refused |
| A5 | A line that does not add up, goods without a product, a fee with one | Refused |

## The numbers under load (`InvoiceNumbersTest`)

| Id | Case | Expected |
|---|---|---|
| N1 | The first invoice of a year of which the database knows nothing | Number 1 |
| N2 | Twelve orders at once in a year without an invoice, and one of them fails in its last step | Eleven invoices with the numbers 1 to 11 |
| N3 | One order asked for many times at once | One invoice, and everybody gets it |
| N4 | The last second of 31 March and the first of 1 April in India | The last number of the old year; number 1 of the new one |
| N5 | Refusals between two invoices | The next invoice has the next number |
| N6 | Number 1,000,000 with a prefix of two signs, and of three | 16 signs; refused |
| N7 | Another prefix once the year has an invoice, and in the next year | `invoice_prefix_in_use`; taken |
| N8 | An admin changes the prefix while the year's first invoice is issued | One of the two is first, and the invoices fit the settings |

## One invoice (`InvoicesTest`)

| Id | Case | Expected |
|---|---|---|
| I1 | Every column of the invoice and its lines, read back from the tables | As asked, with the seller of that moment |
| I2 | The worked examples of [data-model.md](../high-level/data-model.md) | To the paisa |
| I3 | A repeat after the settings changed, lack something, or name another state | The same invoice |
| I4 | The details missing, the signature missing, the shop in another state | `invoice_settings_incomplete` twice, `invoice_state_changed` |
| I5 | The event `InvoiceIssued` | One for each invoice; none for a repeat or a failure |
| I6 | The invoices of some orders | Those only, the oldest first |
| I7 | The methods of `InvoiceApi` | None changes or deletes an invoice |
| I8 | An order placed over HTTP; then its product, its address and the settings change | The amounts that the order stores; the invoice stays; no name in the log |

## The database as a second door (`InvoiceRulesTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | The rights of the running shop | Adds and reads; neither changes nor deletes; does not write the counter |
| D2 | The owner of the tables changes or deletes an invoice, a line, a signature | `issued_stays` |
| D3 | A copy with the next number | Saved, so each refusal below has its own reason |
| D4 | A number left out, taken twice, of another form, of 17 signs, with another prefix | Refused by the name of its rule |
| D5 | A year that is not that of the day in India | `invoices_year_fits_the_day` |
| D6 | A second invoice of an order | `invoices_one_for_an_order` |
| D7 | Each sum alone one paisa beside the lines, IGST on an invoice to another state | `invoices_add_up` |
| D8 | An invoice, and a line, that do not add up | Refused by name |
| D9 | An invoice without lines; a line that joins a saved invoice | `invoices_add_up` |
| D10 | A picture of a signature under another fingerprint | Refused by name |

## The list over HTTP (`AdminInvoicesTest`)

| Id | Case | Expected |
|---|---|---|
| L1 | Three invoices | The newest first, each with exactly the fields of the design, and no person |
| L2 | A part of a number, in small letters, and with `%` or `_` | Found; both signs mean themselves |
| L3 | A first and a last day | Days in India, both counted in full |
| L4 | Pages of two | Each invoice on exactly one page; a page behind the last still counts them |
| L5 | One page | One statement in the database |
| L6 | A wrong page, size, day, or a number that is too long | 400 |
| L7 | A stranger, a shopper, an admin without a code | 401, 403, 403 |
| L8 | `POST`, `PUT`, `PATCH` and `DELETE` on the list and on one invoice | Refused, and the invoice is as before |
| L9 | An admin saves another prefix once the year has an invoice | 409 `invoice_prefix_in_use`, and nothing changed |

## The shopper's copy (`DataExportTest`, `DataExportsTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | Two shoppers with an order and an invoice each, and a new account | Each copy has only its own, with name, address and amount; none for the new account |
| E2 | invoice answers with an invoice of another order | It stays out |
| E3 | invoice does not answer | No half file; the request is written down as failed |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | Two invoices, one of the first hour of 1 April in India | Number, moment in India, state, link to the order, total and GST |
| W2 | A search and a page in the address | Asked of the API; kept in the fields and in the links to the other pages; an unknown name is left out |
| W3 | Nothing matches | Each filter in words, with a link that takes it away |
| W4 | No invoice at all, and exactly one | "No invoice yet" with what makes one; "One invoice" |
| W5 | The API fails, or refuses a filter | "That did not work" with its reference; "not found" |
| W6 | The list is on its way | Boxes, and a sentence for a screen reader |
| W7 | `invoice_prefix_in_use` in the tax settings | Its sentence at the prefix |
| W8 | The admin menu, the title and the heading | "Invoices", also built on the server |

## In real browsers (`invoices.spec.ts`)

One test, at the size of a phone, of an iPhone and of a laptop. axe finds nothing on any of its pages.

1. An admin opens "Invoices" from the admin menu.
2. Looks for a number that no shop has: "Nothing matches your filters".
3. Adds a last day, then takes the number away: the address keeps the day.
4. A browser that is not signed in asks for the list: 401. A shopper: 403.

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The database, when an admin opens the list | "That did not work" with its reference (W5) |
| The settings lack something, or the shop moved, when an order is shipped | Its sentence; #149 shows it. No number is lost (N5) |
| The answer of `issue` gets lost | The same invoice when asked again (I3, N3) |

## The reachability check

I8 places an order over HTTP as a shopper, issues its invoice and reads it from the tables.
L1 reads invoices through every filter of the API as an admin.
Nobody can issue one over HTTP yet, because #149 builds that.

## Not covered, and why

- **Shipping an order that issues its invoice:** #149.
- **A row of the list in a real browser:** no address makes an invoice before #149. W1 draws the row, and it was looked at by hand in the running shop.
- **How the invoice looks on paper:** #156.

## Seen failing

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed each time.
The build stops at the first part whose tests fail, so a mistake that a unit test notices may have more rows that would notice it.

**The API: 78 mistakes, all noticed.**

Three of the first round were not, and each said something about the code:

- Two comparisons in the trigger `invoices_add_up` could never refuse anything: that of the total, and "no line at all".
  The rules of each row already make the total out of the value and the taxes. Both are gone from the trigger.
- The missing comparison of SGST was hidden by the one of the total, and by test cases that moved a paisa between two sums. D7 changes one sum alone now.

"No lock on the settings" was noticed by N3 and N8, but not by N2: the row of the signature is held too, and that second lock kept the order.
Without both, N2 fails as well.

| Mistake | Noticed by |
|---|---|
| 17 or 15 signs, five digits, the year written as 99-100 | Y2, Y3, Y1 |
| The year by the server's clock, of the calendar, or ending a month early | Y1 |
| No lock on the settings; no lock at all; an order looked for before the lock | N3, N8; N2, N3, N8; N3 |
| A repeat not looked for | N3, I3, I5 |
| Issued with incomplete settings, or for an order taxed from another state | I4; N5, I4 |
| The clock not cut to microseconds | N4 |
| Numbers that begin at 2, or no transaction | N1 to N6 and more |
| No event, or one for a repeat | I5 |
| The prefix may always change, is compared with the wrong year, or its change holds nothing | N7, N8, L9; N7, L9; N8 |
| A sum of the request not compared, fees alone, any kind of GST, a line of nothing or one that does not add up | A2 to A5 |
| The buyer's name in what a log would print | A1 |
| A second line of an address lost, a state in the wrong column, CGST and SGST changed places, no choices | I1, I2, I8, L1, E1 |
| The list: the wrong order, capitals only, `%` as any sign, wrong days, wrong pages, half of the GST | L1 to L4, Y4 |
| The list at an address for shoppers, any size of a page | L7 and more, L6 |
| The database takes a gap, two prefixes, 17 signs, other parts, the year of UTC, or two invoices for an order | D4, D4, D4, D4, D5, D6 |
| The running shop or the owner of the tables may change something | D1, D2 |
| The database takes a tax that does not fit, an invoice beside its lines by any one sum, a missing or a later line | D8, D7, D8, D9 |
| A signature under any name | D10 |
| The copy of a shopper with other orders' invoices, without any, or with the wrong number | E2, E1 |

**The website: 24 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| A filter not asked for, or the wrong one; always the first page | W2 |
| A field that forgets what was typed; a link to a page that forgets the filters | W2 |
| Another filter that keeps the old page; a day as the address writes it; no filter named | W3 |
| "No invoice yet" with a filter, or never; one counted as many | W3, W4 |
| The count of the page in place of all; the state or the moment as the API writes it | W2, W1 |
| The total as the GST; a link to the wrong order | W1 |
| The page throws when the list does not come | W5 |
| Nothing said while it loads | W6 |
| The prefix's mistake at no field | W7 |
| Another name in the menu, or another title | W8 |
