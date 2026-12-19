# Test plan: E04-08 What the website's checks refuse

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #76 (E04-08).
Design: [../low-level/issue-76-frontend-checks-and-bundle-budget.md](../low-level/issue-76-frontend-checks-and-bundle-budget.md)

## How these run

T1 runs with `make ci-web`, T2 with `make ci-tooling`. T3 was tried once by hand, because it needs a fault that must not stay.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Ten samples of risky code, among them a clickable `<div>`, `any` and a forgotten `await` | Each is refused by the rule that is meant for it |
| T1.2 | Every page except admin | At most 180 KB of compressed scripts |
| T1.3 | The committed code | Passes all five checks |
| T2.1 | `make ci-web` with one failing check | Fails, names that check, and still runs the others, all inside `web/` |
| T2.2 | `make ci` | Runs the website's checks after the others |
| T2.3 | `make doctor` without pnpm, or with version 9 | Fails and says how to install it. On GitHub it does not matter |
| T2.4 | The branch rules demand the `web` workflow | Refused, because it never runs on a pull request |
| T3.1 | A page with 60 KB of extra scripts | The test names the page and its 204 KB |
| T3.2 | Next.js 15.0.0 in an empty project | `pnpm audit` finds 48 holes and fails |
| T3.3 | An exception for one of them | 47 are left |

Refused since earlier tickets: a colour outside the theme (#49), and types of the API that are behind its description (#70).

## Not covered

- Speed, and accessibility in a real browser: E05-06 (#82).
- The workflow on GitHub has not run yet, because GitHub Actions does not start at the moment.
