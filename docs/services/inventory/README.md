# inventory

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: stock records with receipts, adjustments and their history (#119), low stock with `StockLow` (#120), whether each version is in stock, for everybody (#121), the pincode directory with the delivery estimate (#122), delivery areas that admins add, with cash on delivery (#327), and reservations for orders (#123) are BUILT (2026-12-21). The rest is PROPOSED (2026-09-13), confirmed ticket by ticket, and comes in slices S3 and S5.**

## Owns

Stock on hand and reserved per SKU, reservations with expiry, the append-only stock movement history, the limit at which a version runs low, the pincode directory with the point of each pincode, and the delivery areas.
Schema: `inventory`.

## Promises

- **Stock is never sold twice.** A reservation is one conditional database update per SKU that succeeds only if enough unreserved stock exists; database constraints make negative stock impossible.
  Built (#123): one `RESERVE` movement for each line, all in one transaction with the reservation, so a version with too few units holds nothing of the whole request.
- SKUs are always processed in sorted id order, so two reservations can never deadlock.
  Built (#123): `LockOrder` sorts as PostgreSQL does, and a test holds the two against each other.
- A reservation call carries an idempotency key; repeating it returns the same result.
  Built (#123): commit, release and consume name the reservation, which moves one way only, so a repeat changes nothing without a key of its own.
- Online-payment reservations hold for 30 minutes (delegated choice, 2026-12-21). The order service says how long, from 1 to 60 minutes. order's expiry job decides what happens to its own orders; inventory's sweeper only releases `ACTIVE` reservations past their hold time plus a grace period, which catches reservations that never got an order.
  Built (#124): the job `reservation_expiry` runs every minute and gives back an active reservation 15 minutes after its hold ended (delegated choices, 2026-12-21). It locks each reservation and looks again before it moves it, so a commit at the same moment, or a second copy of the job, never gives units back twice.
  Design: [../../design/low-level/issue-124-reservation-sweeper.md](../../design/low-level/issue-124-reservation-sweeper.md).
- Every change to stock writes a movement row with a reason and actor.
  Built (#119): a trigger of the database applies each new movement to its stock row, and the shop's database login may not change a stock row in any other way, nor change or delete a movement.
  So a stock number always equals the sum of its movements.
- Admin receipts and adjustments go only through movements, and cannot push on-hand below reserved.
  Built (#119), with an idempotency key, so that a form sent twice counts once.
- Every movement goes through `StockMovements.write`, and a test of the architecture refuses any other way.
  Built (#120): it publishes `StockLow` once each time a version falls from above the limit to the limit or below.
- Delivery estimates come from the pincodes and the delivery areas, in one query.
  Built (#327): admins add areas by states, districts, lists of pincodes and circles around a point, in an order.
  The first area of the list that covers a pincode answers for it, and "Everywhere else", always last, answers for the rest.
  An area says days, "not delivered", or "not decided yet", and offers cash on delivery only where it says days (owner decision, 2026-12-21).
  A new shop has only "Everywhere else", not decided, so it promises no days and refuses no place until an admin says so.
  The 36 zones of #122 became one area for each state that an admin had decided, and no answer changed.
- A change of the areas is shown before it is saved.
  Built (#327): the preview makes the change in a transaction, compares every answer before and after, and undoes it.
- Importing the directory compares before it writes, in one transaction, and never deletes a pincode.
  Built (#122): the same file twice writes nothing the second time, and the shop's database login may not delete a pincode.

The full rule and state table: [../../design/high-level/data-model.md](../../design/high-level/data-model.md).

## Interface

Built (#122, cash on delivery since #327): `InventoryApi.deliveryEstimate(Pincode)`, which checkout will ask, and which gives the same answer as the address for everybody, with `cashOnDelivery`.
`PincodeDirectoryApi.importDirectory(file)`, which only the command `import-pincodes` calls.

Built (#123): `reserve(ReserveStock)` with an idempotency key, the order, the lines and the hold in minutes, which answers `RESERVED`, `OUT_OF_STOCK` with the versions that have too few, or `RELEASED` for a key whose reservation was given back since; and `commit`, `release` and `consume` of a `ReservationId`, which answer `DONE` or `NOT_ALLOWED` with the status.
Design: [../../design/low-level/issue-123-stock-reservations.md](../../design/low-level/issue-123-stock-reservations.md).

Built (#125): `available(skus)`, how many units of up to 100 versions can be bought now, each once and in the order asked, with one query. The cart asks it before a version goes in. The number stays between the services: shoppers only learn whether there is one.

Built (#152): `sendBack(reservation, unitsBack)` of a consumed reservation, when its parcel came back: the units of each version that passed the shop's check go back on sale with one `RTO` movement, the others are written off with none, and the reservation becomes `SENT_BACK`, once. The trigger `stock_movements_back_as_sent` refuses any other `RTO` movement.
Design: [../../design/low-level/issue-152-returned-to-origin.md](../../design/low-level/issue-152-returned-to-origin.md).

Planned: `restock(orderId, lines, reason)` for returns (#151).

## Endpoints

Built (#119), for admins: `GET /api/v1/admin/inventory/stock?sku=` with the numbers of up to 100 versions, `POST /stock/{sku}/receipts` and `/stock/{sku}/adjustments` with the header `Idempotency-Key`, and `GET /stock/{sku}/movements` with the history in pages.
The website takes the names of the admins in the history from identity.

Built (#120), for admins: `GET /api/v1/admin/inventory/low-stock-limit`, and `PUT` with `?version=` to change it.
The page of the versions that run low joins these numbers with catalog's versions on sale, on the website's server.

Built (#121), for everybody: `GET /api/v1/availability?sku=` says for up to 100 versions whether a shopper can buy one now, in one query, and never a number.
The page of a product asks for all its versions anew for every visit, and keeps the answer nowhere.

Built (#122), for everybody: `GET /api/v1/delivery-estimate?pincode=` says for one pincode its district, its state, and the days, "not delivered", "not decided" or "unknown pincode", in one query, and since #327 whether cash on delivery is offered.
The page of a product asks for it from the browser, when the shopper presses "Check".

Built (#327), for admins, under `/api/v1/admin/inventory/delivery-areas`: the list with its counts, one area, the states with their districts, `POST` to add, `PUT /{id}?version=` and `DELETE /{id}?version=`, `PUT /order?version=` to move areas, the previews `POST /preview` and `POST /{id}/preview?version=`, and `GET /check?pincode=`, which says which area answers and why.
A request about areas may be 512 KB, so that a list of 20,000 pincodes fits.
The zones of #122 and their addresses are gone.

## The India Post directory

The shop learns its pincodes from the directory that India Post publishes on data.gov.in, under the Government Open Data License - India.
Nothing of it is in this repository: [infra/compose/sample-pincodes.csv](../../../infra/compose/sample-pincodes.csv) is made up.
Download the file of the "All India Pincode Directory" as CSV, and run:

```
make pincodes FILE=<the file>                      # into the local shop of make up
java -jar app.jar import-pincodes <the file>        # on a server
```

It reports how many rows and pincodes it read, what it added and changed, each refused row with its line, how many pincodes of the shop the file leaves out, and how many have no point.
The point of a pincode is the median of its post offices, from the columns `latitude` and `longitude`. A file without them changes no point.
Running it again with the same file, or a newer one, is always safe.

## Events

Publishes `StockLow` (built, #120: the version, its numbers after the movement, the limit and the movement) and `ReservationExpired` (built, #124: the reservation, its order and when its hold ended, only when the sweeper gave it back). Nobody listens to it yet; order will (E13-05).
Its own listener `inventory.note_stock_low` writes each `StockLow` into the log, so every event is kept in the registry until it is handled.
Consumes none: the order service calls inventory's interface at each order transition, so order stays the single owner of order state.

## Refuses

- A reservation larger than available stock (`OUT_OF_STOCK`, an answer), a key that comes back with another request (`idempotency_key_reused`), a second reservation for an order that holds stock (`order_holds_stock`), and a move of a reservation that does not exist (`reservation_not_found`).
- A move that a reservation's status does not allow, such as consuming a released one (`NOT_ALLOWED`, an answer). The database refuses a status that goes backwards too.
- An adjustment that would make on-hand negative or below reserved.
- Direct edits to stock numbers without a movement. The database refuses them too.
- Damage or loss that adds units, "other" without a note, and an idempotency key that comes back with another change.
- A limit below 0 or above 1,000, and a change of the limit by an admin who saw an older one.
- A pincode that is not six digits beginning with 1 to 9, days outside 1 to 30, the fewest above the most, and days for an area that is not delivered or not decided (`days_do_not_fit`).
- Cash on delivery where an area does not deliver in days (`cash_needs_delivery`), an area that covers nothing (`area_covers_nothing`), a second area of the same name in any letters (`area_name_taken`), and a name, parts, a move or a delete for "Everywhere else" (`everywhere_else_stays`).
- An order of the areas that leaves one out or names one twice (`order_does_not_fit`), and a change, a delete or a move by an admin who saw an older version.
- A directory file without a column for the pincode, the state or the district.

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - the caller that drives reservations
