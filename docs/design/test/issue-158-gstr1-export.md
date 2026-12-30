# Test plan: E15-05 The GSTR-1 export for the accountant

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-28), every row passed.**
Ticket: #158 (E15-05).
Design: [../low-level/issue-158-gstr1-export.md](../low-level/issue-158-gstr1-export.md)

## Words used below

- **GST (Goods and Services Tax):** India's tax on sales.
- **GSTR-1:** the regular return in which a shop tells the tax office what it sold. It has numbered tables.
- **GSTIN:** the number under which a shop is registered for GST.
- **Paper:** an invoice, or a credit note, which takes a whole invoice back.
- **CSV:** a table as plain text. **ZIP:** several files packed into one.
- **Golden file:** the whole text that a file must hold, written down beforehand, and compared letter by letter.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Component test:** a test that draws one part of the website in a made-up browser, with a stand-in for the API.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, person, sale and GSTIN in the tests is made up.**
Whoever wants to look at an export finds one in `api/invoice/target/gstr-1/` after the unit tests.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `PeriodTest`, `CsvTest`, `Gstr1Test`, `Gstr1FilesTest` in `api/invoice/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `Gstr1ExportTest`, `Gstr1OfRealOrdersTest`, `SettingsTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `make ci-heavy`, or one class with `./mvnw -B test -pl app -am -Dtest=...` |
| Component | `gstr1.test.ts`, `gstr-1/page.test.tsx`, `words.test.ts`, and the test of the admin's list of invoices, all in `web/src/`; `web/tests/addresses.test.ts` on the built website | `pnpm test` in `web/` |
| Browser | `web/e2e/invoices.spec.ts` | `make ci-heavy` |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| Every paper of the period, by its day in India, and none from outside | P1, E1, E2, O1 |
| The sections add up to the invoices minus the credit notes, to the paisa | T12, G1, E3, O1, O2 |
| The ranges show the first number, the last one and how many, for each series, and match the rows | T8, G1, E1, O2 |
| The end of a month and of a quarter at midnight in India | P1, E1, E2 |
| Only admins who entered their code, and the sweep covers the address | E9, `WhoMayCallWhatTest` |
| Each export writes one entry into the history | E6 |
| The accountant reviews the first real export | #159, because no real invoice exists before the shop opens |

## The period (`PeriodTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | Months and quarters, over the end of a year and in a leap year | From midnight to midnight in India, 18:30 the day before in UTC |
| P2 | Each month of a year | It is in one quarter, of one financial year |
| P3 | Its names | `2026-12`, `2026-10 to 2026-12`, and the words of the read-me |

## A cell of a file (`CsvTest`)

| Id | Case | Expected |
|---|---|---|
| V1 | A table | Rows that end as spreadsheets want it |
| V2 | A formula, a comma, a quote, a new line, letters of another script | Refused |
| V3 | A row with a cell too few or too many | Refused |
| V4 | Amounts, also below zero and the largest one | Rupees with two digits, never rounded |
| V5 | GST rates | Percent with two digits |
| V6 | Moments around midnight, and September | The day in India, such as `30-Sep-2026` |
| V7 | Every state and territory | Can stand in a cell |

## The tables (`Gstr1Test`)

| Id | Case | Expected |
|---|---|---|
| T1 | ₹1 lakh and one paisa more, inside the state and to another one | Listed one by one only above ₹1 lakh and to another state |
| T2 | Another limit, and an invoice with two rates that is above it only as a whole | Listed, with a row for each rate |
| T3 | A credit note over a large sale of an earlier month, and over a small one | Table 9B; taken off table 7 |
| T4 | The last moment of 30 November after the financial year, and the next one | Counted; `late` and in no table |
| T5 | Several sales to two states with two rates | One row for each state and rate |
| T6 | Sold and taken back in one period; the same with one paisa left | No row; a row |
| T7 | Both fees | Rows of their own without an HSN code and with the quantity 0 |
| T8 | Numbers in any order, two series, a gap | Runs without a gap, each with its count |
| T9 | Nothing | Empty tables |
| T10 | One paisa between a paper and its lines, in each sum, and two mistakes that cancel out in the total | No tables, an error |
| T11 | Sums too large for a number, each of the five by itself, up and down | An error, never another number |
| T12 | Many made-up months | Tables 5, 7 and 9B, table 12 and the papers have the same sums, tax by tax |

