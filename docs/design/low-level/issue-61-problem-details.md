# E03-07 Problem Details errors and the error code catalogue

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #61 (E03-07), part of epic #13.
Test plan: [../test/issue-61-problem-details.md](../test/issue-61-problem-details.md)
Depends on: #56 (E03-02).

## Words used below

- **Problem Details (RFC 9457):** a standard JSON shape for HTTP errors.
- **Error code:** a short fixed text such as `price_changed` that names one kind of failure.
- **Exception:** Java's way of signalling that something went wrong.
- **Stack trace:** the list of calls that led to an exception. Useful to us, and revealing to outsiders.
- **Request id:** a unique id per request, which leads to its log lines.
- **Filter:** code that runs before a request reaches any controller.

## What was already decided

- **Services must be replaceable by gRPC calls later** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)). So a failure carries a category that fits both HTTP and gRPC, and never an HTTP status.

## The change

### One shape

```json
{
  "type": "https://polluxkart.com/problems/validation_failed",
  "title": "Some fields are invalid",
  "status": 400,
  "code": "validation_failed",
  "requestId": "0192f7c4-2b1e-7a3d-9c55-1f0e8a6b2d11",
  "errors": [{ "field": "items[0].quantity", "code": "out_of_range" }]
}
```

`errors` is there only when fields are wrong, and `field` is the path the client sent.
The standard also allows a free text called `detail`. We never send one, because that is where internal messages leak out.

### Who does what

| Class | Job |
|---|---|
| `ProblemResponses` | The only place that builds the body. Also maps each category to its HTTP status |
| `ApiExceptionHandler` | Turns whatever a controller throws into that body, and logs each failure of ours once |
| `FieldProblems` | Finds which fields are wrong, and gives each a code such as `required` |
| `FallbackErrorController` | Answers when some code only set an error status. It replaces Spring Boot's error page, which has another shape |
| `CommonErrorCode` | The fourteen codes that belong to no service |

### Three mappings that services do not have to make

- Two people changed the same row: `concurrent_update`, 409. This often appears only when the transaction commits, after the service's own code has finished.
- The database cannot be reached: `service_unavailable`, 503.
- Anything nobody expected: `internal_error`, 500.

### One code more than the ticket listed

`not_acceptable`, for a client that asks for a format we do not have.
Spring answers that with 406, and none of the listed codes fits it.

### What is logged

A failure of ours (a status of 500 or more) is logged once, at ERROR, with its cause.
A refusal by a service is one line at INFO.
A mistake in a request, such as a wrong address, got its line at INFO in E03-08 (#62).

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| JSON that cannot be read, or text where a number belongs | `malformed_body`, without details, because the parser's message names our classes |
| A missing header or parameter, or an id that is not an id | `validation_failed`, naming it as the client knows it |
| A rule about the whole body and not one field | `validation_failed`, with an empty `field` |
| A client that accepts only images | It still gets the JSON problem |
| A status with no code of its own, such as 418 | 400 `validation_failed` below 500, and `internal_error` above |
| Somebody opens `/error` directly | `not_found` |
| An address so malformed that the web server refuses it before our code runs | A bare 400 page from the web server, without details |

## What is deliberately not covered

- **The request id itself.** E03-08 (#62) sets it, and this ticket sends whatever it finds. That ticket also covers failures inside a filter, because the id is what makes those hard.
- **Errors that carry data,** such as the new quote with `price_changed`. The first ticket that needs one adds it to `ServiceException` and to the contract check from #58.
- **Sign-in and rate limit answers.** E03-10 and E03-11 write them through `ProblemResponses`.
- **Field problems found by a service.** Only the web layer finds them today, so that type stays in `app` and not in `shared-kernel`.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "What an error tells a shopper". The owner can change them.

1. **Someone else's order: "not found" or "not allowed"?** Not found.
2. **The same message for an unknown email and a wrong password?** Yes.
3. **No free text from the API?** Yes. The website writes every sentence.
