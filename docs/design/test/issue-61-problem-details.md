# Test plan: E03-07 Problem Details errors and the error code catalogue

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #61 (E03-07).
Design: [../low-level/issue-61-problem-details.md](../low-level/issue-61-problem-details.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `ApiErrorsTest` starts the whole program and sends real HTTP requests to a few made-up addresses that fail in different ways.
- The made-up failures contain a text that looks like SQL and a class name. It must reach the log and never the client.

## Flow 1: one shape

Each row checks the status, the code, the content type `application/problem+json`, the request id, and that the body has no `detail`, `instance`, `timestamp` or `trace`.

| Id | Case | Expected |
|---|---|---|
| S1.1 | An unknown address, and `/error` itself | 404 `not_found` |
| S1.2 | A wrong method | 405 `method_not_allowed`, and the header that lists the right one |
| S1.3 | A body that is not JSON | 415 `unsupported_media_type` |
| S1.4 | A client that accepts only images | 406 `not_acceptable`, still as JSON |
| S1.5 | A request that is too large | 413 `payload_too_large` |
| S1.6 | A service refuses, with its own code | 409 and that code |
| S1.7 | Two people changed the same row | 409 `concurrent_update` |
| S1.8 | The database, or a supplier, cannot be reached | 503 |
| S1.9 | A bug in a controller, and a bug in a filter | 500 `internal_error` |
| S1.10 | A filter that only sets a status: 403, and the odd 418 | `forbidden`, `validation_failed` |
| S1.11 | One complete body, compared letter by letter | Exactly the documented fields, in order |

## Flow 2: which field is wrong

| Id | Case | Expected |
|---|---|---|
| F2.1 | A body with four wrong fields, one of them inside a list | Each is named by its path, with the right code. The correct list entry is not mentioned |
| F2.2 | A header and a parameter missing, a parameter of the wrong kind, one out of range, an id that is not an id | Named as the client knows them |
| F2.3 | Half a JSON document, and a word where a number belongs | `malformed_body`, and none of our class names |

## Flow 3: what is logged

| Id | Case | Expected |
|---|---|---|
| L3.1 | Four failures of ours | One ERROR line each, with the cause. The answer contains nothing of it |
| L3.2 | Four refusals and mistakes in a request | No ERROR, no WARN, no stack trace |

## Flow 4: the list of codes

| Id | Case | Expected |
|---|---|---|
| C4.1 | Every code in the program | Small letters and underscores, a title, and used by one service only |
| C4.2 | A code shared by two services, one written `SoldOut`, one without a title | Each is refused |

## Tried by hand, 2026-12-19

With `FallbackErrorController` switched off, three rows of S1.1 and S1.10 fail, so it is needed.
