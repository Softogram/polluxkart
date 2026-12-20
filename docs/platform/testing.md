# Testing

Parent: [platform/](README.md) | Index: [docs/](../README.md)

**Status: PROPOSED (2026-09-13).** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it.
The bar a pull request has to clear, and the kinds of test that prove it.

## The rules

1. **`make ci` passes locally before a pull request is opened.** Checks run on the laptop only (owner decision, 2026-12-20). GitHub runs the same ones at a release (a push to `main`) and when a person starts a workflow by hand, never for a pull request and never on a timetable.
2. **A bug fix starts with a failing end-to-end reproduction**, as close as possible to what a shopper or admin actually does. Then the fix makes it pass.
3. **Flaky tests get fixed, not retried.** End-to-end tests run with zero retries in CI, and traces are kept for every failure.
4. **A test that skips itself when its data is missing is a failing test.** The first version's suite passed while testing nothing.
5. **Every new database write has a reachability check:** a real request that causes it, and a test that reads the table back.
6. **Lint failures, test failures and flakiness are fixed even when unrelated to the change at hand.**

## The kinds of test

| Kind | What it proves | Tools | Lives in (planned) |
|---|---|---|---|
| Unit | Pure logic: tax maths, discount allocation, state transitions, financial-year dates, signatures | JUnit 5, AssertJ, injected `Clock` | `api/<service>/src/test/java` |
| Integration | Repositories, controllers and migrations against a real database | Testcontainers PostgreSQL 18 | `api/<service>/src/test/java` |
| Boundary | No service reaches into another's internals; entities never leave a service | Spring Modulith verify, ArchUnit | `api/app/src/test/java` |
| Contract | Every service interface call survives serialization; committed OpenAPI equals generated; frontend types are current; no breaking API change unnoticed | Round-trip test, spec drift test, `oasdiff` | `api/app`, `web/` |
| Authorization | Every admin endpoint refuses customers; no user reads another user's order, invoice or address | `WhoMayCallWhatTest` calls every address as every kind of visitor (#100), IDOR tests | `api/app/src/test/java` |
| Concurrency | 50 buyers for the last 5 units produce exactly 5 orders; coupon limits hold; invoice numbers have no gaps | Parallel threads against Testcontainers | per service |
| Failure injection | A crash between reserving stock and saving an order leaks nothing; late payment capture after expiry is handled | Injected faults | `api/order`, `api/payment` |
| Webhook | Replaying one event 10 times gives one transition and one email; out-of-order events converge; amount mismatch is flagged | Razorpay documented signature examples | `api/payment` |
| Frontend component | Money formatting, URL filter state, error-code mapping, the four list states | Vitest, Testing Library, and a stand-in for the API with the types of its description | `web/src/**/*.test.tsx` |
| End-to-end | The golden paths on the full stack at phone and desktop sizes | Playwright on Docker Compose with vendor stubs | `web/e2e/` |
| Accessibility | Nothing that axe finds on any page a test opens; targets of 44 by 44 pixels; keyboard-only checkout | axe in Playwright | `web/e2e/` |
| Performance | Budgets below | Lighthouse, first-load JavaScript size check | `web/`, `web/e2e/` |
| Staging nightly | Real Razorpay test mode, SES simulator, security baseline scan, load test | Playwright, OWASP ZAP, k6 | Decided with E18-08 |

## Golden paths covered end to end

- Browse, add to cart as a guest, sign in, carts merge, check out with cash on delivery, confirmation page, order email.
- Pay with Razorpay (stub in CI, test mode nightly on staging), retry after a dismissed payment.
- Admin packs and ships an order; the shopper's email has a working tracking link; the invoice downloads.
- Register, verify by the emailed link, reset password, old session stops working.
- Sign in with Google through a mock provider.

## Performance budgets (mobile, Lighthouse)

- Home, category and product pages: Performance at least 90, SEO 100.
- Largest Contentful Paint at most 2.5 seconds, Cumulative Layout Shift at most 0.1, Total Blocking Time at most 200 ms.
- Storefront first-load JavaScript at most 180 KB compressed, checked by `make ci-web` since E04-08. React and Next.js alone take about 130 KB of it.
- API: p95 (the time 95% of requests finish within) under 500 ms for browse and checkout in the nightly load test.

## What `make ci` runs (today)

- `docslint-tests` and `docslint` (`make ci-docs`, the `docs` workflow at release).
- `pull-request-tests`, `agent-hook-tests`, `board-tests`, `checks-tests` and `actionlint` (`make ci-tooling`, the `tooling-tests` workflow at release).
- `web-install`, `web-lint`, `web-types`, `web-tests` and `web-vulnerabilities` (`make ci-web`, the `web` workflow at release).
- `api-tests` and `api-vulnerabilities` (`make ci-api`, the `api` workflow at release).
- `shop-tests` (`make ci-e2e`, the `e2e` workflow at release), which starts the whole shop as in [infra/compose](../../infra/compose/README.md), and uses it in real browsers: an Android phone, an iPhone and a laptop.

Docker must be running for the last three.

## Today (2026-12-20)

`make doctor` checks the tools this machine has.
`make ci` runs every check a pull request must pass.
`make pr-check PR=<number>` then looks at the pull request itself before it is merged: its ticket, its tests and its branch.
The `docs` workflow runs `make ci-docs`.
The `tooling-tests` workflow installs the pinned actionlint and ShellCheck, runs `make doctor`, then `make ci-tooling`.
The `web` workflow installs pnpm, then runs `make ci-web`.
The `api` workflow installs Java and the pinned osv-scanner, then runs `make ci-api`.
The `e2e` workflow runs `make ci-e2e`, and keeps the steps of a failed browser test for 14 days.
Those workflows run on a push to `main` and when a person starts them by hand.
So do `codeql` and `rulesets-drift`, which are not part of `make ci`.
`tools/checks/test_workflow_triggers.py` fails when a workflow gets any other trigger.
The nightly checks against staging in the table above need a decision of their own (E18-08), because nothing runs on GitHub on a timetable.

## See also (do not follow recursively)

- [../design/test/README.md](../design/test/README.md) - per-issue test plans
- [security.md](security.md) - the security rules these tests prove
