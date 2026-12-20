# E10-01 Stock records, receipts and adjustments with movement history

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/`, `api/identity/` (names for admins) and `web/src/app/admin/products/`.**
Ticket: #119 (E10-01), part of epic #20.
Test plan: [../test/issue-119-stock-receipts-adjustments.md](../test/issue-119-stock-receipts-adjustments.md)

## Words used below

- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB. Catalog keeps it, as a row of `catalog.skus` with a UUID id.
- **On hand:** units of a version in the shop.
- **Reserved, or held:** units of those that wait for orders that have not left yet. Nothing reserves units before #123.
- **Available:** on hand minus reserved. What shoppers can still buy.
- **Movement:** one change of a stock number, kept for ever in `inventory.stock_movements`.
- **Receipt:** a movement that says new units arrived.
- **Adjustment:** a movement that corrects the number, with a cause such as "damaged".
- **Trigger:** a small program that the database runs by itself when a row is written. Here it is written in PL/pgSQL, PostgreSQL's own language.
- **Idempotency key:** a random id that the form makes for one change. When the same change comes twice with it, the shop counts it once.
- **Cursor:** a mark that says where the next page of a long list begins.

## Why

The first version let any signed-in person set a stock number, and kept no history (`docs/legacy/audit-2026-09.md`, sections 1.3 and 3.1).
Nobody could say why a number was what it was.
A typo, or a stranger, could make the shop sell phones it did not have.

Now an admin never types a number.
They say what arrived, or what they corrected and why, and both stay in a history that nobody can change.

## The change

### The tables

`inventory` is a new schema, the first tables of the service.

| Table | What it holds |
|---|---|
| `stock` | One row for each version that ever had a movement: `sku_id` (primary key), `on_hand`, `reserved`, `version` |
| `stock_movements` | Every change: `id`, `created_at`, `sku_id`, `reason`, `delta_on_hand`, `delta_reserved`, `on_hand_after`, `reserved_after`, `cause`, `actor_id`, `order_id`, `note`, `idempotency_key` |

The rules of `stock` are checks of the database: `on_hand >= 0`, `reserved >= 0` and `reserved <= on_hand`.

The rules of `stock_movements`, all checks of the database too:

- The reason is one of `RECEIPT`, `ADJUSTMENT`, `RESERVE`, `RELEASE`, `SALE`, `RETURN`, `RTO`, as `docs/design/high-level/data-model.md` lists them.
- Each reason changes what the table of that document says: a receipt adds units, a reservation adds held units, a sale takes both, and so on.
- A receipt and an adjustment name their admin and their idempotency key, and no order. The others name an order.
- Only an adjustment has a cause: `DAMAGED`, `LOST`, `COUNT_CORRECTION` or `OTHER`. Damage and loss only take units away, and "other" needs a note.
- A note has 1 to 500 letters.

### A number changes only by a movement, and the database makes sure

The shop adds a movement, and the trigger `stock_movements_apply` applies it to the stock row before the movement is saved, in the same statement.

1. It adds the two changes to the stock row, and so takes the lock of that row.
   A version without a row gets one first, with zeros.
2. When a number would break a rule of `stock`, the database refuses, and neither the movement nor the change is saved.
3. It writes the numbers after the change into the movement, so every line of the history says what it led to.
4. It gives the movement its id and its time only now, while this transaction holds the row.

The database role of the running shop, `pk_app`, may read the stock rows and has no right to change them.
It may add movements, and never change or delete one.
So a stock number always equals the sum of its movements, whatever the code does, also a mistake in a later service.

The trigger runs with the rights of `pk_migrator`, which owns the tables.
Nobody else may run its function, so the shop cannot apply it to a table of its own and change a number without a movement.

**Why the trigger and not two statements in Java.**
The plan said: one conditional `UPDATE` of the stock row, then the movement.
That is correct as long as every path that changes stock remembers both steps.
With the trigger the database refuses the path that forgets one, and `pk_app` does not even have the right to try.

**Never add a movement with `ON CONFLICT DO NOTHING`.**
PostgreSQL runs the trigger before it looks for the conflict, so the stock would change for a movement that is then not saved.
`StockBook` says so too.

### Two admins, and an order, at the same moment

The first statement takes the lock of the stock row, and every other one waits for it.
The second then adds its change to the number that the first left, and the checks decide again.
So two admins who each take 4 of the last 6 units: one succeeds, the other reads why not.
Nobody reads a number in Java and writes it back, which is how the first version sold one phone twice.

The id of a movement is made after the lock, so the ids of one version grow in the order in which its movements happened.
A movement that comes while somebody reads the history can therefore only land before the first page, and never between two pages.

### Sent twice, counted once

A receipt or an adjustment needs the header `Idempotency-Key` with a UUID.
The form makes one for each change, and keeps it when it sends the same change again, after an error of the network.

- The same key with the same change: the answer of the first time, and nothing is added.
- The same key at the same moment: the second waits for the first, and then answers what the first saved.
- Also when the first took the last units.
  The second then waits for the stock row, and the database refuses it as too low before it can see that its key is taken.
  So after a refusal as too low, `StockAdmin` looks for the key once more, and answers with the first change when it finds it.
  A double press on "Take them away" for the last units would otherwise answer "too few" for a change that was saved.
- The same key with another change, or for another version: 400 `idempotency_key_reused`.

A receipt of 10 units that is counted twice would make the shop sell 10 phones it does not have.

### The API

All addresses begin with `/api/v1/admin/inventory/stock`, so only admins who entered their code may call them.
There is no address that sets a number.

| Method and address | What it does |
|---|---|
| `GET ?sku=<id>&sku=<id>` | The numbers of up to 100 versions, in the order asked. A version without movements has zeros, and gets no row |
| `POST /{sku}/receipts` | `{ "quantity": 1 to 10000, "note": optional, up to 500 letters }`. Answers 201 with the new line of the history |
| `POST /{sku}/adjustments` | `{ "change": -10000 to 10000 and never 0, "cause": "DAMAGED", "note": ... }`. Answers 201 with the new line |
| `GET /{sku}/movements?cursor=<id>&size=50` | The history, newest first, 50 lines unless asked otherwise (at most 100). `nextCursor` is `null` on the last page |

A line of the history:

```
{ "id": "...", "at": "2026-12-21T10:30:00Z", "reason": "ADJUSTMENT", "cause": "DAMAGED",
  "changeOnHand": -2, "changeReserved": 0, "onHandAfter": 8, "reservedAfter": 0,
  "admin": "<user id>", "order": null, "note": "Fell off the counter" }
