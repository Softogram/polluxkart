# E10-02 Low-stock view for admins

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/`, `api/catalog/` (the versions on sale) and `web/src/app/admin/low-stock/`.**
Ticket: #120 (E10-02), part of epic #20.
Test plan: [../test/issue-120-low-stock-view.md](../test/issue-120-low-stock-view.md)

## Words used below

- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB. Catalog keeps it.
- **On sale:** a version that is switched on, of a product that is published. A shopper can buy only those.
- **Available:** units in the shop minus those held for orders. What shoppers can still buy.
- **Limit:** the number at which a version runs low. One for the whole shop, 3 at the start.
- **Runs low:** a version on sale whose available number is at the limit or below it.
- **Crossing:** one movement that takes a version from above the limit to the limit or below.
- **Movement:** one change of a stock number, kept for ever in `inventory.stock_movements` (#119).
- **Event:** a message that one part of the shop publishes about something that happened, for any other part that wants to hear it.
- **`StockLow`:** the event that inventory publishes at each crossing.
- **Event registry:** the table `platform.event_publication`, where Spring Modulith writes each event in the same transaction as the change, and marks it done once each listener has handled it.
- **Optimistic version:** a number that grows by one with each change of a row. A change names the number it saw, and is refused when another admin was faster.
- **Cursor:** a mark that says where the next part of a long list begins.

## Why

The first version had low-stock alerts and a low-stock number on its dashboard (`docs/legacy/parity-checklist.md`).
Without them the shop finds out that a phone is gone when a shopper cannot buy it.

Now an admin opens one page and sees every version on sale that runs out soon, with what is out of stock at the top.
One click leads to the stock page of #119, where new units are received.

## The change

### The limit

One number for the whole shop, in a table of one row:

| Table | What it holds |
|---|---|
| `inventory.low_stock_limit` | `id` (always `true`, so there is never a second row), `units` (0 to 1,000, 3 at the start), `version` |

The shop's database login may read and change the row, but may not add or delete one.
The database itself refuses a number below 0 or above 1,000.

An admin changes it on the page.
The change names the version that the admin saw, and is refused with 409 `concurrent_update` when another admin was faster.
Each change writes an entry `LOW_STOCK_LIMIT_CHANGED` into the audit log, with the number before and after it.
A save with the same number changes nothing and writes nothing.

### Low is measured on what can still be sold

A version runs low when its available number is at the limit or below it.
Units held for orders are already promised, so 5 in the shop with 4 held is 1 that can be sold, and that is low.

A version that never had a movement has no stock row, and inventory gives it zeros.
So a version that was never received is out of stock, and stands at the top of the list.

### `StockLow`, once per crossing

Every movement goes through one class, `StockMovements`, whoever writes it: an admin today, orders, shipping and returns later.
A test of the architecture (`OneWayToChangeStockTest`) fails when any other class writes a movement.

After the database has applied a movement, `StockMovements` works out the available number before and after it:

- after = `on_hand_after - reserved_after`, as the trigger wrote them;
- before = the same, minus the two changes of the movement.

It publishes `StockLow` when before was above the limit and after is at the limit or below.
So the event comes once when a version falls to the limit, and not again for each movement that stays below.
It comes again only after the version has risen above the limit and fallen once more.

| Limit 3 | Before | After | `StockLow` |
|---|---|---|---|
| Sold from 5 to 3 | 5 | 3 | Yes |
| Sold from 3 to 2 | 3 | 2 | No, it was low already |
| Sold from 10 to 0 | 10 | 0 | Yes, once |
| Received from 2 to 6 | 2 | 6 | No |
| Received from 6 to 4, then sold to 3 | 4 | 3 | Yes, a second crossing |

Why this is exactly once, also when many people change one version at the same moment:

- The trigger of #119 locks the stock row before it changes it, so movements of one version happen one after the other.
- The numbers before and after come from the trigger, under that lock, not from a read beforehand.
  The "before" of each movement is the "after" of the one before it, so no crossing is counted twice or missed.
- The event is published in the transaction of the movement.
  A movement that the database refuses, or that is undone, publishes nothing.
- A change sent twice with one idempotency key is one movement, so it can only cross once.

The event holds the version, the numbers after the movement, the limit, the movement's id and its time.

### Who hears `StockLow`

At launch, one listener in inventory, `NoteStockLow`, with the id `inventory.note_stock_low`.
It writes a line `event=stock_low` into the log, with the version, the number that can be sold and the limit.

Because a listener exists, Spring Modulith keeps each event in the event registry until it is handled.
So every crossing can be counted and checked afterwards, and an email or a number on the dashboard can listen later without a change to inventory.

A change of the limit publishes nothing.
It changes the list at once, but no version crossed anything because of a movement.

### The versions on sale come from catalog

Only catalog knows which versions are switched on and which products are published.
Only inventory knows the numbers.
Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md) lets inventory depend only on audit, and catalog may not depend on inventory.
So neither service can ask the other, and the website's server joins the two.

Catalog has a new address for admins, `GET /api/v1/admin/catalog/skus/on-sale?cursor=&size=`:

- Each version on sale: its id, its code, its product's id and name, and its choices, such as "Black, 128 GB", in the order of the category's specifications.
- In the order of the version ids, up to 100 at once, with a cursor to the next part.
  A version that is added while somebody reads the list is not missed: ids grow with time, and the next part starts after the last id, not at a page number.
- The last part has no cursor, also when it is full.
- One query for each part, however many versions or choices it holds.
- Drafts, products that are not sold any more, and versions that are switched off are left out.

### The join on the website's server

`readLowStock()` in `web/src/app/admin/low-stock/read.ts`:

1. Reads the limit.
2. Asks catalog for the first 100 versions on sale.
3. Asks inventory for the numbers of those 100, with the address of #119, and catalog for the next 100 at the same time.
4. Keeps each version at the limit or below.
5. Goes on until catalog has no more, or 5,000 versions were looked at.

When inventory leaves a version out of its answer, the page fails with its error, rather than leaving the version off the list.

**This breaks a rule of the frontend skill on purpose:** the number of calls grows with the number of versions on sale, 2 for each 100, plus 1.
The sitemap of #117 does the same, part after part.
The cap keeps it to at most 101 calls, which the web container makes for itself and which the API does not limit.
When the shop has more than 5,000 versions on sale, the page says that only the first 5,000 were looked at.
A shop of one family has a few hundred today.

Two other ways were weighed and left for later, in the delegated choices:

- Inventory keeps a copy of which versions are on sale, from events of catalog. Inventory may not depend on catalog under Rule 7, so that is the owner's decision.
- The list of low versions is worked out in the database, with both schemas in one query. The services would then share tables, which the architecture forbids.

### The page

`/admin/low-stock`, also in the menu of the admin area, as "Low stock".

- **When a version runs low:** a sentence that says what the limit means, such as "A version is listed here when 3 or fewer can still be sold: the units in the shop, without those held for orders."
  Below it, a field "Runs low at" and "Save".
  After a save, a status line says the new meaning, and the list is built again at once.
- **A sentence that counts them,** such as "2 versions are out of stock, and 3 more run low."
- **Two orders, in the address:** "Fewest first", where what is out of stock comes first, and "By name".
  Both end with the code, so the pages never shuffle.
- **A table of two columns:** the version, with its product's name, its choices, its code and how many are in the shop and held; and the number that can still be sold, right-aligned, with a badge "Out of stock" or "Low".
  The badge always holds a word, not only a colour.
  The head of the table stays at the top while it scrolls.
  The name leads to the stock page of the version, where new units are received.
- **Pages of 50,** with the page in the address.
  A page that is too far shows the last one, and a page that is no number shows the first.
- **Empty states:** "Nothing is on sale yet" when catalog has nothing on sale, and "Nothing runs low" when nothing is at the limit.
  Both lead to the products.
- **When the API fails,** the page says so with the reference of the request, and lists nothing.

Two columns fit a phone of 360 pixels, and the badges never break onto two lines.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A version on sale that was never received | 0, "Out of stock", at the top |
| A version at the limit exactly | Listed, "Low" |
| A version one unit above the limit | Not listed |
| Units held for orders | They do not count as available |
| A version that is switched off, a draft, a product not sold any more | Never listed, whatever its stock |
| A limit of 0 | Only what is out of stock is listed |
| Two admins change the limit at once | One wins, the other gets 409 `concurrent_update` and keeps what they typed |
| Many movements of one version at once | `StockLow` exactly once per crossing |
| A movement that the database refuses | No event |
| A change of the limit | The list changes at once, no event |
| The limit changes while a version moves | The movement is judged by the limit before the change or the one after it, never by a mix |
| More than 5,000 versions on sale | The first 5,000 are looked at, and the page says so |
| Catalog or inventory does not answer | The page says so, with the reference, and lists nothing |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Low stock". The owner can change them.

1. **What counts as low?** One number for the whole shop, 3 at the start, which an admin changes on the page. Also possible: a number for each version or each category, which can come later as a column beside it.
2. **On hand, or available?** Available, because units held for orders cannot be sold again.
3. **Out of stock in the same list, or apart?** In the same list, first, with the word "Out of stock".
4. **Is anybody told?** Not at launch. The page is enough, `StockLow` is published, and a line goes into the log. An email can listen to the event later.
5. **Archived products and switched-off versions?** Left out, and drafts too, because nobody can buy them.

Three more, from building it:

6. **A change of the limit publishes no event.** No version moved.
7. **The website joins catalog and inventory, with a cap of 5,000 versions,** as above.
8. **One listener writes each crossing into the log,** so the events are kept and can be counted.

## What later tickets must do

- **#121 (in stock on product pages):** available is `on_hand - reserved`, and a version without a stock row has 0, as here.
- **#123 (reservations), #149, #151, #152 (shipping and returns):** write every movement through `StockMovements.write`, never `StockBook.write`. `OneWayToChangeStockTest` fails otherwise, and `StockLow` would be missed.
- **E16-04 (the dashboard):** the number of versions that run low can listen to `StockLow`, or call the same join.
- **An email when a version runs low,** if the owner asks for one: a listener of `StockLow` in a service that may depend on inventory.
