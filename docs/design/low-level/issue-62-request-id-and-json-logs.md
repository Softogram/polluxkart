# E03-08 Request id and structured JSON logging

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #62 (E03-08), part of epic #13.
Test plan: [../test/issue-62-request-id-and-json-logs.md](../test/issue-62-request-id-and-json-logs.md)
Depends on: #56 (E03-02) and #61 (E03-07).

## Words used below

- **Request id:** a unique id given to one request and written on every log line it causes.
- **JSON log:** a log line with named fields, which a tool can search.
- **MDC (Mapped Diagnostic Context):** fields the logging library keeps per thread and adds to every line by itself.
- **Thread:** one line of work inside the program. A request can hand part of its work to another one.
- **Filter:** code that runs before a request reaches any controller.
- **Personal data:** anything that identifies a person, such as an email.

## What was already decided

- Nothing in the decision log about logs. The [security rules](../../platform/security.md) already said that personal data never appears in them.
- The first version printed personal data and had no way to follow one request ([audit](../../legacy/audit-2026-09.md), section 5).

## The change

### From a reference number to what happened

1. `RequestIdFilter` runs first and gives the request an id. An id that the caller sent is kept when it has 8 to 64 letters, digits or dashes, and replaced otherwise. So nobody can write fake log lines through it.
2. The id goes into the `X-Request-Id` header, the error body, and every log line.
3. Every error answer leaves exactly one line, written by `ProblemResponses`:

```json
{"@timestamp":"2026-12-19T16:25:29.908627Z","level":"INFO","message":"request refused","requestId":"support-call-17","event":"request_refused","code":"not_found","method":"GET","route":"/**"}
```

`route` is the pattern, such as `/orders/{id}`. The address itself could hold an email or a token.

### Other threads

`LoggingConfiguration` hands the fields on when work moves to another thread, and puts back what that thread had before.
Spring Boot applies it to its background threads, which also run the listeners to events between services.

### A failure inside a filter

The error handler from #61 sees only controllers.
`UnexpectedErrorFilter` sits right behind the request id and catches the rest, so these failures have an id and the same shape too.

### Keeping personal data out

| Way in | What stops it |
|---|---|
| A printed line | The build refuses `System.out` and `printStackTrace` |
| A database error: PostgreSQL explains a duplicate with `Key (email)=(...)` | `logServerErrorDetail=false` on the shop's connections and on the migrations. The name of the broken rule stays |
| The address of a request | Only its pattern is logged |
| A line written by hand | `Logs.assertNeverMention`, which every flow with personal data uses in its test |

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The program cannot start | The reason is logged as JSON too |
| An answer breaks off halfway | The failure is logged, and no error body is put behind the half answer |
| A shopper closes the page while the answer is being sent | Not a failure of ours, so no ERROR |
| The web server refuses a malformed address before our code runs | No id, and no log line |
| A listener runs again later, after a restart | It has no request, so it logs the id of the order or payment |

## What is deliberately not covered

- **The website's own logs and its request id.** E04-02.
- **Collecting the logs, alarms, and how long they are kept.** E06 and E18-03.
- **Error monitoring with Sentry.** E18-04, built in [#178](issue-178-error-monitoring.md).
- **The account id on log lines.** The session filter adds it in E03-10.
- **A database message that has the value in its first sentence,** such as `invalid input syntax for type uuid: "..."`. The driver keeps that sentence. Our queries send typed values, so it should not occur.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "What may be written in the logs". The owner can change them.

1. **IP addresses?** For security events only.
2. **The list of what is never logged?** As proposed.
3. **The account id on log lines?** Yes.
