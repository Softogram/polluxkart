---
name: polluxkart-testing
description: Use before writing, reviewing, or changing any test in PolluxKart (Java unit, Testcontainers integration, contract, Vitest, Playwright end-to-end, accessibility, Lighthouse budgets), and before starting any bug fix. Covers the six rules, where each kind of test lives, the concurrency, webhook, authorization and crash tests that money and stock require, the traps the first version fell into, and the local `make ci` gate.
---

# Writing tests in PolluxKart

**Status: DRAFT (2026-09-13).**
Written before any application code exists, so every path and command below is the approved plan, not built code.
When the repository disagrees with this skill, the repository wins; fix this skill in the same pull request.

Why each kind of test is required: `docs/platform/testing.md`.
Per-issue test plans: `docs/design/test/issue-<N>-<slug>.md`.
Money, tax and order rules the tests check: the `polluxkart-commerce` skill.

## Words used below

- **Unit test:** checks one piece of logic with no database, no network and no Spring context.
- **Integration test:** runs the real Spring Boot application against a real PostgreSQL database.
- **Testcontainers:** a Java library that starts a throwaway Docker container (here PostgreSQL 18) for a test run, so Docker must be running.
- **End-to-end (E2E) test:** a real browser drives the whole local stack, the way a shopper or admin would.
- **Contract test:** checks that two things which must agree still agree, such as the committed API description and the code.
- **Fixture:** the data a test prepares before it runs.
- **Flaky test:** a test that sometimes passes and sometimes fails with no code change.
- **IDOR (Insecure Direct Object Reference):** changing an id in a request shows or changes someone else's data.
- **Idempotent:** safe to repeat; doing it twice has the same effect as doing it once.
- **Paise:** one hundredth of a rupee; all money is a whole number of paise.

## Tests belong to the ticket (owner rule, 2026-09-13)

A ticket owns its test plan, its test implementation and a verified test run (`polluxkart-workflow`).
The tests ship in the same implementation pull request as the feature, and `make pr-check` fails a pull request that changes backend or frontend code without tests.
The verified test run is `make ci` passing on the laptop and `make ci-heavy` on GitHub, both pasted in that pull request.
**Heavy tests never run on the laptop** (owner decision, 2026-12-25): that is the whole test suite of the backend, and the browser tests of the whole shop. Nothing on GitHub starts by itself.

## The six rules

1. **A test must prove the expected thing happens**, not that code ran without crashing.
   Assert the order row exists with the right total in paise, not only that the endpoint returned 201.
2. **Every failing test needs a passing partner** that proves the failure is real and not a broken fixture.
   "50 buyers oversell 5 units" is paired with "one buyer buys 1 unit", so a failure points at the race, not at checkout itself.
3. **Never skip.**
   A skipped test reads as a passing test in CI (see "Skips" below).
4. **A test that proves a bug is a success.**
   Keep it; never delete, disable or weaken it to get green.
   This repository has no list of tolerated failures (2026-09-13), and a red test cannot merge, so the test and its fix travel in one pull request.
   The pull request shows the test failing before the fix and passing after, with the output pasted in.
   If the fix cannot happen now, file an issue containing the test and its failing output.
5. **Never test a mechanism that does not exist.**
   Assert behaviour that is wrong, never machinery that is absent.
   "Reset for an unknown email returns a different response than for a known one" is a useful failing test.
   "The reset token expires after 30 minutes", written before tokens exist, fails for a reason nobody can act on.
6. **A comment claiming a guard is not a guard.**
   If a comment, document or skill says a rule is enforced, open the test that enforces it.
   The first version's admin users query removed a field called `password` while the stored field was `password_hash`, so hashes leaked while the code looked safe (`docs/legacy/audit-2026-09.md`, section 1.5).
   **Write the guard in the same change as the sentence, never after.**

## Where each kind of test lives (planned)

