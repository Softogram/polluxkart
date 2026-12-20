# Test plan: E03-03 Service boundary checks with Spring Modulith and ArchUnit

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #57 (E03-03).
Design: [../low-level/issue-57-service-boundary-checks.md](../low-level/issue-57-service-boundary-checks.md)

A check that cannot fail proves nothing.
So every rule is tested three ways: the real code follows it, a fixture that breaks it is refused, and a fixture that follows it is accepted.

## How these run

- `./mvnw -B verify` in `api/`. No database and no Docker.
- The fixtures are in `api/app/src/test/java/boundaryfixtures/`, in `good` and `bad`. They are never part of the program.
- They sit outside `com.polluxkart`, so starting the application in a test never loads them.

## Flow 1: which service may use which

| Id | Case | Expected |
|---|---|---|
| M1.1 | The real services | Accepted |
| M1.2 | `beta` uses a class from `alpha`'s `internal` package | Refused, and the message names both modules and both classes |
| M1.3 | `gamma` uses `alpha`'s contract without declaring it | Refused, and the message names both |
| M1.4 | Three services that follow the rules | Accepted, and all three were found |

## Flow 2: what may go where inside a service

Each rule runs on the real code, on `bad` and on `good`.

| Id | Rule | Fixture that must be refused |
|---|---|---|
| R2.1 | A contract uses no framework | `ExposesTheFramework` |
| R2.2 | A contract never uses `internal` | `ExposesAnEntity` |
| R2.3 | `shared` depends on no service | `KnowsAService` |
| R2.4 | Entities live in `internal.persistence` | `EntityInTheWrongPlace` |
| R2.5 | Controllers live in `internal.web` | `ControllerInTheWrongPlace` |
| R2.6 | Controllers never touch persistence | `SkipsTheService` |
| R2.7 | Controllers neither return nor accept an entity | `ReturnsAnEntity` (inside a list), `AcceptsAnEntity` |
| R2.8 | Controllers open no transaction | `OpensATransaction` (on a method), `IsATransaction` (on the class) |

On `good`, a rule that matches nothing fails, so a rule cannot pass by never looking.
On `bad`, a rule with no fixture fails, so a new rule cannot arrive untested.

## Flow 3: the transaction guard

These start the real application with one extra service, whose implementation opens a transaction of its own.

| Id | Case | Expected |
|---|---|---|
| G3.1 | A call with no transaction open | Goes through, although the called service opens its own |
| G3.2 | A call inside an open transaction | Refused, naming the method |
| G3.3 | A caller that suspends its transaction first, as an event listener does | Goes through |

G3.1 is what proves the guard runs at the right moment.
With the guard placed last instead, G3.1 and G3.3 fail, because the called service's own transaction is then mistaken for the caller's.

## What is deliberately not covered, and why

- **A real database.** No service has one yet. The guard only asks Spring whether a transaction is open, and the test opens one through Spring's own transaction manager.
- **A listener on real stored events.** That is E03-14, which brings the event table.
