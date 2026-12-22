# Test plan: E14-01 The states of an order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed.**
Ticket: #146 (E14-01).
Design: [../low-level/issue-146-order-state-machine.md](../low-level/issue-146-order-state-machine.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker).
- **Pair:** a status before and a status after, such as `CONFIRMED` and `PACKED`. Nine statuses make 81 pairs, and three movers make 243 moves to classify.
- **Start gate:** a latch that holds every thread of a race until all are ready, and then lets them go at once, so that they really meet.
- **Round:** one run of a race with a fresh order. A race runs several, because one burst can pass by luck.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

No address of the API makes a move yet: the actions are later tickets.
So the integration tests call `OrderStates.move` itself, as an action will, and read the tables back.
Each test places its own orders, written as `pk_app` the way #133 writes them, and walks each one along the table to the status that it needs with `move` itself.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/order/src/test/java/com/polluxkart/order/internal/TransitionsTest.java`, `MoveTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/OrderMovesTest.java`, `OrderMoveRacesTest.java`, `OrderMoveRulesTest.java`, `OneWayToMoveAnOrderTest.java`; `OrderRulesTest` (T4 changed), `DataExportTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/audit/words.test.ts`, `web/src/app/admin/audit/page.test.tsx`, `web/src/lib/api/explain.test.ts` | `pnpm test` in `web/` |

`make ci` runs them all.

## The table (unit, `TransitionsTest`)

| Id | Case | Expected |
|---|---|---|
| U1 | Every pair of statuses and every mover, against a matrix written out in the test, whose rows and columns must be exactly the statuses of `OrderStatus` in their order | Each of the 243 moves is allowed exactly when the matrix says so, for exactly the movers it names, with a note needed exactly where it says so. A new status fails the test with "classify every move from and to it" until its row and column are written |
| U2 | Each row of the table | Names the event of the design's list, carrying the order's id, number, shopper and time, and `OrderCancelled` the status it left |
| U3 | The table itself | No row twice, no row from a status to itself, nothing leads to `PENDING_PAYMENT`, nothing leaves `CANCELLED`, `RTO` or `RETURNED`, and every status but `PENDING_PAYMENT` can be reached from a placed order |

## A move asked (unit, `MoveTest`)

| Id | Case | Expected |
|---|---|---|
| U4 | A note with spaces at its ends, of spaces only, of 500 and of 501 characters | Kept without the spaces, none, kept, refused |
| U5 | A shopper or an admin without an account, the shop with one | Refused |
| U6 | Each mover as an actor of the audit log | The shopper is a customer with their id, an admin an admin with theirs, the shop the shop |

## One move (integration, `OrderMovesTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | Every pair of statuses and every mover through `move`, from an order at the pair's first status | Each allowed move succeeds; every other is 409 `illegal_transition` and changes nothing: the status, the version, the history, the events and the audit log are as before |
| M2 | An admin packs a confirmed order with a note | One history row with from, to, `ADMIN`, the admin's id, the note, the key and the time; the order `PACKED` at version 1 more; one `OrderPacked` with id, number, shopper and time; one audit entry `ORDER_STATUS_CHANGED` whose id is the history row's, with the number as subject, `ORDER_STATUS` from `CONFIRMED` to `PACKED`, the admin as actor, and no note |
| M3 | The shopper cancels a confirmed order, without a note; the shop cancels one that waits for its payment | Both saved; `OrderCancelled` names `CONFIRMED` and `PENDING_PAYMENT`; the audit entries name a customer with the shopper's id, and the shop |
| M4 | An admin cancels a confirmed order, a packed order, or declines a return, without a note, and with a note of spaces | 400 `move_note_needed`, nothing changes. With a note, saved |
| M5 | The same move again with the same key, right after, and once more after the order moved on | The same answer, with the first move's id and time; one history row, one event, one audit entry |
| M6 | The same key with another status, another mover, another admin, another note | 400 `move_key_reused` each time, nothing changes |
| M7 | The same key on another order | A move of that order |
| M8 | The order is no longer at the status that the mover saw; the same inside a transaction of an action, which catches the refusal | 409 `order_status_changed`, nothing changes; the action's transaction is not marked for rollback, and commits its own change |
| M9 | An order that does not exist; another shopper's order | 404 `order_not_found` both, nothing changes on the other's order |
| M10 | A move inside a transaction that fails after it | No history row, no event, no audit entry, the order at its status and version |
| M11 | The audit entry of a move delivered a second time | Still one entry |
| M12 | `SHIPPED` to `DELIVERED`, and `RETURN_REQUESTED` to `DELIVERED` | `OrderDelivered` for the first only, `OrderReturnDeclined` for the second |

