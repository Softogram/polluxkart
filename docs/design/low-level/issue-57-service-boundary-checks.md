# E03-03 Service boundary checks with Spring Modulith and ArchUnit

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #57 (E03-03), part of epic #13.
Test plan: [../test/issue-57-service-boundary-checks.md](../test/issue-57-service-boundary-checks.md)
Depends on: #56 (E03-02), which created the modules.

## Words used below

- **Spring Modulith:** a Spring library that treats each top-level package as a module and checks which modules may use which.
- **ArchUnit:** a test library that reads compiled classes and fails when they break a rule about structure.
- **Transaction:** a group of database changes that either all happen or none happen.
- **Aspect:** code that runs around other code without that code calling it. Here it runs before every call to another service.
- **Fixture:** a small piece of code that exists only so a test has something to check.
- **Event listener:** code that runs because another part of the program announced that something happened.

## What was already decided

- **Services are independent and can move to their own servers later** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- **The one-way dependency table, Rule 7,** is an owner decision (confirmed 2026-12-19).

## The problem

Ticket #56 made Maven refuse loops, and a test refuse any dependency that is not in the Rule 7 table.
One gap stayed open: cart may depend on catalog, so nothing stopped cart from using catalog's private classes.
A rule that only a reviewer enforces gets broken on a busy day.

## The change

### Which service may use which

One test in `app` runs Spring Modulith's check on the real program.
It fails when a service uses another service's `internal` package, or uses a service it did not declare in its `package-info.java`.

### What may go where inside a service

Eight ArchUnit rules, in `BoundaryRule.java`:

| Rule | Why |
|---|---|
| A contract (an `api` package) uses no framework | Another server must be able to read it without our frameworks |
| A contract never uses its own `internal` package | Private types, database entities above all, must not leave the service |
| `shared` depends on no service | Every service depends on it |
| Database entities live in `internal.persistence` | So the rules below can find them |
| Controllers live in `internal.web` | Same |
| Controllers never touch `internal.persistence` | They ask the service, which knows the rules |
| Controllers neither return nor accept an entity, even inside a list | A shopper must not read or overwrite a column by accident |
| Controllers open no transaction | A transaction belongs to the service method that makes the change |

Two of these are stricter than the ticket asked for.
The ticket named returning an entity; accepting one is refused as well, because that lets a request overwrite columns the form never showed.
The ticket named entities inside a contract; every private type is refused there.

### The transaction guard

`ServiceCallGuard` runs before every call to a method of a `*Api` interface.
If the caller has a transaction open, it throws, and that one request fails.

Without it, the mistake is silent.
Both services share one database today, so the called service would quietly join the caller's transaction.
If the caller then failed, the database would undo work the other service had already reported as done.

It runs before the transaction the called service opens for itself, so that one is not mistaken for the caller's.

### A listener that calls another service needs one extra setting

The architecture skill showed an event listener calling `notification` from inside `@ApplicationModuleListener`.
That annotation opens a transaction for the listener by default, so the guard would have refused its call.

A listener that calls another service is therefore written like this:

```java
@ApplicationModuleListener(id = "order.confirmation_email", propagation = Propagation.NOT_SUPPORTED)
void on(OrderConfirmed event) { ... }
```

Nothing is lost by it.
The stored event is still marked complete only when the listener succeeds, and it is still tried again when the listener fails.
This was checked with a throwaway program against PostgreSQL 18 on 2026-12-19.
The skill now shows this form.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A service has no classes yet | Its rules have nothing to check and pass. The fixtures prove that each rule works |
| A new rule is added without a fixture that breaks it | The test fails and asks for one |
| A rule is written so that it matches nothing | The "good" fixtures fail it, because there a rule must find something to check |
| A service calls its own `*Api` inside its own transaction | Refused too. Inside a service, call the service class, not the contract |
| The running shop hits the guard | That request fails with an internal error, and the log names the method that was called |

## What is deliberately not covered

- **The contract round-trip test:** E03-04.
- **Rules about one feature,** such as payment webhooks. They arrive with their tickets.

## Questions on the ticket, and how they were settled

The first two are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "Service boundary checks". The owner can change them.

1. **Should a violation fail the build, or only warn?** It fails the build. A warning nobody has to act on is not a boundary.
2. **Is the transaction guard active only in tests, or in the running shop too?** Both. The same code then behaves the same way everywhere, and one failed request is better than wrong data nobody notices.
3. **Is the Rule 7 table the one these checks enforce?** Yes. The owner confirmed the table on 2026-12-19.
