# Test plan: E10-02 Low-stock view for admins

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #120 (E10-02).
Design: [../low-level/issue-120-low-stock-view.md](../low-level/issue-120-low-stock-view.md)

## Words used below

- **Limit:** the number at which a version runs low, one for the whole shop.
- **Available:** units in the shop minus those held for orders.
- **Crossing:** one movement that takes a version from above the limit to the limit or below.
- **`StockLow`:** the event that inventory publishes at each crossing.
- **Event registry:** the table `platform.event_publication`, where each event is kept with the listener that handles it. The tests count events there.
- **`pk_app`:** the database login of the running shop. The tests use it too, so they have exactly its rights.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.

## The API (`make ci-api`)

`LowStockTest`, `RunningLowTest`, `OneWayToChangeStockTest`, `SkusOnSaleTest`, and the tests that cover every address: `WhoMayCallWhatTest` and `ApiDescriptionTest`.

### The limit

| Id | Case | Expected |
|---|---|---|
| T1.1 | What a new shop begins with | The table's default for the limit is 3 |
| T1.2 | An admin changes it to 5 | 204, then 5 with version 1, and one audit entry `LOW_STOCK_LIMIT_CHANGED` with 3 before and 5 after, and no subject |
| T1.3 | A save with the same number | 204, the version stays, and no audit entry |
| T1.4 | Two admins save with the version that both saw, at the same moment | One 204, the other 409 `concurrent_update`, and a later save with that old version is refused too |
| T1.5 | A limit of -1, 1001, none, or a word | 400, and the limit stays |
| T1.6 | A limit of 0, and of 1,000 | Both accepted |
| T1.7 | A change without the version | 400 |
| T1.8 | As `pk_app`: the rights on the table, and a delete | Exactly read and change. One row, and the delete is refused |
| T1.9 | As `pk_app`: a number of -1 or 1001 written straight into the table | Refused by the database |

### `StockLow`

| Id | Case | Expected |
|---|---|---|
| T1.10 | A version taken from 5 to 4, to 3, to 2, back to 3, then to 4 and down to 2 | Nothing at 4, one event at 3, none while it stays low, and a second after it rose to 4 and fell again |
| T1.11 | The event of a crossing | The version, available, on hand, held, the limit, the movement's id and time |
| T1.12 | 6 in the shop with 2 held, then 1 taken away | 5 in the shop, 2 held and 3 that can be sold, which is a crossing, and the event says all three |
| T1.13 | A version taken from 10 to 0 in one adjustment | One event |
| T1.14 | Receipts from 0 to 2, 3 and 13, then 9 taken away to 4 | No event |
| T1.15 | A change that the database refuses | No event |
| T1.16 | The same change twice with one idempotency key, the one that crosses | One event |
| T1.17 | 3 in the shop, the limit set to 2 and then to 5, then 1 taken away | No event, because it was low already. After a receipt to 6 and 1 taken away, one event that names the limit 5 |
| T1.18 | 6 in the shop with 2 held, then 4 taken away | One line `event=stock_low` in the log with the version, 0 that can be sold and the limit, and the event is marked done in the registry |
| T1.19 | From 8 in the shop, 8 changes take 2 away and 4 receipts add 2, by 4 admins at once, 6 rounds | The number of events equals the number of crossings in the history, worked out afterwards from each movement's numbers |
| T1.20 | Each kind of movement, from each side of the limit, and a limit of 0 | A crossing only from above the limit to at or below it, also when units are held for an order (unit test) |
| T1.21 | The classes of inventory | Only `StockMovements` writes a movement, and it does (architecture test) |

### The versions on sale

