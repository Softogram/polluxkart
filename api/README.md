# PolluxKart API

The backend: Java 25 and Spring Boot 4.2.
Each service is its own Maven module (a separately built part of a Java project), and `app` starts them all as one program.

## Run it

You need Java 25.
The Maven wrapper (`mvnw`) downloads the right Maven by itself.

```
./mvnw -B verify                     # build every module and run every test
./mvnw -B -q -DskipTests install     # needed once before the next command
./mvnw -pl app spring-boot:run       # start the program on http://localhost:8080
```

There are no endpoints yet, so every address answers 404.

## What is where

| Folder | What it holds |
|---|---|
| `shared-kernel/` | The few types that mean the same thing everywhere: money, three ids and the error types |
| `app/` | The program that wires the services together. It has no business rules |
| every other folder | One service. Its own README links to its rules |

Inside a service, `api` is what other services may use, and `internal` is private to it.

## Rules the build checks

- A service may depend only on the services listed for it in Rule 7 of [service-boundaries.md](../docs/design/high-level/service-boundaries.md).
To change that, change the table there with a dated decision, then the module's `pom.xml` and `package-info.java`.
- Only the parent `pom.xml` chooses library versions.
- A new type in `shared-kernel` needs a dated entry in [decisions.md](../docs/platform/decisions.md).

- A service may use only another service's `api` package, never its `internal` one.
- Inside a service, each kind of class has its place. The rules are in `app/src/test/java/com/polluxkart/BoundaryRule.java`.
- A service may not call another one while it has a database transaction open. `ServiceCallGuard` refuses the call, in tests and in the running shop.

### When one of these fails

| The message says | What to do |
|---|---|
| `Module 'cart' depends on non-exposed type ... within module 'catalog'` | Use a type from catalog's `api` package. If it is not there, catalog has to offer it |
| `Module 'cart' depends on named interface(s) 'order :: api' ... Allowed targets: ...` | cart may not use order at all. Changing that needs a dated decision |
| `... was called inside an open transaction` | Finish your own database work first, then call the other service. An event listener sets `propagation = Propagation.NOT_SUPPORTED` |
| `Rule '...' was violated` | The sentence after "because" gives the reason, and the lines below it name the class |

What each service does is described in [docs/services/](../docs/services/README.md).
