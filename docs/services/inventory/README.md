# inventory

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: stock records with receipts, adjustments and their history (#119), low stock with `StockLow` (#120), and whether each version is in stock, for everybody (#121), are BUILT (2026-12-21). The rest is PROPOSED (2026-09-13), confirmed ticket by ticket, and comes in slices S3 and S5.**

## Owns

Stock on hand and reserved per SKU, reservations with expiry, the append-only stock movement history, the limit at which a version runs low, the pincode directory and delivery zones.
Schema: `inventory`.

## Promises

- **Stock is never sold twice.** A reservation is one conditional database update per SKU that succeeds only if enough unreserved stock exists; database constraints make negative stock impossible.
- SKUs are always processed in sorted id order, so two reservations can never deadlock.
- A reservation call carries an idempotency key; repeating it returns the same result.
- Online-payment reservations hold for 30 minutes. order's expiry job decides what happens to its own orders; inventory's sweeper only releases `ACTIVE` reservations past their hold time plus a grace period, which catches reservations that never got an order.
- Every change to stock writes a movement row with a reason and actor.
  Built (#119): a trigger of the database applies each new movement to its stock row, and the shop's database login may not change a stock row in any other way, nor change or delete a movement.
  So a stock number always equals the sum of its movements.
- Admin receipts and adjustments go only through movements, and cannot push on-hand below reserved.
  Built (#119), with an idempotency key, so that a form sent twice counts once.
- Every movement goes through `StockMovements.write`, and a test of the architecture refuses any other way.
  Built (#120): it publishes `StockLow` once each time a version falls from above the limit to the limit or below.
- Delivery estimates and cash on delivery availability come from the pincode and zone tables.

The full rule and state table: [../../design/high-level/data-model.md](../../design/high-level/data-model.md).

## Interface (planned)

`InventoryApi`: `reserve(orderId, lines, idempotencyKey, expiresAt)`; `commit(orderId)`; `release(orderId, idempotencyKey)`; `consume(orderId)` at shipping; `restock(orderId, lines, reason)` for returns; `availability(skuIds)` (batch, its logic is `Availability.of` since #121); `deliveryEstimate(pincode)`.

## Endpoints

Built (#119), for admins: `GET /api/v1/admin/inventory/stock?sku=` with the numbers of up to 100 versions, `POST /stock/{sku}/receipts` and `/stock/{sku}/adjustments` with the header `Idempotency-Key`, and `GET /stock/{sku}/movements` with the history in pages.
The website takes the names of the admins in the history from identity.

Built (#120), for admins: `GET /api/v1/admin/inventory/low-stock-limit`, and `PUT` with `?version=` to change it.
The page of the versions that run low joins these numbers with catalog's versions on sale, on the website's server.

Built (#121), for everybody: `GET /api/v1/availability?sku=` says for up to 100 versions whether a shopper can buy one now, in one query, and never a number.
The page of a product asks for all its versions anew for every visit, and keeps the answer nowhere.

Planned: `GET /api/v1/delivery-estimate?pincode=`.

## Events

Publishes `StockLow` (built, #120: the version, its numbers after the movement, the limit and the movement) and `ReservationExpired`.
Its own listener `inventory.note_stock_low` writes each `StockLow` into the log, so every event is kept in the registry until it is handled.
Consumes none: the order service calls inventory's interface at each order transition, so order stays the single owner of order state.

## Refuses

- A reservation larger than available stock.
- An adjustment that would make on-hand negative or below reserved.
- Direct edits to stock numbers without a movement. The database refuses them too.
- Damage or loss that adds units, "other" without a note, and an idempotency key that comes back with another change.
- A limit below 0 or above 1,000, and a change of the limit by an admin who saw an older one.

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - the caller that drives reservations
