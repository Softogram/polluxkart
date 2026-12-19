# Test plan: E04-07 How the website is tested

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #75 (E04-07).
Design: [../low-level/issue-75-website-tests.md](../low-level/issue-75-website-tests.md)

## How these run

`pnpm test`, `pnpm lint` and `pnpm typecheck` in `web/`. No API and no Docker is needed.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A prepared answer, a refusal, and a refusal of a form | Arrive the way the real ones do |
| T1.2 | An answer with a missing field, an invented field, or an unknown address or code | Fails the type check |
| T1.3 | A call that the test did not expect, and that the code survives | The test fails all the same |
| T1.4 | One loader asks once for each thing, another asks once | The number of calls shows the difference between 2 and 20 things |
| T2.1 | Seven ways to skip tests | Refused by `pnpm lint` |
| T2.2 | Made-up data of tests, used in a page | Refused by `pnpm lint` |
| T2.3 | A normal test | Passes `pnpm lint` |