## The files (`Gstr1FilesTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | A month with every kind of paper | Golden files. Their amounts come from a separate small program, not from the shop's code |
| G2 | The same month twice | The same bytes |
| G3 | A month without a paper | Every file with its headings |
| G4 | The last moment of the month in India, and the next one | "Not over yet", then not |
| G5 | Two GSTINs in one month | A folder for each, and nothing mixed |

## Over HTTP, with a real database (`Gstr1ExportTest`)

The invoices and credit notes come from the shop's own code. Each test that issues some has a financial year of its own, because an export holds everything of its months.

| Id | Case | Expected |
|---|---|---|
| E1 | Papers a thousandth of a second before midnight in India at the end of a month, at midnight, and at the end of the next one | Each in its own month; the ranges match the rows |
| E2 | The same for a quarter, asked for by each of its three months | The same three papers; none in the quarter before |
| E3 | Large, small and mixed sales of April, taken back in May | Every sum equals what SQL adds up from the two tables, for April, May and the quarter; a state below zero |
| E4 | ₹1 lakh and one paisa more, with the setting of the running shop | Only the second one is listed one by one |
| E5 | The answer itself | A ZIP with a name, not to be kept; no buyer, address, product or order number in any file |
| E6 | Two exports with one refused in between | Two entries in the history, with the admin and the months |
| E7 | One invoice, and seven with six credit notes | One query for each. Two since #434, the second for the delivery challans, whatever their number |
| E8 | Months that do not exist or are outside 2000 to 2099, no month, no span, an unknown span | 400 `validation_failed` or `malformed_body`; the first and the last month work |
| E9 | A stranger, a shopper, an admin without the code, an admin, a `GET`, another website | 401, 403, 403 `totp_required`, 200, 405, 403 `csrf_invalid` |
| E10 | The shop moves to another state in the middle of a month | Two folders; a credit note stays with the GSTIN of its invoice |
| E11 | An invoice that does not add up, which the database would refuse a moment later | No file, and no entry in the history |
| E12 | The indexes of the two tables | Each has one by its day |
| E13 | Two credit notes over sales of the year before, a thousandth of a second before 1 December in India and at that moment | The first one counts; the second one is `late`, with the number and the day of its invoice, and in no table |

## Orders shipped and sent back for real (`Gstr1OfRealOrdersTest`)

| Id | Case | Expected |
|---|---|---|
| O1 | Shoppers order at the checkout, an admin ships two orders and records that one came back, all by the shop's own addresses | Each invoice with the order's own amounts, and the credit note with exactly the opposite |
| O2 | The whole current month, with the papers of every other test | The tables and the late credit notes add up to the papers; the ranges count each number once |

O2 counts the numbers of invoices and credit notes in table 13 against the list of every document, and those of the delivery challans against the summary.
Since #434, table 13 also counts the delivery challans, which other tests issue in the same month, and the list of every document holds none.
So O2 failed whenever a test of replacements ran before it, as on GitHub on 2026-12-30; #437 made it count each kind apart.

`SettingsTest` also starts the API with a limit of 0 and one that is no number, and it refuses to start.

## The page (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | 28 December 2026 | 21 months and 7 quarters, the newest first |
| W2 | The last day of a financial year, the first one, the ends of a month and a year | One month and one quarter are "not over"; the list begins where the financial year before began |
| W3 | The names of the files | The same as those of the API |
| W4 | The page just after midnight in India on 1 January | December is chosen; the running ones say so; a way back |
| W5 | Download a month, then a quarter | One request each, saved under its own name, and a sentence |
| W6 | An error; and somebody who is not signed in, has no code, or is no admin | A sentence, the choice stays, and it works at the next press; the sign-in page, the page for the code, "not found" |
| W7 | The entry in the history | "Numbers for the accountant downloaded", the months, a link to the page |

The tests of the admin's list of invoices also check the link, with and without an invoice.

## In real browsers (`invoices.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| U1 | An admin goes from the invoices to the page, and downloads a month and the running quarter | Two ZIPs with their names; nothing to complain about for axe, a program that checks whether everybody can use a page |
| U2 | The history afterwards | An entry with the link. A stranger who opens the page signs in first, and a shopper finds nothing |
| U3 | Every choice of the list on a screen of 320 pixels, the narrowest phone | None is cut off, also not with "(not over)" behind it |

