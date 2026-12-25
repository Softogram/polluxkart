<!--
Finished work is merged once `make ci` has passed on the laptop and `make ci-heavy` on GitHub (owner decision, 2026-12-25).
Rules: docs/platform/development-process.md. `make pr-check PR=<number>` checks them.

Keep exactly ONE of the two ticket lines below, on its own line:
- Plans #N       for a planning pull request: Markdown documents only, and no closing keywords.
- Implements #N  for an implementation pull request: the feature and its tests ship
                 together. Add "Closes #N" for the same ticket.
-->

Plans #N
Implements #N
Closes #N

## What changed

<!-- Two or three plain sentences. Explain any technical term. -->

## Why

<!-- The problem this solves, and the decisions it follows (link docs/platform/decisions.md entries). -->

## Verified test run (implementation pull requests)

<!-- Paste the end of the outputs of `make ci` and `make ci-heavy`. Nothing on GitHub starts by itself. -->

## Checklist

- [ ] The linked ticket is at `stage: in-review`, or at `stage: awaiting-approval` for a plan with a question to the owner.
- [ ] Every choice is an owner decision or a dated delegated choice in `docs/platform/decisions.md`.
- [ ] Implementation only: the feature and its tests are both in this pull request.
- [ ] `make ci` passed on the laptop, and `make ci-heavy` on GitHub.
- [ ] Staged explicit paths only; no stash, reset, rebase or force push; no agent co-author lines.
