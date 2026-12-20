# Test plan: E00-16 The repository says that GitHub Actions is off

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #309 (E00-16).
Design: [../low-level/issue-309-actions-off.md](../low-level/issue-309-actions-off.md)

## How these run

T1 to T3 run with `make ci-tooling` and never ask GitHub.

| Id | Case | Expected |
|---|---|---|
| T1 | Every workflow file, without exception | Starts only on a push to `main` and by hand |
| T2 | `board-sync.yml` | Starts by hand only |
| T3 | Rule one in `CLAUDE.md` | Says that nothing runs on GitHub Actions |

## What is deliberately not covered

- Whether GitHub Actions is still switched off. That is a setting on GitHub, and no workflow was started to try this change.
