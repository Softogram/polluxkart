# Test plan: E10-01 Stock records, receipts and adjustments with movement history

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #119 (E10-01).
Design: [../low-level/issue-119-stock-receipts-adjustments.md](../low-level/issue-119-stock-receipts-adjustments.md)

## Words used below

- **Movement:** one change of a stock number, kept for ever in `inventory.stock_movements`.
- **On hand, held, available:** units in the shop, units of those that wait for orders, and the difference.
- **`pk_app`:** the database login of the running shop. The tests use it too, so they have exactly its rights.
- **Idempotency key:** a random id that a form sends with one change, so that the same change sent twice counts once.
- **Cursor:** the id of the last line of a page, which says where the next page begins.

## The API (`make ci-api`)

`StockTest`, `AdminNamesTest`, and the tests that cover every address: `WhoMayCallWhatTest` and `ApiDescriptionTest`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A receipt of 10 with a note | 201 with the new line: +10, 10 after it, the admin, the note, a time of now. The numbers say 10, 0 and 10 |
| T1.2 | The numbers of a version that never had a movement | Zeros, and no row is made |
| T1.3 | An adjustment of each cause, then the history | Each line with its cause, newest first, and each one's number after it follows from the one before |
| T1.4 | Taking away more than there is, more than is free while 4 are held, and anything from a version with nothing | 409 `stock_too_low`, and nothing changes |
| T1.5 | Damage or loss that adds units | 400 `cause_does_not_fit` on the field `cause` |
| T1.6 | "Other" without a note, and with one | 400 `note_needed` on the field `note`, then 201 |
| T1.7 | A quantity of 0, -3, 10001 or none; a change of 0 or -10001; no cause; a note of 501 letters | 400 `validation_failed` on the right field, and no row. A note of 500 letters is accepted, and a note of only spaces is no note |
| T1.8 | No key, a key that is no UUID, a cause that does not exist | 400 |
| T1.9 | The same change sent twice with one key | The same answer, one line, one entry in the audit log |
| T1.10 | One key for another quantity, another note or an adjustment in place of a receipt, and for another version | 400 `idempotency_key_reused` |
| T1.11 | The same change with one key at the same moment, 10 times | Both 201 with the same line, and the numbers count it once |
| T1.11a | The same change that takes the last 5 units, sent again later, and twice at the same moment 10 times | 201 with the first line each time, and 0 left, never "too few" |
| T1.12 | As `pk_app`: update, add, delete or empty stock rows; update, delete or empty movements; switch off or drop the trigger | Refused by the database, 9 statements. `pk_app` may not run the function of the trigger either |
| T1.12a | A movement written in our code that breaks a rule of the history, not of the numbers | A loud error, not "too few", and nothing changes |
| T1.13 | As `pk_app`: 21 movements that break a rule, one for each check of both tables | Refused with the name of that check, and the numbers stay |
| T1.14 | As `pk_app`: a movement with an id and a time of its own | The database replaces both |
| T1.15 | 4 admins take away and receive while orders hold and free units, all at once, 5 rounds | The numbers never break a rule, they equal the sum of the history, each line's number after it follows from the line before, and some changes were refused |
| T1.16 | 120 lines in pages of 50, and 6 lines in pages of 3 | 50, 50 and 20, every line once, newest first, and no cursor on the last page, also when it is full |
| T1.17 | 10 new lines arrive between the first and the second page | No line missing, none twice |
| T1.18 | A cursor that is no UUID, a size of 0 or 101 | 400 |
| T1.19 | The numbers of 1 version and of 100 | The same number of queries. 101 versions or none: 400 |
| T1.20 | A receipt and two adjustments | Three entries in the audit log with cause and on hand before and after, and no note |
| T1.21 | Names of an admin without a name, of one with a name, of an unknown id, of one id twice | Email, name, nothing, once |
| T1.22 | Names of no id or of 101 | 400 |
| T1.23 | Every address of stock and names, for a shopper and for nobody | 403 and 401 |
| T1.24 | The new tables | Created in the schema `inventory` by the migration, as `MigrationsTest` checks for every schema |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | A receipt with spaces around the number, and a note | `{ quantity: 10, note }` is sent, the status line says "10 units received. 25 in the shop now.", the form is empty, and the page loads its numbers again |
| T2.2 | A receipt that fails, is sent again, then a second receipt; two adjustments one after the other | The first two have the same key, the third a new one; each adjustment its own |
| T2.2a | A receipt that works, then one that fails | The news of the first is gone |
| T2.3 | Nothing, 0, 10001, -2 and 2.5 | Refused before anything is sent. 10000 is sent |
| T2.4 | Taking 2 away as damaged | A question names the product, the version, its code, the cause, and "10 in the shop become 8". Only after yes, `{ change: -2, cause: "DAMAGED" }` is sent |
| T2.5 | Going back from the question | Nothing is sent, and the number stays in the form |
| T2.6 | Adding units | No question, and neither damage nor loss is offered. Afterwards the form is ready to take units away again |
| T2.7 | Taking away without a cause | The form asks for one, and no question comes |
| T2.8 | The API says `stock_too_low` | Its sentence, what was typed stays, the page is not loaded again. The question named no number below zero |
| T2.9 | The API says `note_needed` | The sentence stands at the note, which gets the focus |
| T2.10 | A history of an order's hold, a damage by an admin who no longer exists, and a receipt by a known admin | Three columns; the time in India; "the shop, for an order", "an account that no longer exists" and the name; "+3 held", the minus sign that screen readers read, "+10" |
| T2.11 | An empty history | One sentence, no table |
| T2.12 | Words for each reason and cause, signs, "1 unit", and what is held | As in the tables of the design |
| T2.13 | The stock page and the product page on the built website, with two admins in the history | Heading "Stock of Galaxy A56 (code A56)", title and description of their own, the numbers of inventory, both names from one question |
| T2.14 | The history in pages on the built website | "Older changes" leads to the cursor, that page asks for it, says "Newest changes", and leads to no older one |
| T2.15 | A version of another product | Not found |
| T2.16 | Every new error code | Has a sentence in `explain.ts` |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page. Axe is a program that looks for mistakes that keep people with a disability out.

