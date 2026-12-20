# E04-07 How the website is tested

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #75 (E04-07), part of epic #14.
Test plan: [../test/issue-75-website-tests.md](../test/issue-75-website-tests.md)

## Words used below

- **API:** the part of the shop that answers the website's questions about products, carts and orders.
- **Stand-in:** something that plays the part of the API during a test.
- **Type check:** a program that finds, among other things, a field that does not exist, without running the code.

## What was already decided

- A feature and its tests ship in one pull request ([development-process.md](../../platform/development-process.md)).
- A test that skips itself counts as failing ([testing.md](../../platform/testing.md)).

## What was built before this ticket

The tickets #69 to #74 already brought Vitest (which runs the tests), Testing Library (which finds things on a page by their name, as a screen reader does) and a test that starts the real website.

## The change

`standInApi()` in `src/test/api.ts` answers the calls of one test:

```ts
const api = standInApi()
api.answers('get', '/api/v1/health', { status: 'UP' })
api.refuses('post', '/api/v1/orders', 'rate_limited', 429)
// ... run the code ...
expect(api.calls).toEqual(['GET /api/v1/health'])
```

- **Its answers have the types of the API's own description.** A missing or invented field fails the type check. The first version's tests passed with answers that the API never gave.
- **A call without an answer makes the test fail.** Otherwise the page would show its error state, and a careless test would be content with that.
- **It remembers each call.** So a test can load a page with 2 categories and with 20, and compare how often it asked.

`pnpm lint` refuses a test that is skipped, or that makes others skip.
It also refuses made-up data of tests in the website itself. The first version showed products to shoppers that did not exist.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An address with a changing part, such as `/api/v1/orders/{number}` | One answer covers all of them |
| A test sets two answers for one address | The newer one counts |
| An answer without content (204) | Written as `undefined` |

## What later tickets must do

- **E09-07 (#111) and the other lists:** a test that compares the number of calls.
- **E04-08 (#76):** `make ci` runs these tests.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How the website is tested". The owner can change them.

1. **A minimum for coverage?** No.
2. **Refuse skipped tests automatically?** Yes.