| Testing | Location | Tools | Needs Docker |
|---|---|---|---|
| Pure logic: tax, rounding, discount split, state transitions, financial year, signatures | `api/<service>/src/test/java/...` | JUnit 5, AssertJ | no |
| Queries, constraints, controllers, authorization, concurrency, webhooks | `api/app/src/test/java/com/polluxkart/<service>/...` | `@IntegrationTest`: the whole program and Testcontainers PostgreSQL 18 | yes |
| Whole-app guards: migrations from empty, admin sweep, module boundaries, API round trip, spec drift | `api/app/src/test/java/...` | Spring Boot test, Spring Modulith, ArchUnit | yes |
| Components, hooks, API error mapping | `web/src/**/*.test.ts(x)`, next to the code | Vitest, Testing Library, `standInApi()` | no |
| Shopper and admin journeys, accessibility, performance budgets | `web/e2e/` | Playwright, axe, Lighthouse | yes |

Tests that need the database live in `app`, because only `app` can start the whole program the way a server does.
They are ordinary `*Test.java` classes and run in `./mvnw -B verify` with the rest, on GitHub. Mark the class `@IntegrationTest`.

## Backend unit tests

- **Time comes from an injected `java.time.Clock`.**
  Production code never calls `Instant.now()` or `LocalDate.now()` without it, and tests pass `Clock.fixed(...)`.
- **Test the boundaries that cost money.**
  31 March 23:59:59 IST against 1 April 00:00 IST decides which financial year an invoice number belongs to.
  18:30 UTC is already the next day in India.
- **Tables, not one example:** use `@ParameterizedTest` for tax, with price, GST rate in basis points and same-state flag in, taxable value, CGST, SGST and IGST in paise out.
- **Money assertions are exact:** compare `long` paise with `isEqualTo`, never with a tolerance, never as `double`.
- **Every state transition, legal and illegal:** generate every pair from the order status enum, so adding a status fails the test until someone classifies each new pair.
- **Never wait out a real duration:** advance the clock instead of sleeping.

## Integration tests with Testcontainers

- `TestDatabase` starts one PostgreSQL for the whole run. Migrations run as `pk_migrator` and the app connects as `pk_app`, exactly as in production, so a missing database grant fails here and not on launch day.
- **A test that asserts absence, or an exact count across a whole table, owns its database** (`TestDatabase.createEmpty()`).
  On a shared database the answer depends on which tests ran first.
  A count filtered to rows the test itself created is fine on the shared one.
- **Controller tests send a real HTTP request** through the full filter chain (session cookie, CSRF token, rate limit). `Browser` in the tests of `api/app` does that: it keeps the session cookie and sends the CSRF token.
  They assert the exact status and the exact Problem Details `code`, the stable error code in our standard JSON error body, and never the message text.
