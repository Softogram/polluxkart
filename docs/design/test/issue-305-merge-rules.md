# Test plan: E00-15 Merge finished work without the approval label

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #305 (E00-15).
Design: [../low-level/issue-305-merge-rules.md](../low-level/issue-305-merge-rules.md)

## How these run

T1 to T9 run with `make ci-tooling` and never ask GitHub.
L1 to L4 were run by hand against GitHub, and only read.

| Id | Case | Expected |
|---|---|---|
| T1 | A pull request whose ticket never had a label, or has any stage label | Passes |
| T2 | No ticket line, two kinds of line, a closed or missing ticket, two tickets, closing another ticket | Fails, and says why |
| T3 | Backend or website code without a test | Fails. With a test it passes |
| T4 | Into `main` from a feature branch, a fork, a deleted fork or Dependabot | Fails. From `development` it passes |
| T5 | GitHub does not answer, answers nonsense, or `gh` is missing | Fails |
| T6 | The file of `development` or `main` with a required check | `validate` fails, and `apply` writes nothing |
| T7 | GitHub has a check or lacks a rule that the files do not say, for either branch | The comparison names it |
| T8 | Each workflow except `board-sync` | Starts only on a push to `main` and by hand. Nine other triggers are each caught |
| T9 | Rule one in `CLAUDE.md` | Says what the owner decided |
| L1 | `make rulesets-check` | No difference in the three rulesets. It still names two settings of the secret scan, as before this ticket |
| L2 | `make pr-check` for an open planning pull request and an open one by Dependabot | Both pass |
| L3 | `make pr-check` for a merged pull request | Fails, because its ticket is closed |
| L4 | `make pr-check` for a number that does not exist | Fails |

## Seen failing

Fourteen mistakes were put into the code and the workflows, one at a time, and each made at least one test fail. Among them:

- a closed ticket passes, or a label is asked for again;
- backend code without a test passes;
- a feature branch or a fork may go into `main`;
- no answer from GitHub counts as a pass;
- only the first 100 files are read;
- a branch may require a check, or a file that breaks a rule is written to GitHub;
- CodeQL has its timetable again, or the docs workflow runs for each pull request.

## What is deliberately not covered

- The workflows at a release, and the rules of `main` against a real pull request. Both happen only when the owner releases.
