# E03-04 Service contract serialization round-trip test harness

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`'s tests. Waiting for review.**
Ticket: #58 (E03-04), part of epic #13.
Test plan: [../test/issue-58-contract-round-trip-harness.md](../test/issue-58-contract-round-trip-harness.md)
Depends on: #57 (E03-03), which checks where contracts live and that they use no framework.

## Words used below

- **Contract:** the interface and records one service offers to the others, in its `api` package.
- **Serialize:** turn a value into text or bytes that can be sent. **Round trip:** serialize it, read it back, and compare.
- **JSON:** a common text format for data.
- **gRPC:** a way for programs on different machines to call each other.
- **Sample:** a made-up value used to try something out.
- **Reflection:** Java code that looks at other Java code, for example to list the fields of a record.

## What was already decided

- **Services are called in the same program now, and must be replaceable by gRPC calls later** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- **What a contract may use:** Rule 2 in [service-boundaries.md](../high-level/service-boundaries.md).

## The problem

Inside one program, any Java object can be handed from one service to another.
On separate servers, only what survives being turned into bytes arrives.
Nobody notices the difference until the day a service moves, when it is expensive to fix.

## The change

`ServiceContractsTest` runs on every build. It does four things.

1. **Finds every contract.** It reads all classes in the services' `api` packages. Each must be an interface whose name ends in `Api`, a record or an enum. The name matters, because the transaction guard from #57 recognises a contract by it.
2. **Checks every type.** It follows each argument, result and field down to the end, and refuses anything outside the allowed list. The message names the field.
3. **Sends a sample on a round trip.** Every argument, result, event, record and enum goes through JSON and back, and must come back the same.
4. **Checks that every error code is used once per service.** On another server only the code arrives, so it has to lead back to one error.

### Samples are built automatically

The ticket proposed a hand-written sample for every method.
Samples can be built from the types instead, so a new method is covered the moment it is written.
Every field is filled and no two values are alike, so a lost field or a changed order is noticed.

Some records refuse made-up values. A pincode, for example, accepts only six digits.
The build then asks for a sample, which is one line in `ContractSamples`.
A record whose fields are never all filled at once takes several samples, and each field must be filled in at least one of them.

### What is compared

Two comparisons run, because each misses something.

- `equals`, which catches a record that gives out a different value than it holds.
- A field by field comparison, which catches a record whose own `equals` overlooks a field.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| No service has a contract yet | The real check has nothing to look at and passes. The fixtures prove that it works |
| A record contains itself, such as a category tree | The sample goes two levels deep and stops |
| An event that no method mentions | Checked too, because events travel between services |
| A record with a type parameter, such as a page of any kind | Refused. gRPC messages have no such thing |
| `null` in a field | Allowed, and it survives the trip |

## What is deliberately not covered

- **gRPC files or adapters.** They are written when the first service moves.
- **Web requests and responses.** The check on the published API description covers those (E03-12).
- **Extra data on an error.** `ServiceException` carries only a code today. If E03-07 adds data to it, that data joins this check.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "Checking that contracts can cross a network". The owner can change them.

1. **Is no gRPC code written until a service moves?** Yes. Code for a server that does not exist would have to be kept working for nothing.
2. **Should a missing sample fail the build?** Yes, and it costs little, because most samples are automatic.