| Id | Case | Expected |
|---|---|---|
| T1.22 | A shop with nothing on sale | An empty list, without a cursor |
| T1.23 | Versions switched on and off, of products that are published, drafts, and not sold any more | Only the switched-on versions of published products, with their product and choices such as "Black, 128 GB", in the order of the category's specifications. A version without choices has an empty text, not null |
| T1.24 | A version switched off, a product archived | Gone from the list at once |
| T1.25 | 250 versions in parts of 100 | 100, 100 and 50, in the order of the ids, each one once, and no cursor on the last |
| T1.26 | A last part that is full | No cursor |
| T1.27 | A version added between two parts | It comes in a later part |
| T1.28 | A part of 1 and a part of 100 | The same number of queries |
| T1.29 | A cursor that is no UUID, a size of 0 or 101 | 400 |
| T1.30 | Every new address, for a shopper and for nobody | 403 and 401 (`WhoMayCallWhatTest`) |
| T1.31 | The new table | Created in the schema `inventory` by the migration (`MigrationsTest`) |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Low at the limit, at or below, and one above; and a limit of 0 | Low, low, not low; at 0 only 0 is low |
| T2.2 | "Fewest first" with two out of stock and two low | What is out of stock first, then the fewest, each by name |
| T2.3 | "By name" | By product name, then choices; both orders end with the code |
| T2.3a | Two versions of one product, whose codes and ids stand in the other order | By their choices, and twins by their code, not by their id |
| T2.4 | An order that does not exist in the address, or `toString` | "Fewest first" |
| T2.5 | The sentence that counts | "One version is out of stock.", "2 versions run low.", "One version is out of stock, and 1 more runs low." and the others |
| T2.6 | `readLowStock` with 4 versions, of 0, 3, 4, and 6 with 4 held | 0, 3 and the one of 2 available; not the one of 4 |
| T2.7 | 250 versions on sale | Three parts, the numbers of 100, 100 and 50, and both low ones found |
| T2.8 | 1, 100, 101 and 1,000 versions | 3, 3, 5 and 21 calls: 2 for each 100, and 1 for the limit |
| T2.9 | 5,001 versions on sale | 5,000 looked at, 101 calls, and "cut" is said |
| T2.10 | Exactly 5,000 | Not cut |
| T2.11 | Nothing on sale | No call for numbers of no versions |
| T2.12 | Inventory leaves a version out | The page fails, and does not leave the version off |
| T2.13 | Catalog fails | The page shows the error |
| T2.14 | The page with versions of 0, 1, 3 and 4 available | Three rows in the order of "Fewest first", the badge with its word, the numbers held, and the link to the stock page |
| T2.15 | "By name" in the address | That order, and "By name" marked as the current one, with a link back to "Fewest first" |
| T2.16 | 120 low versions, page 3 | 20 rows, "Page 3 of 3", a link to page 2 that keeps the order |
| T2.17 | Page 9 of 2, and page "abc" | The last page, and the first |
| T2.18 | Nothing low, nothing on sale | "Nothing runs low" with what the limit means, and "Nothing is on sale yet" |
| T2.19 | A limit of 0 | The sentences say "none" |
| T2.20 | More than 5,000 versions on sale | "Only the first 5,000 versions on sale were looked at, so more may run low." |
| T2.21 | The numbers do not come | The error with its reference, and no table |
| T2.22 | The form with the limit 3, version 7, and " 5 " typed | `PUT ...?version=7` with `{ units: 5 }`, a status line with the new meaning, and the page is built again |
| T2.23 | 0 and 1000, the edges | Accepted, "none can still be sold" and "1000 or fewer" |
| T2.24 | Nothing, -1, 1001, a word, 2.5 | Refused before anything is sent, with the focus on the field |
| T2.25 | Another admin was faster | The sentence of `concurrent_update`, what was typed stays, the page is not built again |
| T2.26 | The API refuses the field | The field is marked |
| T2.26a | A save that worked, then one that fails | The news of the first is gone |
| T2.27 | The page on the built website | Heading "Low stock", the sentence that counts, the link of the low version, not the other one, and the three calls in their order |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page. Axe is a program that looks for mistakes that keep people with a disability out.

| Id | Case | Expected |
|---|---|---|
| T3.1 | A new phone in three colours: one switched off, and a product taken off sale | The page is in the menu, reached by keyboard |
| T3.2 | The never-received black one | "Out of stock", with only versions that are out of stock above it, and the blue one right after it |
| T3.3 | The switched-off version and the product not sold any more | Not on the page |
| T3.4 | 3 received for the black one, with the limit 3, then the list by name | Still listed, "Low", "3 in the shop" |
| T3.5 | 1 more | Gone, and the blue one still there |
| T3.6 | The limit set to 4 | "Saved. A version runs low when 4 or fewer can still be sold.", and the black one is back at once |
| T3.7 | The limit set back to 3 | Gone again |

The first full run failed on the iPhone and the laptop, and passed on the Android phone, which runs first.
By then the other tests had put more than 50 versions on sale that were never received, and "Fewest first" put all of them above the black one once it had 3 units, on page 2.
The page was right, the test was not: it looks at the list by name after each receipt now, and passed with 55 such products in the shop.

The page was also looked at by eye, at 360 pixels and on a laptop.
On the phone, "Out of stock" broke onto two lines and made each row taller.
The cell keeps its words on one line now.

## Not covered

- Orders that hold units. Nothing reserves units before #123, so the tests write `RESERVE` movements into the database themselves.
- A shop with more than 5,000 versions in the whole shop, end to end. The stand-in API covers the cap.

## Seen failing

103 mistakes planted one after another, 53 in the API and 50 in the website.

None found a mistake in the code itself.
Seven showed a gap in the tests, and each has a test now:

- An event without the units held for orders. The test with held units checks all three numbers now (T1.12).
- A log line that names the units in the shop in place of those that can be sold. Both were 0 in the test; now 2 are held (T1.18).
- A new shop that begins with another limit than 3. The tests set the limit themselves, so the start is a default of the column now, which a test reads (T1.1).
- No choices sent as null in place of an empty text (T1.23).
- On the website: the order by name without the choices, and without the code (T2.3a); a limit of 1,000 refused (T2.23); and the news of a save that stayed after the next one failed (T2.26a).

Two more led to simpler code, not to a test:

- The service checked the range of the limit again behind the check of the form, where nothing could reach it. That check is gone; the form and the database still refuse.
- The list of versions on sale asked whether a field makes versions. A version holds choices only for such fields, and the catalog refuses to change a field that a version uses, so the question is gone.

One planted mistake first stood after the line it should have stopped, so it changed nothing. Its pattern was corrected, and the test noticed it.
