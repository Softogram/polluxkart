# E03-09 Health, liveness and readiness endpoints

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #63 (E03-09), part of epic #13.
Test plan: [../test/issue-63-health-endpoints.md](../test/issue-63-health-endpoints.md)
Depends on: #60 (E03-06).

## Words used below

- **Liveness:** is the program running and not stuck? If not, a restart helps.
- **Readiness:** can it serve shoppers right now? If not, send it no visitors, but a restart does not help.
- **Actuator:** Spring Boot's built-in addresses for the people who run a program.
- **Connection pool:** a few open database connections that requests share, because opening one takes time.
- **Loopback address (`127.0.0.1`):** an address that only programs on the same machine can reach.

## What was already decided

- The first version always said "healthy", even with its database down ([audit](../../legacy/audit-2026-09.md), section 5).
- `/api/v1/health` is open to anyone ([architecture.md](../../platform/architecture.md), section 4).

## The change

| Address | Port | Says | Looks at the database |
|---|---|---|---|
| `/api/v1/health` | 8080, public | Can the store serve shoppers? | Yes, at most once in 5 seconds |
| `/actuator/health/readiness` | 8081, same machine only | The same, asked afresh | Yes |
| `/actuator/health/liveness` | 8081, same machine only | Does the program still run? | Never |

Each answers `{"status":"UP"}` with 200, or `{"status":"DOWN"}` with 503, and nothing else.
A script should look at the number and not at the word, because readiness knows one more word, see below.

`StoreHealth` remembers the public answer. Callers who arrive during a check wait for that one, so a flood of calls still causes one check.

### A database that goes silent

A stopped database refuses a connection at once. One that vanished from the network answers nothing, and whoever asks waits.
Two limits that came with the libraries would have made the health check hang exactly then:

- The pool waited 30 seconds for a connection. Now 3, for shoppers' requests too.
- Spring Boot's database check waits for ever. Ours gives up after 2 seconds.

So the store says "down" within about 5 seconds.

### A rule that changed

Until now, the build allowed a controller outside a service only for the last error page.
Now the program itself, the package `com.polluxkart`, may have them, because the health check belongs to no service either.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The database is stopped or silent | Public and readiness say DOWN, liveness stays UP, and the log has the reason |
| The database comes back | The store recovers without a restart. A check may first meet a connection that broke, and say DOWN once more |
| The program is starting or shutting down, and takes no visitors | Public says DOWN. Readiness says `OUT_OF_SERVICE`, also with 503 |
| Somebody publishes port 8081 by mistake | It listens on the loopback address only, so nobody reaches it |
| Any other Actuator address | 404 on both ports |

## What is deliberately not covered

- **Waiting for readiness in the deploy script.** E06-05.
- **The outside check and its alarm.** E18-03.
- **A query that is already running when the database goes silent.** It waits until the operating system gives up, which can take many minutes. No service has a query yet. The first one that does should set a limit for all of them.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "The store's health checks". The owner can change them.

1. **Who may call the public check?** Anyone.
2. **Only "up" or "down"?** Yes.
