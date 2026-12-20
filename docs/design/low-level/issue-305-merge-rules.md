# E00-15 Merge finished work without the approval label

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `tools/`, `.github/` and the documents.**
Ticket: #305 (E00-15), part of epic #10.
Test plan: [../test/issue-305-merge-rules.md](../test/issue-305-merge-rules.md)

## Why

On 2026-12-20 the owner decided three things ([decisions.md](../../platform/decisions.md), "Finished work is merged without a label", "Checks run on the laptop only" and "`main` is protected on GitHub").
The repository still said the opposite in about thirty places, so every new session read a contradiction.

## The change

| Part | Before | Now |
|---|---|---|
| Merging into `development` | GitHub asked for the check `approval-gate`, which asked for the owner's label | Nothing is asked on GitHub. `make ci`, then `make pr-check`, on the laptop |
| `tools/approval_gate/gate.py` | Ran on GitHub, read the history of labels | `tools/pull_requests/check.py`, started with `make pr-check PR=<number>`. It reads no labels |
| `.github/rulesets/development.json` | One required check, branch must be up to date | No required check. `validate` refuses one |
| `.github/rulesets/main.json` | One required check, and not switched on | No required check, and switched on |
| `approval-gate.yml`, `approval-label-guard.yml` | Ran for each pull request, and for each label | Deleted |
| `codeql.yml`, `rulesets-drift.yml` | Weekly, and nightly | At release and by hand |

`board-sync.yml` has not changed, because it checks nothing.
The hook that stops agents from applying the label has not changed either, and the label still exists, because the board has a column for it.

### What `make pr-check` keeps from the gate

One open ticket for each implementation pull request, documents only in a planning one, tests together with code, and only `development` into `main`.
The rules about labels are gone.
It uses the login of `gh`, the GitHub command line tool, instead of a token from GitHub Actions.

It does not run inside `make ci`, because a pull request does not exist yet when `make ci` runs for the first time.

### The rules of the branches

Neither branch may require a check: GitHub would wait for ever for one that nothing reports, and no release could be merged.
So `validate`, which is part of `make ci`, refuses every ruleset that does, and the code that compared required checks is gone.
`apply` now runs `validate` first, so a file that breaks a rule never reaches GitHub.

The owner's session wrote the rules of `main` to GitHub on 2026-12-20, before this pull request. The file now says the same.
GitHub leaves one setting out of its answer while it has its default. The comparison used to call it "not visible", and now reads it as the default.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| GitHub cannot be reached, or `gh` is missing or signed out | `make pr-check` fails. No answer is never a pass |
| The pull request was already merged | Its ticket is closed, so the check fails. It is meant for before the merge |
| A pull request description written in the browser | Its lines end in two characters instead of one. The check reads both |
| More than 100 files | Every page of the list is read |
| `development` moved after `make ci` | GitHub does not refuse the branch any more. Whoever merges brings `development` in and runs `make ci` again |
| Somebody gives a workflow a trigger for pull requests or a timetable | A test in `make ci` fails and names the workflow |

## What is deliberately not covered

- **A lock against a release from another branch than `development`.** Only the deleted check refused that on GitHub. `make pr-check` refuses it on the laptop, and only the owner can merge into `main`.
- **A lock against merging without `make ci`.** GitHub cannot see what ran on a laptop. The process document says so.
- **The nightly checks against staging,** which are planned for ticket E18-08. They need a place to run that is not a timetable on GitHub.
- **Who looks at CodeQL's findings between releases.** New rules of CodeQL reach old code only at the next release.
