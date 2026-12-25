# PolluxKart API

The backend: Java 25 and Spring Boot 4.2.
Each service is its own Maven module (a separately built part of a Java project), and `app` starts them all as one program.

## Run it

You need Java 25, and Docker running for the tests that use a real database.
The Maven wrapper (`mvnw`) downloads the right Maven by itself.

```
./mvnw -B test -pl app -am -Dtest=InvoicesTest -Dsurefire.failIfNoSpecifiedTests=false   # the test class that you work on
```

`make ci-heavy` in the folder above builds every module on GitHub, runs every test there, and looks for known security holes in our libraries.
The whole suite never runs on a laptop, because it makes one hot (owner decision, 2026-12-25).

To see the whole shop, start it in containers as in [infra/compose](../infra/compose/README.md).

To work on the API, run `POLLUXKART_API_AT=host.docker.internal:8080 make up`, and then the program by hand.
Copy the example settings once, from the repository root: `cp .env.example .env`.
Then, in `api/`:

```
./mvnw -B -q -DskipTests package
set -a; . ../.env; set +a
java -jar app/target/app-*.jar migrate     # create or update the tables, then stop
java -jar app/target/app-*.jar             # open the shop
java -jar app/target/app-*.jar make-admin priya@example.com   # next to the open shop: make an admin of somebody with an account
java -jar app/target/app-*.jar forget-authenticator priya@example.com   # let an admin set up another app for their codes
```

It answers on http://localhost:8080.
`set -a` hands every setting in `.env` to the program as an environment variable (a named value a program receives when it starts).

So far the only open addresses are `/api/v1/health`, `/api/v1/csrf`, `/api/v1/categories`, and those under `/api/v1/auth/` with which somebody gets an account, signs in and out, with Google too, or gets a new password. Every other one answers 401, "sign in first".

## Settings

Every setting is an environment variable, listed and explained in [.env.example](../.env.example).
None has a default, except for Google's public addresses in `application.yml`. The program does not start when one is missing or wrong, and says which.

To add one:

1. Add it to a settings record, such as `SiteSettings`, with a rule for what is valid. A password or key has the type `Secret`. A new record is named in `@EnableConfigurationProperties` on the configuration class that uses it.
2. Add it to `.env.example` with a comment, and to `app/src/test/resources/config/application.yml`.

The build fails if you forget either file, or leave `@Validated` off the record.

## Database changes