## What the user gets when something fails

| Fails | The admin gets |
|---|---|
| The database does not answer, or a paper does not add up | "Something went wrong on our side. Please try again in a moment." The log says more, without a name |
| The website cannot reach the API | "We could not reach PolluxKart. Check your connection and try again." |
| The session is over | The sentence that asks to sign in |

## The reachability check

The only thing that this ticket writes is the entry in the history. E6 sends the request and reads the table back.

## Tried by hand in the running shop

On 2026-12-28, with `make up`, at a phone's size and a laptop's, with three made-up invoices and two credit notes that were written into the database by hand.

- **A month without a sale** gave a ZIP whose tables have their headings and nothing else.
- **The running quarter** listed the sale of ₹1,18,000 to another state in table 5, by itself.
  The sale inside the state and its credit note cancelled each other out in table 7.
  A credit note of December over an invoice of March, after the law's deadline, stood in no table and was marked `late`.
  The tables and the late credit note together were the invoices minus the credit notes, tax by tax.
- **The history** showed each download with its month or quarter.
- **The log** held no error and no buyer's name.
- **On the phone, the list cut off "October to December 2026 (not over yet)".** It needs 313 pixels, and a screen of 320 pixels has 238 for it.
  The names are shorter now, at most 205 pixels, and U3 is new.
- Nothing else stood over the edge at 320 pixels.

## Seen failing

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.
The build stops at the first part whose tests fail, so a mistake that a unit test notices may have more rows that would notice it.

**The API: 53 mistakes, all noticed, two of them only after a new test.**

| Mistake | Noticed by |
|---|---|
| Midnight in UTC; a quarter from the month asked for, or of two months; the last month left out; over a moment late | P1, P2, P3, G4 |
| A sum that turns into another number | T11, whose second test is new: the first one looked at two sums at once |
| CGST and SGST changed places when added, or in table 12; a credit note that adds | G1, T3, T4 |
| Exactly ₹1 lakh is large; a large sale inside the state too; a credit note over a large sale in table 7 | T1, T3 |
| A late credit note counts, or only in table 12; late by its own year | T4, T12 |
| Rates or states mixed; a fee counted in pieces; pieces that came back added | T2, T3, T5, T7 |
| A row of nothing in table 7 or 12 | T6 |
| One run over a gap or for both papers; a run that counts one too few | T8 |
| Nobody compares the tables with the papers, or only the total | T10 |
| A cell with a formula, or one that begins with a sign; amounts without their zeros; the day in UTC | V2, V4, V6 |
| A minus in table 9B, or the invoice's number there; both GSTINs in one folder; no file without a paper; never "not over yet" | G1, G3, G4, G5 |
| The first moment of the next month too; credit notes by the day of their invoice, or none; the wrong lines; no order of the numbers | E1, E2, E3 |
| The price before the discount | E3, E7 |
| The day of the credit note as the day of its invoice | E13, which is new |
| No entry in the history, or one before the file is made | E6 |
| ₹2.5 lakh, the limit before August 2024; rupees taken for paise | E3, E4 |
| A name with spaces; shown in the browser and not saved | E5 |
| Any month, no month, no span | E8 |
| An address that shoppers may use | E1 to E9 |
| No index by day | E12 |

**The website: 30 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| A financial year from January or May, only this one, or without its first month | W1, W2 |
| Quarters from February, named by two months, or over in their last month; this month counts as over | W1, W2 |
| Always the month; a wrong name of a file | W3, W5 |
| The running month is chosen; the choice changes nothing; the two groups changed places; "not over" missing; today by the server's clock | W4, W5 |
| Nobody asks who opens the page, or it leads back to another one; no link to it or from it | W4, W6, and the tests of the list |
| Two presses at once; an old mistake stays; "is downloading" after a mistake; no words; a button that loses the focus; one name for all buttons | W5, W6, and the tests of `DownloadInvoice` |
| Another group, no months or no link in the history | W7 |

## Not covered, and why

- **Whether the government's offline tool takes the files:** the tool itself was not at hand, only its manual. The accountant tries it with the first real export (#159).
- **Whether the choices are right in the eyes of the law:** the accountant answers that, on #158.
- **A return that an admin accepted (`RETURNED`):** its credit note is the same paper with another reason. #401 builds the way to it.