| Id | Case | Expected |
|---|---|---|
| T3.1 | An admin opens a new phone's product page | "None in the shop", and a link "Stock and history" |
| T3.2 | They receive 10 with a note | The numbers say 10, 0, 10 |
| T3.3 | They go to the adjustment by keyboard, take 2 away as damaged, and confirm with Enter | The question names the phone, its colour and the numbers. Then 8, 0, 8 |
| T3.4 | They try to take 9 away as lost | The sentence of `stock_too_low`, and still 8 |
| T3.5 | The history | Two lines: the damage with their email address and −2, the receipt with its note, +10 and a time as people in India read it |
| T3.6 | Back to the product | "8 in the shop, 8 can be sold." |

The page was also looked at by eye, at 360 pixels and on a laptop.
The first run of T3.1 on the Android phone found the history 7 pixels wider than the screen: the heading "In the shop after it" took five lines and still did not fit.
It says "After" now, and a long email address breaks anywhere.

## Not covered

- Orders that hold units. Nothing reserves units before #123, so the tests write `RESERVE` and `RELEASE` movements into the database themselves.
- A version that catalog deletes while it has a stock row. Catalog only deletes versions of products that shoppers never saw, and nobody sees such a row.

## Seen failing

110 mistakes planted one after another, 63 in the API and 47 in the website.

Two found mistakes in the code itself, not only gaps in the tests:

- **A double press that takes the last units** answered "too few" for the second press, of a change that the first had saved. The database refused the second as too low before it could see that its key was taken. `StockAdmin` now looks for the key again after such a refusal (T1.11a), and the test failed before that.
- **That only the trigger may run its function** had no test. Taking the rule out changed nothing that a test saw, because `pk_app` may not make tables of its own today either. It is checked directly now (T1.12).

Five more showed a gap in the tests, and each has a test now: a full last page that still pointed to another one, a refusal of the history that was reported as "too few", the news of a receipt that stayed after the next one failed, the form for adjustments that stayed on "add" and kept its key after a change, and a page that asked identity for only the first name.

One is no gap. Without the first look for the key, a change sent again still gets its first answer: the receipt through the unique key, the adjustment through the second look. The first look only spares the database a refused statement.
