# Test plan: E03-04 Service contract serialization round-trip test harness

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #58 (E03-04).
Design: [../low-level/issue-58-contract-round-trip-harness.md](../low-level/issue-58-contract-round-trip-harness.md)

This ticket is itself a check, so most of these rows give it something broken and expect it to notice.

## How these run

- `./mvnw -B verify` in `api/`. No database and no Docker.
- The fixtures (small pieces of code that exist only for these tests) are in `api/app/src/test/java/contractfixtures/`.

## Flow 1: what must be accepted

| Id | Case | Expected |
|---|---|---|
| A1.1 | The real services | No problems |
| A1.2 | A contract that uses every allowed type, contains itself, and has an event and error codes | No problems |
| A1.3 | Which things were sent in A1.2 | Arguments, results, the event, the error codes and a shared type are all on the list |

A1.3 exists because a check that never looked at anything would also report no problems.

## Flow 2: what must be refused

| Id | Case | Expected |
|---|---|---|
| R2.1 | Fourteen fields, arguments and results, each with a type that is not allowed | Each is named, with its type |
| R2.2 | A class that is not a record, and an interface whose name does not end in `Api` | Both named |
| R2.3 | A record that gives out a mask instead of its value | Refused |
| R2.4 | A record that leaves a field behind and has its own `equals` that hides it | Refused, naming the field |
| R2.5 | A record that refuses the automatic sample | The message asks for one and gives the record's reason |
| R2.6 | A hand-written sample with four fields left empty | Each field is named |
| R2.7 | Two errors with the same code | Refused, naming the code |

## Flow 3: tried by hand while building, then undone

| Id | Case | Result on 2026-12-19 |
|---|---|---|
| H3.1 | Remove the `equals` comparison | R2.3 fails, so it is needed |
| H3.2 | Remove the field by field comparison | R2.4 fails, so it is needed |
| H3.3 | Add a price as a `double` to the real catalog contract | A1.1 fails |

## What is deliberately not covered, and why

- **gRPC itself.** None exists. JSON stands in for it.
- **Speed.** This proves that values survive, not how fast they travel.
