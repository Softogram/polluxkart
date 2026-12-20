# E00-16 The repository says that GitHub Actions is off

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20).**
Ticket: #309 (E00-16).
Test plan: [../test/issue-309-actions-off.md](../test/issue-309-actions-off.md)

## The problem

GitHub Actions (GitHub's machines that run checks) is switched off for this repository.
The texts in force still said that `board-sync` runs and that checks run on GitHub at a release.
A later session would read a contradiction.

## What changes

- A dated owner decision in [decisions.md](../../platform/decisions.md), with marks on the two older entries.
- `board-sync.yml` starts by hand only, like the others that cannot start by themselves.
- The test of triggers has no exception any more.
- Every text in force says that nothing runs on GitHub Actions.

## What stays

- The workflow files, so that the owner can switch them on again.
- `.github/dependabot.yml`, although its updates may have stopped.
- Old dated decisions and finished designs, which are history.

## What is now missing

- Cards on the project board do not move by themselves.
- CodeQL, the code scanner, does not run.
- The secret scan and the comparison of the branch rules run on the laptop only.

A replacement for any of these is the owner's choice.
The planned deploy through GitHub Actions cannot work as written, and the owner is asked before it is built.
