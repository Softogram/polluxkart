---
name: polluxkart-workflow
description: Use before starting ANY work in PolluxKart - planning, designing, writing code, opening or merging a pull request, creating or updating a GitHub issue, or answering "can we build X". Holds the owner's rule that finished work is merged without a label once make ci has passed on the laptop, when the owner must be asked, the epic and ticket structure, the stage labels, the five parts every ticket owns, the pull request rules, and how decisions are recorded.
---

# PolluxKart workflow: build it, check it on the laptop, merge it

**Status: Owner decisions, 2026-12-19 and 2026-12-20.** This skill wins over every other skill on process.
Source of truth: `docs/platform/development-process.md` and `docs/platform/decisions.md`.

## Words used below

- **Owner:** the person the shop belongs to, GitHub `CosmicSaaurabh`.
- **Epic:** a GitHub issue labelled `epic` for a large piece of work; its tickets are GitHub sub-issues.
- **Ticket:** a GitHub issue for one feature or piece of work.
- **Stage label:** the label showing where a ticket stands, such as `stage: planning`. It allows and forbids nothing.
- **Implementation pull request:** changes anything, with its tests and usually its design, and says `Implements #N`.
- **Planning pull request:** changes Markdown documents only and says `Plans #N`.

## The rules

1. **Finished work is merged into `development` once `make ci` has passed on this laptop and `make ci-heavy` on GitHub.**
   Together they are the full check, and the only gate. Do not wait for a label, a review or the owner.
   If a check fails, find the cause and fix it, also when your change did not cause it. Never merge around it.
2. **Heavy tests run on GitHub Actions, never on this laptop** (owner decision, 2026-12-25).
   Heavy is the whole test suite of the backend, and the browser tests of the whole shop in containers. `make ci-heavy` starts them for the pushed commit and waits.
   Never run `make ci-api`, `make ci-e2e` or `./mvnw verify` here. While you build, run only the test class or test file that you work on.
   Only the workflows `api` and `e2e` are switched on. Never let a check start by itself, and never switch on or add another workflow unless the owner asks.
3. **Ask the owner only when something is very important:** money, the law, the owner's accounts, something that cannot be undone, or a choice that changes what the shop is.
   Ask with options and a recommendation, and explain every technical term.
4. **Settle every smaller question with the recommended option** and record it in `docs/platform/decisions.md` as "Delegated choice, <date>", with the other options.
   Never write "Owner decision" for something the owner did not say.
5. **One ticket owns five parts:** feature planning, test planning, feature implementation, test implementation, verified test run.
   The feature and its tests ship in one pull request.
6. **Work in small sessions.** One ticket or a small group, merged and handed over before the next begins.
7. **A release into `main` belongs to the owner alone.** Merge one only when the owner asks for it in this session, and never change the rules of `main` yourself.
8. **Never apply, create, rename or delete the old approval label.** Nothing needs it any more, and the hook in `.claude/settings.json` blocks the command.

## Before you start

```
gh issue view <N> --repo Softogram/polluxkart --json title,labels,state,body
```

- No ticket exists for the work? Create one from the template, in `stage: planning`, attached to its epic.
- The ticket is at `stage: awaiting-approval`? It waits for an answer from the owner. Look for the answer on the ticket and in the decision log before you go on.
- The ticket carries `owner-action`? Only the owner can do it.
- Anything else: assign it, set `stage: in-progress`, and create a worktree from a freshly fetched `origin/development`.

## From ticket to merge

1. Read the ticket, its linked design documents, and every entry on its topic in `docs/platform/decisions.md`. The latest dated entry holds. "Proposed" in the docs means not decided.
2. Write `docs/design/low-level/issue-<N>-<slug>.md` and `docs/design/test/issue-<N>-<slug>.md` (follow `docs/design/test/README.md` and `polluxkart-testing`).
3. Build the feature with its tests. Record each choice as rule 4 says.
4. Run `make ci`, push, and run `make ci-heavy`. Everything must pass.
5. Open one pull request: `Implements #N` and `Closes #N` on their own lines, and the end of both outputs. Set `stage: in-review`.
6. If `development` has moved, merge it into the branch and run both again. GitHub does not refuse a branch that is behind.
7. Run `make pr-check PR=<number>`, then merge with squash.
8. The ticket closes as completed and `stage: done` is set automatically. Remove the worktree.

When the owner must answer something first, send the design alone in a planning pull request: `Plans #N`, Markdown only, no closing keyword, ticket at `stage: awaiting-approval`.

## Creating tickets and epics

- Use the templates in `.github/ISSUE_TEMPLATE/`. New tickets start at `stage: planning`.
- Title format: `EXX-NN Short name` for tickets, `Epic EXX: Name` for epics. Attach tickets to their epic as sub-issues.
- Keep three lists separate in the body: "Decided by the owner" (with dates and links), "Proposed in the docs, not yet confirmed by the owner", "Open questions".
- Mark tickets only the owner can complete with `owner-action`.
- The repository is public: no account ids, resource ids, credential status or customer data in issues.

## Stage labels

| Label | Set by |
|---|---|
| `stage: planning` | Whoever creates the ticket |
| `stage: awaiting-approval` | Whoever asks the owner something very important |
| `stage: in-progress` | Whoever builds it |
| `stage: in-review` | Whoever opens the pull request |
| `stage: done` | Set automatically when a ticket is closed as completed |

Keep exactly one stage label on a ticket, because the project board follows it.

## What `make pr-check` refuses

- A pull request with neither `Plans #N` nor `Implements #N`, or with both.
- A planning pull request that changes a non-Markdown file or uses closes, fixes or resolves.
- Implementing more than one ticket, a closed one, or closing a ticket other than its own.
- Backend code under `api/**/src/main/` without a test change under `api/**/src/test/`, or `web/src/` code without a test file or `e2e/` change.
- A pull request into `main` that does not come from this repository's `development` branch.

Dependabot pull requests need no ticket. **You may merge one after running `make ci` and `make ci-heavy` on its branch yourself** (owner decisions, 2026-09-23 and 2026-12-20), because nothing on GitHub has checked it. Leave a major version bump to the owner.

## Checklist before you merge

- [ ] `make ci` passed on this laptop and `make ci-heavy` on GitHub, on the commit that will be merged, and the branch holds all of `development`.
- [ ] `make pr-check` passed.
- [ ] The pull request says `Implements #N` and `Closes #N`, and shows the end of both outputs.
- [ ] Every choice in the change is in `docs/platform/decisions.md`, as the owner's or as a delegated one; changed ones mark the old entry superseded.
- [ ] Nothing in it was something to ask the owner first.
- [ ] You did not touch the approval label, and nothing went into `main`.
