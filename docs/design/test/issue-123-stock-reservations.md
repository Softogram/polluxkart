# Test plan: E10-05 Stock reservations: reserve, commit, release and consume

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every case below passes, and planted mistakes showed that each test can fail.**
Ticket: #123 (E10-05).
Design: [../low-level/issue-123-stock-reservations.md](../low-level/issue-123-stock-reservations.md)

## Words used below

- **Reservation:** units that the shop holds for one order. It is `ACTIVE`, `COMMITTED`, `RELEASED` or `CONSUMED`.
- **On hand, held, available:** units in the shop, units of those that wait for orders, and the difference.
- **Movement:** one change of a stock number, kept for ever in `inventory.stock_movements`.
- **`pk_app`:** the database login of the running shop. The tests use it too, so they have exactly its rights.
- **Start gate:** a latch that holds every thread of a race until all are ready, and then lets them go at once. Without it, threads run one after another and prove nothing.
- **Round:** one race with fresh stock. A race runs several rounds, because one burst can pass by luck.

## Where the tests are

There is no address for the browser and no page, so there is nothing for `make ci-web` or `make ci-e2e` beyond one sentence.
Every test calls `InventoryApi`, the interface that the order service will call, inside the whole program, over a real PostgreSQL with the rights of `pk_app`.
The real caller, order placement (#133), does not exist yet; the tests stand in for it, and read the tables back after each call.
Each test takes versions of its own, because nothing can be deleted from the history.

## Reserving (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | Reserve 2 of a version with 10 on hand, for 30 minutes | `RESERVED` with an id and a hold until 30 minutes from now. 10 on hand, 2 held. One row `ACTIVE` for the order, one line of 2, one `RESERVE` movement with the order |
| T1.2 | Reserve three versions at once, whose ids lie on both sides of the first bit, so that Java's order of ids and PostgreSQL's differ | All three held, a movement for each, in PostgreSQL's order |
| T1.3 | Three lines, and the one that comes last in lock order has too few, so the two before it were held when it is refused | `OUT_OF_STOCK` naming only that version. No line held, no reservation, no line row, no movement |
| T1.4 | One line short, one with enough, and one of a version that never had a movement | Both short ones named, in the order asked; the version without a movement has no stock row afterwards |
| T1.5 | A version with 5, of which 4 are held, asked for 2, then for 1 | `OUT_OF_STOCK`, then `RESERVED` for the last free unit |
| T1.6 | The same request twice with one key, and once more with its lines the other way round | The same answer each time; held once, one movement |
| T1.7 | The same key with another order, another quantity, another version, an extra line, another hold | `idempotency_key_reused`, and nothing changes |
| T1.8 | One key, 10 threads at once, 5 rounds; and again with a request for every last unit | All 10 get the same answer; held once, one reservation, one movement for each line. None is refused for the units that its own request took |
| T1.9 | A key whose reservation was released, sent again | `RELEASED` with the old id, and nothing is held |
| T1.10 | A refused key sent again after units arrived | `RESERVED`, held once |
| T1.11 | A second reservation for an order that holds stock; then one after its first was released | `order_holds_stock` and nothing changes; then `RESERVED` |
| T1.12 | Records that the contract refuses: no line, 101 lines, a version twice, 0 or 10,001 units, a hold of 0 or 61 minutes | Refused when the record is made, before anything is sent |
| T1.13 | Two reserves of 1 that take a version from 2 above the limit of low stock down to it; releases that bring it back; a reserve of 2 | No `StockLow` for the first, one for the second, none for the releases, one more for the last |
| T1.14 | A failure in the database after the first of two lines, made by a stand-in for `StockMovements` | The error reaches the caller, and nothing is held: no reservation, no line, no movement. The same request without the failure holds both |
| T1.15 | A clock that counts nanoseconds, and the same request twice | The hold ends at a whole microsecond, as the database keeps it, and the second answer is the first |

## Races (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | 50 orders want 1 of the last 5 units, at once, 5 rounds | Each round: exactly 5 `RESERVED`, 45 `OUT_OF_STOCK` naming the version, 5 held, 5 reservations, and every line of the history between 0 and on hand |
| T2.2 | 20 orders want 2 of the last 7, at once, 5 rounds | Exactly 3 reserved, 6 held, and never more than on hand |
| T2.3 | Two versions whose ids lie on both sides of the first bit. 20 orders want one of each, half listing them the other way round, while 10 releases give back reservations made before, also listed both ways, all at once, 5 rounds | All 30 calls succeed, 20 held of each, and no deadlock |
| T2.4 | Admins take units away and receive, while orders reserve and release, at once, 5 rounds | The stock never breaks a rule, equals the sum of its history, `reserved` equals the lines of the live reservations, and some of each were refused |
| T2.5 | One key for ten different orders at once, a mistake of the caller, 5 rounds | One `RESERVED`, nine `idempotency_key_reused`, and one unit held |

## Moving (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T3.1 | Commit an active reservation, then once more | `DONE` and `COMMITTED` both times. The numbers and the history do not change |
| T3.2 | Release an active one, a committed one, then each once more | `DONE` and `RELEASED`; held falls by each line, one `RELEASE` movement for each line with the order, and the repeat adds none |
| T3.3 | Consume a committed one, then once more | `DONE` and `CONSUMED`; on hand and held both fall by each line, one `SALE` movement for each line, and the repeat adds none |
| T3.4 | Every move from every status, as a table | As the table of the design: `DONE` or `NOT_ALLOWED`, and the status after it |
| T3.5 | Consume an active one; commit a released one; release a consumed one | `NOT_ALLOWED` with the status where it stands, and nothing changes |
| T3.6 | A move for an id that does not exist | `reservation_not_found` |
| T3.7 | 10 releases of one reservation at once, 5 rounds | 10 times `DONE`, one `RELEASE` movement for each line, held back where it was |
| T3.8 | 10 consumes of one committed reservation at once, 5 rounds | One `SALE` movement for each line |
| T3.9 | A commit and a release of one active reservation at once, 10 rounds | It ends released, held is back, one `RELEASE` movement for each line; the commit is `DONE` or `NOT_ALLOWED` |
| T3.10 | Every call, inside an open transaction of the caller | Refused by `ServiceCallGuard`, and nothing changes |

## The database guards (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T4.1 | As `pk_app`: delete a reservation; change or delete a line; change the order, the key or the hold of a reservation | No right for any of them |
| T4.2 | As `pk_app`: a new reservation that is not `ACTIVE`; a status that goes back, skips one, stays the same, or is unknown | Refused by the trigger, and the row stays |
| T4.3 | As `pk_app`: a line of 0, -1 or 10,001 units, a hold of 0 or 61 minutes, a hold that ends when it began | Refused by the check that the test names |
| T4.4 | Ids with and without the highest bit set, sorted by `LockOrder` and by PostgreSQL | The same order. Java's own order differs for them, so the test would notice the difference |
| T4.5 | The new tables | Created in the schema `inventory` by the migration, as `MigrationsTest` checks for every schema |

## The contract and the rules (unit tests and `ServiceContractsTest`)

| Id | Case | Expected |
|---|---|---|
| T5.1 | Every new method, argument, result and error code of `InventoryApi` | Goes through JSON and back unchanged |
| T5.2 | `Reservation` with an outcome that does not fit its fields | Refused when it is made |
| T5.3 | Every pair of a move and a status | The answer of the table, from the code's own rules |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T6.1 | Every new error code | Has a sentence in `explain.ts` |
| T6.2 | `reservation_not_found` and `order_holds_stock` | The general sentence, because only a mistake in our own code can cause them |

## Where they are, and what ran

- `api/app/src/test/java/com/polluxkart/inventory/ReservationsTest.java`: T1, T3 and T4, 42 cases.
- `ReservationRacesTest.java` next to it: T2, T1.8, T3.7, T3.8 and T3.9, 10 races, each over several rounds behind a start gate.
- `ReservationRulesTest.java` next to it: T1.12, T5.2 and T5.3, without a database.
- `internal/ReservationsByHandTest.java`: T1.14 and T1.15, with `Reservations` built by hand.
- `ServiceContractsTest` (T5.1), `MigrationsTest` (T4.5), and `explain.test.ts` in `web/` (T6).

On 2026-12-21 all 64 tests of reservations passed, with `StockTest`, `LowStockTest`, `ServiceContractsTest`, `ServiceBoundariesTest`, `ErrorCodesTest`, `MigrationsTest` and the website's 84 tests of `explain.ts`.

## Seen failing

50 mistakes were planted in the code one after another, and the tests above ran against each.
Among them: the check that held units stay within those on hand switched off, no transaction around a reservation, a short line that does not undo the others, every wrong lock order, no lock on a moving reservation, a release or a consume that keeps the units held, each wrong answer of the table of moves, each rule of the trigger and of the rights, each limit of the database and of the records, and a clock that keeps nanoseconds.

49 were noticed at once.
The race of 50 orders for the last 5 units failed when the check was off, and the race of releases and orders deadlocked when any lock order was wrong.
One went unnoticed: a key that is not unique.
The rule that an order holds stock once still kept the same request sent twice apart, so no test saw the difference.
But one key sent with ten different orders at once, which only a mistake of the caller does, would then have held stock for all ten.
T2.5 now tests that, and fails without the unique key.

## What the caller gets when something fails

- **The database is down:** the call throws, nothing is held, and the order service reports a failure. It may try again with the same key.
- **The call times out after it committed:** the order service tries again with the same key and gets the same reservation (T1.6, T1.8).
- **The caller crashes after reserving:** the reservation stays `ACTIVE` until the sweeper of #124 releases it.

## Not covered

- The order service's own use of these calls: #133, #134, #137, #149 and E13 test them with their flows.
- The sweeper: #124.
- A page for admins: there is none (delegated choice 3 of the design).
