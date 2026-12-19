# Test plan: E05-05 The backend and the whole shop in `make ci`

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #81 (E05-05).
Design: [../low-level/issue-81-ci-api-and-web.md](../low-level/issue-81-ci-api-and-web.md)

## How these run

T1 runs with `make ci-tooling`. T2 was tried by hand.

| Id | Case | Expected |
|---|---|---|
| T1.1 | `make ci` | Runs all 21 checks, in order |
| T1.2 | `make ci-api` when the scanner cannot look | Fails and names that check. The tests ran before it |
| T1.3 | `make ci-e2e` | Runs the test of the whole shop only |
| T1.4 | A hole of 7.0 and more, or one not judged yet | Fails, and names the library and the hole |
| T1.5 | A hole below 7.0 | Is named, and passes |
| T1.6 | No list of libraries | Fails |
| T1.7 | Java 21, or Docker that is not running | `make doctor` fails. On GitHub it does not matter |
| T1.8 | A group of checks without a workflow, or a branch rule that demands one of these workflows | Refused |
| T2.1 | The scanner's names against Maven's own | All 124 are the same |
| T2.2 | An old version of Tomcat in the list | 43 holes are found, and the check fails |

## Not covered

- The workflows have not run on GitHub yet, because GitHub Actions does not start at the moment.