## Races (integration, `OrderMoveRacesTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | An admin packs and the shopper cancels one confirmed order at the same moment, behind a start gate, 10 rounds | In every round exactly one wins and the other is 409 `order_status_changed`; one history row more, one event, one audit entry, and the status is the winner's |
| R2 | The same, with the test holding the order's row until both moves wait for it | Exactly one wins, every time, whatever the timing |
| R3 | One move sent twice at once with one key, 10 rounds | Both answers name the same move; one history row, one event, one audit entry |
| R4 | Ten admins pack one order at once, each with a key of their own, 5 rounds | One packs, nine are 409 `order_status_changed` |

## The database keeps the rules (integration, `OrderMoveRulesTest`)

Each statement is sent straight to the database as `pk_app`, the login of the running shop, and breaks one rule only.

| Id | Case | Expected |
|---|---|---|
| D1 | `pk_app` changes the status or the version of an order | "permission denied"; it may still change the payment status, and lock the row |
| D2 | A history row for every move that `orders.status_moves` does not hold, on an order at its first status | Refused with `order_status_history_move_allowed`, the order as it was; each move that it holds is applied |
| D3 | A move from a status that the order does not have | `order_status_history_from_holds` |
| D4 | A move that needs a note, without one; a note of no characters and of 501 | `order_status_history_note_given`, `order_status_history_note_form` |
| D5 | A move without a key, a first row with one, one key twice on one order; the same key on another order | `order_status_history_key_given`, `order_status_history_key_once`; applied |
| D6 | A second first row; a first row with another status than the order's, by an admin or by the shop, or after a move | `order_status_history_starts_once`, `order_status_history_starts_with_the_order`, `order_status_history_first_move` |
| D7 | `orders.status_moves` and the table of `Transitions` | The same rows; `pk_app` may not add, change or delete one |
| D8 | The statuses that `orders_status_known` and `orders.status_moves` allow, and the movers that it and the history allow | Exactly those of `OrderStatus` and `Mover.Kind` |
| D9 | A new order at `SHIPPED`, at `CONFIRMED` with its cash collected, or at version 3; one without its first row | `orders_start_placed`; `orders_start_in_history` when the transaction ends; the order as placing saves it is accepted |

## One way only (`OneWayToMoveAnOrderTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | Who calls `StatusHistory.write` | `OrderStates` only, and `OrderStates` does |
| A2 | The shop's Java code, more than 100 files of it | No SQL changes or deletes from `orders.orders`; only `StatusHistory` and `OrderBook` add history rows, and `OrderBook` once, the first row, with no status before it |

## Words for people (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | `ORDER_STATUS_CHANGED` in the history of changes | "Order moved to another status", in the group "Orders", which the page lists last, after "Shipping", with that one action |
| W2 | `ORDER_STATUS` from `PENDING_PAYMENT` to `CANCELLED` | "from Waiting for payment to Cancelled" |
| W3 | The subject of such an entry | "Order PK2612-00042", with no link until the page of an order exists (#147) |
| W4 | Each new error code | A sentence of its own, without digits |

## The shopper's copy of their data (`DataExportTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | An order that an admin packed and then cancelled with a note | The order's history in the copy: `CONFIRMED` by "you", `PACKED` and `CANCELLED` by "an admin", each with its time, and the note on the last; no admin's id |
| E2 | Two shoppers | The other's copy holds only its own order's first step, and not the note |

## What the user gets when something fails

There is no page yet.
A refused move answers with Problem Details (the standard JSON error body) and one of the five codes above, and changes nothing.
A database that does not answer gives 503 `service_unavailable` through the handler of every request, and the transaction leaves nothing.

## The reachability check

The new write is a row of `orders.order_status_history` with a status before it, which changes the order.
No request makes one yet, so every row of M and R calls `OrderStates.move` as an action will, then reads the history, the order, `platform.event_publication` and `audit.audit_log` back.
Each action ticket sends its own request and reads them back again.

## Not covered, and why

- **The actions over HTTP,** their stock, money and emails: later tickets.
- **Listeners of the new events:** nobody listens yet. The tests listen with a listener of their own, which shows that each event is saved durably with its move.
- **Moves of the payment status:** E13.

## Seen failing

Planted mistakes (`build/m146.py`), each noticed by the tests named in the pull request.
