# Test plan: E03-09 Health, liveness and readiness endpoints

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed, three runs in a row.**
Ticket: #63 (E03-09).
Design: [../low-level/issue-63-health-endpoints.md](../low-level/issue-63-health-endpoints.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `HealthTest` starts the whole program. `DatabaseDoor` stands between it and the test database, and can refuse, go silent and open again, while other tests keep using the same database.
- `MovableClock` stands still until a test moves it, so no test waits for the 5 seconds to pass.

## Flow 1: the answers

| Id | Case | Expected |
|---|---|---|
| H1.1 | The database answers | All three say exactly `{"status":"UP"}` with 200 |
| H1.2 | The database is stopped | Public and readiness say exactly `{"status":"DOWN"}` with 503. Liveness stays UP |
| H1.3 | The database comes back | Everything is UP again, without a restart |
| H1.4 | The database goes silent | The public check says DOWN within 10 seconds. Liveness stays UP |
| H1.5 | The program says that it takes no visitors | Public DOWN, readiness `OUT_OF_SERVICE`, both with 503. Liveness stays UP |

## Flow 2: not too often

| Id | Case | Expected |
|---|---|---|
| C2.1 | Calls within 5 seconds, and one after | One check, then a second one |
| C2.2 | 200 calls at the same moment | One check |

## Flow 3: nothing else is offered

| Id | Case | Expected |
|---|---|---|
| N3.1 | `env`, `configprops`, `heapdump` and eight more Actuator addresses | 404 on both ports |
| N3.2 | The internal checks on the public port | 404 |
| N3.3 | The internal port, from the machine's network address | No connection |

N3.3 is skipped on a machine without a network.

## Tried by hand, 2026-12-19

- The packaged program with a database in a container. Frozen: DOWN after 3.0 seconds. Running again: UP. Stopped: DOWN after 3.0 seconds, and at once for the next caller.
- With Spring Boot's own database check, H1.4 fails because the answer never comes.
- Without the loopback address, N3.3 fails.