```

| Refusal | When |
|---|---|
| 409 `stock_too_low` | The number would fall below zero, or below what is held for orders |
| 400 `cause_does_not_fit` | Damage or loss with units added |
| 400 `note_needed` | "Other" without a note |
| 400 `idempotency_key_reused` | See above |
| 400 `validation_failed` | A quantity, change, note, cursor or size out of range |

Every receipt and adjustment writes an entry in the audit log: `STOCK_RECEIVED`, or `STOCK_ADJUSTED` with its cause, and on hand before and after.
The note does not go there, because an admin typed it.
A change that is sent twice writes one entry.

### Inventory does not know catalog

Rule 7 of `docs/design/high-level/service-boundaries.md` lets inventory use audit and nothing else, and catalog may not use inventory.
So inventory cannot ask whether a version exists.

- A stock row comes with the first movement of a version.
  Before that, the version has zeros, which is true.
- The page of a product brings both together on the website's server: the product from catalog, then the numbers of all its versions from inventory, one call each.
- An id that no version has can get a stock row through the API.
  Only the admin pages call it, with the ids of real versions, and nobody sells or sees such a row.

### Who did it

The history names each admin by their name, or else by their email address.
Inventory only knows their id, so the website asks identity for all names of a page in one call: `GET /api/v1/admin/users/names?id=<id>&id=<id>`, up to 100 at once, only for admins.
It answers for every account that exists, also for somebody who is no longer an admin, because the history must still say who it was.

### The pages

- **The page of a product** (`/admin/products/<id>`): each version says how many are in the shop, how many are held for orders, and how many can still be sold, with a link "Stock and history".
- **The page of the stock of a version** (`/admin/products/<id>/versions/<sku>/stock`): the three numbers, the form "Receive", the form "Adjust", and the history.
  - Receive: how many arrived, and a note, where a supplier or the number of a bill can stand.
  - Adjust: take away or add, how many, the cause, and a note. A choice of "damaged" or "lost" is only offered for taking away.
  - Taking units away asks first, in a dialog that names the product, the version and the number: "Take 2 units away? 2 units of Galaxy A56 (Black, 128 GB, code A56-BLK-128) leave the stock as damaged. 10 in the shop become 8."
    The last sentence is left out when it would name a number below zero, because the shop refuses that change anyway.
  - The history is a table of three columns: what happened, the change, and the number in the shop after it.
    The first column also holds the note, the time in India and the name.
    "Older changes" goes to the next page, with the cursor in the address of the page, and "Newest changes" back to the first.
- A form that fails keeps what was typed and says why, and the same idempotency key is sent again, so a second try never counts twice.
- Three columns fit a phone of 360 pixels, so nothing scrolls sideways.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A version that has never had a movement | Zeros on every page. An adjustment that takes away is refused, and no row is made |
| A change that would leave fewer units than are held for orders | 409 `stock_too_low`, and the numbers stay |
| A version is deleted in catalog, while it has a stock row | The row stays, and nobody sees it. Catalog only deletes versions of products that shoppers never saw |
| A form is sent twice | It counts once |
| Many admins, and later orders, at the same moment | The numbers never break a rule, and always equal the sum of the history |
| Somebody changes a number with the shop's database login | The database refuses |
| A very long history | Pages of 50, each one query |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Stock". The owner can change them.

1. **What does a receipt hold besides the quantity?** A note of up to 500 letters, where a supplier or a bill number can stand. The database adds who and when. No cost price.
2. **Which causes can an adjustment name?** Damaged, lost, counting correction, other. "Other" needs a note.
3. **Does every decrease ask first?** Yes, and it names product, version and number.
4. **Serial numbers or IMEI numbers?** No. Stock is a count for each version. The owner can still ask for them.
5. **Many versions at once?** No, one at a time. A form for a whole delivery can come later.

Two more, from building it:

6. **Sent twice counts once,** with an idempotency key, as orders and payments will do.
7. **The database applies each movement to its stock row,** so nothing can change a number without one.

## What later tickets must do

- **#120 (low stock):** reads `inventory.stock`, and must leave out versions that are switched off and products that are not sold any more, which only catalog knows.
- **#121 (in stock on product pages):** available is `on_hand - reserved`. A version without a row has 0.
- **#123 (reservations):** reserve and release by adding `RESERVE` and `RELEASE` movements with the order's id, never by changing `inventory.stock`, which `pk_app` cannot. A refusal names a rule of `inventory.stock`; `StockBook.write` already turns it into "too few". Lock the versions of an order in the order of their ids.
- **#149, #151, #152 (shipping and returns):** `SALE`, `RETURN` and `RTO` movements. The database already knows what each may change.
- **#164 (admins):** an admin who is removed keeps their name in the history, through `GET /api/v1/admin/users/names`.
