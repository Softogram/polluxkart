# Test plan: E04-02 Typed API client

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #70 (E04-02).
Design: [../low-level/issue-70-typed-api-client.md](../low-level/issue-70-typed-api-client.md)

## How these run

`pnpm test` in `web/`. The tests in `src/lib/api/` replace `fetch`. The ones in `tests/` build and start the real website, with a small server in place of the API.

| Id | Case | Expected |
|---|---|---|
| C1.1 | The committed types against the API's description | The same |
| C1.2 | A page uses `fetch`, the library or an address as text | Refused, and told where to look |
| C2.1 | An error of the API | An `ApiError` with code, status, request id and field errors |
| C2.2 | An answer that is a proxy's page, empty, of another form, or not JSON | `unreadable_answer` |
| C2.3 | No answer, an answer that breaks off, one that takes too long | `unreachable` |
| C2.4 | The page stops the call, or Next.js throws an error of its own | Passed on untouched |
| C3.1 | `catalogApi`, even when given a cookie | Sends no header about the visitor |
| C3.2 | `serverApi` | Passes on cookies, address and request id, and nothing else. Makes an id when there is none |
| C3.3 | Either of them in code for the browser | Refused |
| C4.1 | `browserApi` reads | No token |
| C4.2 | `browserApi` changes something | Repeats the token, and fetches one first when there is none |
| C4.3 | The token is refused | One more try with the new token and the same content, never two |
| C4.4 | A change is refused for another reason | Not repeated |
| C5.1 | `/account` asks the API | Shows the answer. The API got the visitor's cookie and a request id |
| C5.2 | The API goes away | `/account` shows nothing made up (since #71 it says so in plain words), and the front page still works |
| C5.3 | `API_INTERNAL_URL` is missing or no address | The website ends at once and says so |

## Tried by hand, 2026-12-20

| Case | Result |
|---|---|
| PostgreSQL 18, the packaged API and the built website together | `/account` shows `UP`, which came from the API |
| The API stops | `/account` answers 500, the front page 200. The website's log names the code and the request id |
| `catalogApi` in a client component | The build fails and shows the way to the import |
| A field renamed in `schema.d.ts` | The type check fails in the page, and C1.1 fails |

Not tried yet: a change from a real browser. The API has no address for one until E07-02.