- A test of one service lives in a package with that service's name, so it can build the service's private parts itself, with a `MovableClock` and a stand-in for a vendor. `EmailOutboxTest` shows how.
- A test of identity extends `IdentityIntegrationTest`. All of them share one start of the program, with a clock, an inbox, and helpers to sign in. Where an email follows from an event, call `awaitListeners()` before you look into the inbox.
- **Query counts are exact:** count the SQL statements a listing runs, so a loop running one query per product (the "N+1" problem) fails the build. `Statements` in the tests of `api/app` counts them, and `ProductListsTest` shows how (#109).

### Migrations from empty

Create a brand-new database, run every Flyway migration in order, and start the app with Hibernate set to `validate`.
`AuditLogTest` asserts that `pk_app` cannot change, delete or empty `audit_log`.
Anything production needs after a deploy must be created by a migration, not by a test fixture.

### Admin authorization sweep

Built in `WhoMayCallWhatTest` (#100). It reads every route from Spring's route registry, and calls each one as a stranger, a shopper, an admin without the code and an admin with it.
A new admin route is covered by itself, because it begins with `/api/v1/admin/`. Any other new route fails the build until you put it into one of the lists there.
The list for whoever is signed in is for their own account only. If an admin should do it, the route is in the wrong place.
It asserts that it found admin routes and one that it knows, so a broken enumeration cannot pass by testing nothing.

### IDOR tests

Create customers A and B.
B asks for A's order, invoice PDF, address, payment retry, cancellation and review, using A's real ids.
Assert the documented refusal (planned: 404, the same answer as a missing resource, per `polluxkart-error-handling`) and that the body contains none of A's data.
For writes, read A's row back and assert it is unchanged.

### Concurrency

- **50 threads buy the last 5 units and exactly 5 orders exist.**
  The other 45 get the out-of-stock code, and `on_hand - reserved` never goes below zero.
- **Coupon limits:** more redeemers than the limit allows produce exactly the limit in `coupon_redemptions`.
- **Invoice numbers:** concurrent shipments produce contiguous numbers with no gaps and no duplicates, including when one issuing transaction rolls back.
- **Double submit:** two requests with the same `Idempotency-Key` return the same order number and create one order.
- **Stock adjustment against reservation** never breaks the CHECK constraints.

How to make a race test real:

- Hold every thread on a `CountDownLatch` and release them together; otherwise they run one after another and prove nothing.
- Run several rounds with fresh stock and assert the invariant in every round, because one burst is a coin toss.
- Assert both outcomes happened at least once (some succeeded, some were refused), so "nothing happened" never reads as "the limit held".

### Payment webhooks

- Razorpay's documented signature examples pass, and the same body with one byte changed fails.
- The signature is checked over the raw request bytes, so a re-serialized copy of the same JSON must fail.
- **10 concurrent replays of one event produce exactly 1 status transition and 1 email** in `email_outbox`, across several rounds.
- **Out of order:** deliver the webhook before the browser's verify call, then after it, and assert both orderings end in identical rows.
- An amount or currency that differs from `orders.total` is flagged, never confirmed.
- A capture arriving after the reservation expired re-reserves stock or triggers an automatic refund, which the Razorpay stub records.
- A missing webhook secret stops the application context from starting.

### A crash between cross-service steps leaks nothing

Placing an order crosses services: inventory reserves (its own commit), the order saves, a failure releases the reservation, and an expiry job is the safety net.
For every such step, **make the step succeed and the very next step fail**, using a test double of the next service's `api` interface, never a flag in production code.
Then assert four things:

1. `reserved` is back to its earlier value, and no order row or outbox email is left behind.
2. The shopper gets a clean Problem Details error, not a 500 with a stack trace.
3. If the release also fails, advancing the clock past expiry and running the job frees the stock, after checking the Razorpay stub for a late payment.
4. Retrying with the same idempotency key creates one order and one reservation, not two.

## Contract tests

- The committed `api/openapi/openapi.json` equals the spec generated from the running code.
- The generated TypeScript types in `web/src/lib/api/` match that spec.
- `oasdiff`, a tool that compares two API specs, reports breaking changes in `make ci` (`tools/checks/api_changes.py`). It does not refuse them.
- **Every method on every service `api` interface round-trips through serialization.**
  `ServiceContractsTest` finds the methods by itself, builds the samples from the types, and compares what comes back, so a new call cannot slip past.
  A record whose own rules refuse the automatic sample fails the build until you write one in `ContractSamples`.
- Generated files are never edited by hand: change the code, then write them again (`api/README.md`, "The API's description").

## Frontend tests (Vitest, Testing Library, `standInApi()`)

`standInApi()` in `web/src/test/api.ts` answers the calls of one test, so components run unchanged.
Its answers have the types of the real API: a missing or invented field fails `pnpm typecheck`. A call without an answer makes the test fail.

- **Fixtures are typed from the generated schema**, for example `satisfies components["schemas"]["ProductDetail"]` (the name is illustrative), so an API change stops the fixture compiling.
- **Mock data never lives in app code.**
  The first version's homepage ran on `data/products.js`, full of products that did not exist (audit section 4).
  Fixtures live in test files only.
- **Every list has four states and each gets a test:** loading skeleton, empty, no matches, and error showing the request id.
- **Errors are asserted by Problem Details code**, for example a 409 `price_changed` shows the fresh quote.
- **Filter state lives in the URL:** render with search parameters and assert the filters come back.
- Find elements by role and label, the way a screen reader does, not by CSS class.

## End-to-end tests (Playwright)

- They run against the stack in `infra/compose/`: Caddy, api, web, PostgreSQL, Mailpit (a fake inbox) and a stand-in for Google today. Pictures are in a folder that Caddy shows, in place of S3. A Razorpay stub joins with its feature.
- `infra/compose/test_stack.py` tests the stack itself: closed addresses, passwords, and what a visitor may claim. A new rule of the front door gets its test there.
- Every test runs as an Android phone and a laptop in Chromium, and as an iPhone in WebKit, the engine of Safari. `web/playwright.config.ts` says so, and no test has to.
- **Import `test` from `web/e2e/shop.ts`, never from Playwright.** It looks at the page when the test ends: axe, targets below 44 pixels (of a box to tick, the label counts), a page that is too wide, and every error in the browser, also what the Content Security Policy stopped.
  It sees the last page only. A test that goes through several calls `look()` on each of them.
  It waits until the page has loaded and its transitions have ended, so a test needs no wait of its own before it.
- An error that belongs to the test, such as the 404 of a missing page, is named with `test.use({ expectedErrors: [...] })`.
- A page that shoppers find through a search engine joins the list in `web/e2e/speed.spec.ts`.
- **A flaky test is a bug in the test or the app.**
  Find the cause and fix it; never add retries, `waitForTimeout` or a longer timeout to hide it.
  `retries: 1` in `web/playwright.config.ts` is not that: `web/e2e/second-try.ts` lets the second try run only when Chrome dropped a request with `net::ERR_NETWORK_CHANGED`, because the computer's network changed (#370). Every other failure fails at once.
  Take `test` from `web/e2e/shop.ts`, or from `web/e2e/second-try.ts` in a test without a page, and a Chrome that a test starts itself passes on what it dropped, as `speed.spec.ts` does. `web/tests/second-try.test.ts` refuses anything else.
- Use assertions that wait for a condition (`await expect(locator).toBeVisible()`), never fixed sleeps.
- **axe, an automated accessibility checker, must find nothing at all,** whatever it calls the impact. No faint colour pair is let through since the owner answered all five (2026-12-23 and 2026-12-29, #48 and #407), and `REFUSED` in `web/tests/colours.ts` names them. Only the teal half of the shop's name in the logo passes, because a logo is exempt.
- Required journeys: cash on delivery checkout, stubbed Razorpay payment, keyboard-only checkout, guest cart merge on login, admin ships an order, invoice download, password reset read from Mailpit, Google sign-in through the mock.
- Each test creates its own user and data through the app, and nothing depends on data another test left behind.
- `make up` gives each worktree its own name and ports, so two agents' stacks never share containers or databases. Read the address that it prints.

### Lighthouse budgets (mobile)

Performance at least 90, SEO 100, LCP (Largest Contentful Paint: when the biggest element appears) at most 2.5 s, CLS (Cumulative Layout Shift: how much the page jumps while loading) at most 0.1, TBT (Total Blocking Time: how long the page does not react) at most 200 ms, storefront first-load JavaScript at most 180 KB gzip.
A missed budget is a failing test.
Raising a budget is an owner decision, dated in `docs/platform/decisions.md`.

## The reachability check

A function that writes correctly but that nothing calls passes every unit test, because the test is its only caller.
**For every new database write, name the real request that causes it, send that request in a test, then read the table back.**

## Skips, and the other traps the first version fell into

**A test that skips itself when data is missing is a failing test.**
The first version's suite skipped every admin test when the admin login failed (`legacy/backend/tests/conftest.py`), so the most important checks silently never ran.
If a test cannot run, it must fail loudly; restructure it so it always can.

Banned: `@Disabled`, JUnit `Assumptions`, `@EnabledIf...` and `@DisabledIf...` conditions, `@Testcontainers(disabledWithoutDocker = true)`, `it.skip`, `test.skipIf`, `describe.skip`, `test.fixme`, `it.todo`, and `.only` (which silently skips everything else).
`pnpm lint` refuses them in the website's tests (#75).
Nothing checks the backend's yet, so run this before every pull request and expect no output:

```
grep -rnE '@Disabled|@(En|Dis)abledIf|Assumptions\.|assume(True|False|That)\(|disabledWithoutDocker' api
```

The other traps:

- **Tests that need a running server and seeded data**, as in the first version: every test prepares its own state from nothing.
- **Substring search on a JSON body:** decode it and assert on the field you mean.
- **A fixture supplying what production does not.**
  If a fixture inserts the invoice sequence row, the suite is green while the first real invoice fails.
  Ask what each fixture quietly provides.
- **Failure messages that say only `expected 5 but was 6`.**
  Say what it costs: "6 orders for 5 units: one shopper paid for a phone we cannot ship."

## A bug fix starts with a failing end-to-end reproduction

1. Reproduce it the way the shopper or admin hit it: a Playwright test on the compose stack, or at least a real HTTP request through the full application.
2. Run it and watch it fail for the reported reason, then paste that output in the pull request.
3. Add a narrower unit or integration test if it helps locate the fault.
4. Fix the code so both tests pass without changing any other test's assertions.

## Running the checks

```
make doctor      # are the tools here that the checks need?
make ci          # every light check, on the laptop
make ci-heavy    # the heavy ones on GitHub, for the pushed commit: ci-api and ci-e2e
make ci-docs     # docs checks only (the docs workflow)
make ci-tooling  # tooling checks only (the tooling-tests workflow)
make up          # the whole shop in containers; make down stops it
make ci-api      # on GitHub only. The backend: ./mvnw -B verify, and known holes in its libraries
make ci-e2e      # on GitHub only. The whole shop in containers, used in real browsers
make ci-web      # the website: ESLint, Prettier, types, tests on the built website, sizes, vulnerabilities
```

While you write a test of the backend, run its class alone: `./mvnw -B test -pl app -am -Dtest=<class> -Dsurefire.failIfNoSpecifiedTests=false` in `api/`.
While you write a browser test, run it against your own shop: `POLLUXKART_SHOP=<the address for Safari that make up prints> POLLUXKART_MAIL=<the address of its emails> pnpm e2e` in `web/`, after `pnpm browsers` once.
The tests need the address with HTTPS, because Safari keeps our cookies only there. `web/e2e/inbox.ts` reads the emails; give each test an address from `newAddress()`.
A test about something else than accounts calls `becomeShopper(page)` from `web/e2e/shopper.ts`, which registers and signs in without the pages.
Install browsers only that way. Playwright's own command also deletes the browsers of other projects on the computer.

The `.githooks/pre-push` hook runs `make ci` when the branch has an open pull request.
It refuses a dirty folder so the checks match what is pushed, and it refuses a direct push to `development` or `main`.
`SKIP_LOCAL_CI=1 git push` skips `make ci` for emergencies; use it deliberately, never by habit, and say so in the pull request.
**If you see a lint error, a failing test or a flaky test your change did not cause, fix it anyway**, or file an issue with the output if the fix is large.

## What a test plan contains

Each `docs/design/test/issue-<N>-<slug>.md` lists every flow and its happy path.
It lists every documented rejection with the exact status and Problem Details code.
It says what the user gets when each dependency (database, Razorpay, SES, S3) fails.
It names the reachability check for each new write.
It says what is deliberately not covered, and why.
A plan with only happy paths is not finished.

## Checklist before you open a pull request

- [ ] `make ci` passed on the laptop in this branch's own worktree, and `make ci-heavy` on GitHub.
- [ ] No skipped, disabled, `.only` or self-skipping test (`pnpm lint` passes, and the search above prints nothing).
- [ ] Every assertion checks the thing that matters: decoded fields, exact paise, exact Problem Details code.
- [ ] Every failing-then-fixed test has a passing partner, and the pull request shows it red before the fix.
- [ ] Time comes from an injected `Clock`, and no test sleeps.
- [ ] Absence and whole-table count tests own their database.
- [ ] Race tests use a start gate, run several rounds, and assert both outcomes happened.
- [ ] New admin routes are covered by the sweep, and new owned resources have an IDOR test.
- [ ] Every new write has a reachability test that reads the table back.
- [ ] Cross-service steps have a "this step succeeds, the next fails" test.
- [ ] OpenAPI spec and TypeScript types are regenerated, not hand-edited, and records with their own rules have a sample in `ContractSamples`.
- [ ] Frontend fixtures are typed from the generated schema, app code has no mock data, and all four list states are tested.
- [ ] A browser test covers each new page, imports `test` from `web/e2e/shop.ts`, and calls `look()` on every page on its way.
- [ ] Unrelated lint errors, failures or flakes you saw are fixed or filed.
- [ ] The test plan in `docs/design/test/` exists and is linked from that folder's README.
