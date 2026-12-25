# Test plan: E00-19 The heavy tests run on GitHub Actions

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25).**
Ticket: #385 (E00-19).
Design: [../low-level/issue-385-heavy-tests-on-github.md](../low-level/issue-385-heavy-tests-on-github.md)

## How these run

L, H, P and W run with `make ci-tooling` and never ask GitHub: a stand-in answers.
G is tried on GitHub itself.

| Id | Case | Expected |
|---|---|---|
| L1 | `make ci` in a copy of the repository | The 22 light checks, and the backend's build is never asked |
| L2 | The checks without a group | Documents, tooling and website only; exactly three are left out |
| H1 | `make ci-heavy` for a pushed commit | Starts both, waits, and says that both passed |
| H2 | One of the two fails | Exit code 1, the name of the one, and the command that shows why |
| H3 | One passed before, one still runs, for the same files | Nothing is started again |
| H4 | One failed before, or ran for other files | It is started again |
| H5 | Changes without a commit, a commit that is not on GitHub, no branch | Refused, and nothing starts |
| H6 | GitHub does not answer for a while, and for ever | Waited out, and then no pass |
| H7 | A run for other files, or a workflow that GitHub refuses to start | No pass |
| P1 | A pull request without a run, for each of the two | `make pr-check` fails and names it |
| P2 | A run for other files, a failed, stopped or unfinished one | Fails |
| P3 | A failed run after one that passed, and the other way round | The newest for these files decides |
| P4 | Only Markdown changed | Passes, and GitHub is not asked for runs |
| P5 | Dependabot, and a release into `main` | Need both like everybody |
| P6 | Another rule is broken too | Both are said |
| W1 | The files of `api` and `e2e` | Start by hand only |
| W2 | Rule one and the rule about heavy tests in `CLAUDE.md` | Say what the owner decided |
| W3 | The installer of tools on an ARM machine | Fetches the ARM build with its own checksum, and refuses a tool that has none before any download |
| G1 | `make ci-heavy` for this ticket's own branch | Both pass on GitHub |

## What is deliberately not covered

- Which workflows are switched on at GitHub. That is a setting there. It was looked at by hand on 2026-12-25: only `api` and `e2e`.
- How long a run takes. Both have a limit, after which GitHub stops them.
