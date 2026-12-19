# E04-02 Typed API client

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/lib/api/`. Waiting for review.**
Ticket: #70 (E04-02), part of epic #14.
Test plan: [../test/issue-70-typed-api-client.md](../test/issue-70-typed-api-client.md)

## Words used below

- **API:** the part of our backend that the website talks to.
- **Client:** the code that sends a request to the API and reads the answer.
- **Type:** a description of the shape of some data, which is checked before the program runs.
- **Cookie:** a small text that the browser keeps and sends along. Ours says who is signed in.
- **CSRF (Cross-Site Request Forgery):** another website makes a shopper's browser send a request to us. See #64.
- **Proxy:** the web server in front of ours, Caddy, which passes requests on.

## What was already decided

- Website and API live in one repository and can change together (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- The store is rebuilt because, among other things, the first version showed products that did not exist (owner decision, 2026-09-13).
- The API describes itself in `api/openapi/openapi.json` (#66), and every error has one form (#61).

## The change

### Types come from the API's description

`pnpm gen-api` writes `schema.d.ts`. A field that was renamed in the API then fails the type check wherever the website uses it.

### Three clients

| Client | Passes on | Why it is separate |
|---|---|---|
| `catalogApi` | Nothing about the visitor | Its pages are kept and shown to everyone. Personal data in one of them would reach strangers |
| `serverApi` | Cookies, address and request id | For pages of one visitor. Without the address, the API would take every visitor for our own server and never limit anybody (#65) |
| `browserApi` | The browser adds the cookie | For everything that changes something |

The first two can only read. They refuse to be built into code for the browser.
So there is one path for changes, and one place that handles the CSRF token.

### The CSRF token

Every change repeats the token from a cookie. Without a cookie, the client fetches one first.
When the API refuses an old token, it sends a new one along, and the client tries once more.

### One way to fail

`unwrap` gives the data or throws an `ApiError`.
It translates only failures of the call itself. Next.js throws errors of its own to say that a page must be built for each visitor, and those must get through. The first version of `unwrap` caught them, and the build failed.

### Rules that a check enforces

`pnpm lint` refuses `fetch`, the library behind the clients, and an API address written as text, everywhere outside `src/lib/api/`.

### The address of the API

`API_INTERNAL_URL` says where the website's server finds the API. The website stops at once when it is missing.
Next.js itself would stay up and answer every page with an error.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The API does not answer, or breaks off | `unreachable`. The website's log has the request id |
| A proxy answers with a page of its own | `unreadable_answer`, with the status and the request id if there is one |
| The shopper leaves while a call runs | The call stops, and nothing is reported |
| The API is newer, and sends an error code the website does not know | It arrives as it is. E04-03 gives it a general sentence |

## What later tickets must do

- **E04-03:** sentences for every code, and a page for failures. Until then a failed page shows the plain error page of Next.js.
- **E04-04:** keeping the answers of `catalogApi`.
- **E05-01:** the proxy in front of both programs. Without it, a page from `pnpm dev` cannot reach the API from the browser.
- **E04-08:** `pnpm lint` and the tests in `make ci`.
- **E07-02:** the first real change through `browserApi`, tried in a browser.

## Questions on the ticket, and how they were settled

Does every page say honestly that the API cannot be reached, and never show made-up data? Yes.
This is a delegated choice (2026-12-20), in [decisions.md](../../platform/decisions.md), "When the website cannot reach the API". The owner can change it.