The tables are created by numbered SQL files called migrations, which [Flyway](https://github.com/flyway/flyway) applies in order, once each.

- A service's files are in its own folder, `src/main/resources/db/migration/<schema>/`, named `V<UTC date and time>__<what_it_does>.sql`.
- A service's first migration also adds its schema to `Migrations.SCHEMAS` in `app`. Copy the grants from `app/src/test/resources/migrationfixtures/good/sample/`.
- A migration that has been merged is never edited or undone. A mistake is corrected by a new one.
- The version before yours must still work after your migration, because a failed release goes back to it. Remove a column only in a release after the one that stopped using it.

## Who may call what

Every address is closed to strangers unless it is named in `SecurityConfiguration`.
To open one to them, name it there.

An address for admins begins with `/api/v1/admin/`. For every other one, say in `WhoMayCallWhatTest` who may call it, or the build fails. So nothing opens by accident, neither to strangers nor to shoppers.

Every change (`POST`, `PUT`, `PATCH`, `DELETE`) must prove that it comes from our own pages:

```
curl -c jar -i http://localhost:8080/api/v1/csrf          # sets the cookie __Host-XSRF-TOKEN
curl -X POST -H "Cookie: __Host-XSRF-TOKEN=<value>" -H "X-XSRF-TOKEN: <value>" http://localhost:8080/api/v1/...
```

Another website can make a shopper's browser send our cookie, but it can neither read it nor add the header.
Only `/api/v1/webhooks/**` is exempt, because a signature proves who sent those.

A request may be at most 128 KB. Only a picture that an admin uploads may have 4 MB, see `BodyLimitFilter`.

One internet connection may send `POLLUXKART_LIMITS_REQUESTS_PER_MINUTE` requests a minute. After that it gets 429, and `Retry-After` says how many seconds to wait.
Your own machine is never limited, so `curl` works as often as you like. To see a refusal, pretend to be a visitor with `-H "X-Forwarded-For: 203.0.113.1"`.

To limit one thing more tightly, a service counts it:

```java
private static final Limit SIGN_IN = new Limit("sign_in_per_email", 10, Duration.ofMinutes(15));

limiter.count(SIGN_IN, email);   // throws when it was too often, and the client is told how long to wait
limiter.countConnection(ANYBODY); // the same for the internet connection that asks
```

## Errors

Every error has the same shape, called Problem Details, with a `code` that never changes:

```json
{"type":"https://polluxkart.com/problems/not_found","title":"Not found","status":404,"code":"not_found","requestId":"..."}
```

- The address in `type` is the shop's own, from `shop.json`. It names the kind of problem and opens nothing.
- To refuse something, a service throws `ServiceException` with a code from its own enum. The message is for our logs and is never sent.
- Use a code from `CommonErrorCode` when one fits. Each new code needs wording on the website too.
- Do not log an exception that you throw on. `ProblemResponses` logs each failure once.

## The API's description

[openapi/openapi.json](openapi/openapi.json) describes every address, what it takes and what it answers. The website's code is generated from it.
A test fails when it is behind the code. `make gen-api` writes it and the website's code again.
Then look at what changed with `git diff openapi/`, because that is what the website will see.

- A field that can be null needs `@Nullable`. Without it, the website trusts that the field is there.
- A status other than 200 needs `@ResponseStatus`.
- Two controller methods may not have the same name, anywhere in the API.

## Logs

Every log line is one JSON object, so a tool can search by field.
To read plain text while you work, start the program with `LOGGING_STRUCTURED_FORMAT_CONSOLE=` in front of `java`.

Every request has an id. It is on all its log lines, in the `X-Request-Id` header of the answer, and in the error body.
So when a shopper reads out a reference number, search the log for that `requestId`.

Write facts as fields, and keep the message the same every time:

```java
log.atInfo()
    .addKeyValue("event", "order_placed")
    .addKeyValue("orderId", order.id())
    .log("order placed");
```

- `event` names what happened, in small letters with underscores. Alarms look for it, so it never changes.
- Never log an email, a phone number, a name, an address, a password, a token, or the body of a request. Log our ids.
- A flow that handles personal data has a test that ends with `Logs.assertNeverMention(output, "priya@example.com")`.
- `ERROR` means a person must look at it. Something we refused on purpose is `INFO`.
- **On a server, every `ERROR` line is also a report to Sentry,** a company that collects errors (#178). You need to do nothing for it.
  The report has the exception's type and stack trace, the `event`, and the request id. It never has the message or your other fields, so put what somebody needs to repair it into the log.
  To see one, follow [infra/compose/README.md](../infra/compose/README.md), "Look at a report of an error".

## Jobs

A job is something the program does again and again by itself, such as giving back stock that nobody paid for.

1. Write a `@Component` that implements `Job` from `shared-kernel`: a name, how often, how long at most, and what to do.
2. Make sure that doing it twice does no harm, and that a run finds what the last one left undone. A run can be cut off at any point.
3. In its test, call `run()` yourself. Jobs do not run by themselves in tests.
4. Add an alarm for it in the same pull request, once the alarms exist (E18-03): no `job_succeeded` in three times its interval.

The program starts it, makes sure that only one server runs it, and writes one line for each run. To follow one job, look for its name in the field `job`.

## Events

An event says that something happened, so that other work can follow: an email after an order, an audit record after a change in admin.

**Call or event?** Call the other service when you need its answer now, such as "is there stock?". Publish an event when the change is done either way, and nobody waits for what follows.

1. Write the event as a record in the `api` package of the service where it happened. Put ids and facts in it, and no personal data.
2. Publish it inside the transaction that makes the change. If the change is undone, so is the event.
3. Write a listener. It runs after the change is saved, on another thread:

```java
@ApplicationModuleListener(
    id = "order.confirmation_email",
    propagation = Propagation.NOT_SUPPORTED)
void on(OrderConfirmed event) {
  notification.send("order.confirmation_email/" + event.orderId().value(), address, email);
}
```

The service's `pom.xml` needs `spring-modulith-events-api` for this.
The `propagation` is for a listener that calls another service, as this one does. One that only changes its own tables leaves it out.

**A listener can run twice for one event,** for example when the server dies just after the work was done. Twice must have one effect:

- In your own tables, use a unique column and `ON CONFLICT DO NOTHING`.
- For another service, pass a key made from the event, such as `"order.confirmation_email/" + event.orderId().value()`.

**Names last.** Stored events still carry the old ones after a release. So never change a listener's `id`, or the name or package of an event, and never remove a field. A new field may be null.

### When a listener fails

It is tried again after 1 minute, then 2, 4 and so on, eight times in about two hours. Each failure is a warning in the log, `listener_failed`.
Then the program gives up and writes an error, `event_given_up`, with the `eventId`. Repair the cause first, and then let the event try again:

```sql
UPDATE platform.event_publication
SET status = 'FAILED', completion_attempts = 1, completion_date = NULL
WHERE id = 'the eventId';
```

## Audit log

Every action of an admin, and everything that matters for the safety of an account, leaves an entry that nobody can change.
Publish it in the transaction that makes the change:

```java
events.publishEvent(AuditEntry.now(clock, Actor.admin(admin), AuditedAction.USER_MADE_ADMIN, user));
```

Add a new action to `AuditedAction`. A value before and after needs a field in `AuditedField`, and never one that is personal or secret.

## Emails

A service never sends an email itself. It calls `NotificationApi`, as in the example above, and a job sends it within seconds.
To see the emails on your own computer, run `make up` and open the address that it prints after "Its emails".
How to add one is in [docs/services/notification/](../docs/services/notification/README.md), and what to do when they do not arrive is in the [runbook](../docs/platform/runbook.md).

## Is it working?

| Ask | It answers | Use it for |
|---|---|---|
| `http://localhost:8080/api/v1/health` | Can the store serve shoppers? Remembered for 5 seconds | Checks from outside. Anyone may call it |
| `http://127.0.0.1:8081/actuator/health/readiness` | The same, asked afresh | A deploy, which waits for it before sending shoppers |
| `http://127.0.0.1:8081/actuator/health/liveness` | Does the program itself still run? Never looks at the database | Deciding on a restart |

`UP` comes with the number 200. Anything else comes with 503, and the reason is in the log.
The two on port 8081 can be reached only from the same machine, or from inside the same container.

## What is where

| Folder | What it holds |
|---|---|
| `shared-kernel/` | The few types that mean the same thing everywhere: money, three ids, `EmailAddress`, the error types, `Secret`, the shop's name and address in `OurShop`, and how to limit something or repeat it |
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
- Everything in an `api` package must survive a trip over a network. `ServiceContractsTest` sends a sample of each argument, result, event and error code through JSON (a text format for data) and back.

### What a contract may use

`String`, `boolean`, `int`, `long`, `Instant`, `LocalDate`, `UUID`, enums, records made of these, `List`, `Map` with `String` keys, and the types in `shared-kernel`.
Anything else fails the build, and the message names the field.

The samples are built automatically.
Write one by hand only when the build says `... needs a sample`, which happens when a record's own rules refuse the automatic value.
Add it in `app/src/test/java/com/polluxkart/ContractSamples.java`, in `forTheRealServices()`:

```java
return new ContractSamples().with(new Pincode("560001"));
```

### When one of these fails

| The message says | What to do |
|---|---|
| `Module 'cart' depends on non-exposed type ... within module 'catalog'` | Use a type from catalog's `api` package. If it is not there, catalog has to offer it |
| `Module 'cart' depends on named interface(s) 'order :: api' ... Allowed targets: ...` | cart may not use order at all. Changing that needs a dated decision |
| `... was called inside an open transaction` | Finish your own database work first, then call the other service. An event listener sets `propagation = Propagation.NOT_SUPPORTED` |
| `... uses double, which may not be in a contract` | Use a type from the list above. Money is `Money`, and a value that may be missing is a field that can be null |
| `... changed on the way` | The record does not give back what it was given. Look for an accessor that changes its value, or a field left out of JSON |
| `... is empty in every sample` | Fill that field in at least one of the samples you wrote |
| `Rule '...' was violated` | The sentence after "because" gives the reason, and the lines below it name the class |

What each service does is described in [docs/services/](../docs/services/README.md).
