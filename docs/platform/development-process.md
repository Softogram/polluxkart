# Development process: tickets, checks and merging

Parent: [platform/](README.md) | Index: [docs/](../README.md)

**Status: Owner decisions, 2026-09-13, 2026-12-19 and 2026-12-20.** Recorded in [decisions.md](decisions.md): "Work goes ahead without waiting for approval", "Finished work is merged without a label" and "Checks run on the laptop only".
Until 2026-12-20 nothing could be merged before the owner had put a label on its ticket. That rule is gone.

## The rule

**Finished work is merged into `development` once the full check has passed on the laptop. That check, `make ci`, is the only gate.**

Nobody waits for a label or for the owner.
Nothing merges that has not passed, and nobody merges around a failing check: find the cause and fix it.

The owner (GitHub `CosmicSaaurabh`) is asked when something is very important:

- money, or anything that starts to cost money;
- the law;
- the owner's accounts, such as Amazon, Razorpay and Google;
- something that cannot be undone;
- a choice that changes what the shop is.

Every smaller question is settled with the recommended option, and written into [decisions.md](decisions.md) as a "Delegated choice" with its date.
**A release into `main` belongs to the owner alone.** Somebody else presses merge there only when the owner asks for it in that session.

## Glossary

- **Epic:** a GitHub issue for a large piece of work, such as "GST invoices", labelled `epic`. Its tickets are attached to it as GitHub sub-issues (a native parent and child link between issues).
- **Ticket:** a GitHub issue for one feature or one piece of work, small enough for one implementation pull request.
- **Stage label:** a label on a ticket showing where it stands, such as `stage: planning`.
- **Implementation pull request:** a pull request that changes code, configuration or infrastructure, together with its tests. Usually it holds the design and the test plan too.
- **Planning pull request:** a pull request that adds or changes documents only.
- **Full check:** `make ci`, every check of this repository, run on the laptop.

## How work is broken down

1. The plan in [../design/high-level/road-to-launch.md](../design/high-level/road-to-launch.md) is split into **epics**.
2. Each epic is split into **tickets**, one per feature or piece of work, attached as sub-issues.
3. Every ticket links to the design documents it depends on and lists, separately:
   - what the owner has already decided, with the date;
   - what the docs propose but the owner has not confirmed;
   - open questions.
4. Tickets that only the owner can complete (account sign-ups, sign-offs, business details) also carry the `owner-action` label.
5. **Work goes in small sessions.** One session holds one ticket or a small group. It merges its work and hands over before the next one begins.

The [PolluxKart project board](https://github.com/orgs/Softogram/projects/2) is public.
The **Tickets** view is a board with one column per stage, filtered to hide epics.
The **Epics** view is a table of epic issues with their progress.
Cards do not move by themselves now, because GitHub Actions is off (owner decision, 2026-12-20).
`make board-check` reports where board and labels differ, and differences are expected.

## The stages

The labels show where a ticket stands. They allow and forbid nothing.

| Stage label | Meaning | Who moves it here |
|---|---|---|
| `stage: planning` | Nobody builds it yet | Whoever creates the ticket |
| `stage: awaiting-approval` | It waits for an answer from the owner, because something in it is very important. Most tickets never come here | Whoever asks |
| `stage: in-progress` | Somebody is building it | Whoever builds it |
| `stage: in-review` | Its pull request is open | Whoever opened it |
| `stage: done` | Merged with a verified test run | Set automatically when the ticket is closed as completed |

A ticket carries exactly one stage label, because the board follows it.

The board still has a sixth column, "Implementation ready", for the label with which the owner approved tickets until 2026-12-20.
Nothing asks for that label any more, and agents still never apply it.

## One ticket owns all five parts

Every ticket is responsible, from start to finish, for:

1. **Feature planning:** a design in `docs/design/low-level/issue-<N>-<slug>.md`.
2. **Test planning:** a test plan in `docs/design/test/issue-<N>-<slug>.md`.
3. **Feature implementation.**
4. **Test implementation.**
5. **A verified test run:** `make ci` passing on the laptop, with the output recorded in the pull request.

All five normally arrive in **one implementation pull request**.
Parts 1 and 2 may come earlier in a planning pull request, when the owner must answer something first.
The feature and its tests always arrive together.

## Pull request rules

| | Planning pull request | Implementation pull request |
|---|---|---|
| Changes | Markdown documents only | Anything else (code, configuration, workflows, infrastructure), plus its documents |
| Links its ticket with | `Plans #N` on its own line | `Implements #N` on its own line, and `Closes #N` so merging closes the ticket |
| Ticket | Open | Open, and exactly one |
| Tests | Not applicable | Required: if it changes `api/**/src/main`, it also changes `api/**/src/test`; if it changes `web/src`, it also changes a test in `web/` or `e2e/` |
| May use closing words (`closes`, `fixes`, `resolves`) | **No**, because planning must not close the ticket | Yes, for its one ticket |
| Into `main` | Not used | Only this repository's `development` branch may open a pull request into `main`. A release needs no ticket line |

`make pr-check PR=<number>` checks this table on the laptop.

Pull requests opened by Dependabot (automated dependency updates) need no ticket.
Nothing has checked them, because Dependabot works on GitHub's machines and no check runs there.
So whoever merges one runs `make ci` on its branch first.
An agent may do that (owner decision, 2026-09-23). A major version bump still goes to the owner while that question is open on #228.
GitHub's auto-merge is not switched on, so someone still looks at the pull request and presses merge.

## Where the checks run

**On the laptop only** (owner decision, 2026-12-20).
Nothing runs on GitHub Actions, which is switched off for the whole repository (owner decision, 2026-12-20).
No check starts there, also not at a release and not by hand.
So `make ci` on the laptop is run before a release into `main` too.
The workflow files are kept. A test in `tools/checks/` fails when one gets a trigger other than a push to `main` or a start by hand.

## How the rules are enforced

- **The full check,** `make ci`: run before each merge. The pre-push hook also runs it when the branch has an open pull request.
- **The pull request check,** `make pr-check` (`tools/pull_requests/`): run before each merge.
- **Branch rules on GitHub** (`.github/rulesets/`, written with `make rulesets-apply`): GitHub itself refuses a direct push to `development` or `main`, a force push, or their deletion. It allows only squash merges into `development` and only merge commits into `main`, and only the owner can merge into `main`.
- **Agent guard** (`.claude/settings.json` with `.claude/hooks/guard_approval_label.py`): Claude Code refuses any command that would apply, create, rename or delete the old approval label.
- **Written rules:** this page, the repository `CLAUDE.md`, the `polluxkart-workflow` skill, the pull request template and the issue templates.

**A known limit, stated plainly:** GitHub cannot see whether `make ci` ran on the laptop, so it would also merge a pull request that nobody checked.
The two commands before a merge are a habit that each session keeps, not a lock.
Nor does GitHub refuse a pull request into `main` from another branch than `development`. `make pr-check` does, and the owner's own merge is the guard.

## Recording decisions

- Every product or design answer the owner gives goes into [decisions.md](decisions.md) as a dated entry marked "Owner decision".
- A smaller question that was settled without the owner goes there as "Delegated choice", with its date and the other options. Never mark it as the owner's.
- A changed decision gets a new dated entry; the old one is marked superseded. The latest dated entry holds.
- The owner can change any delegated choice with a later entry.

## From ticket to merge

1. Pick the next ticket of the plan. Enable the hooks once per clone: `git config core.hooksPath .githooks`.
2. Assign yourself and change the stage to `stage: in-progress`.
3. Create a git worktree from a freshly fetched `origin/development`.
4. Write the design and the test plan, then build the feature and its tests together.
5. Run `make ci`. Everything must pass, also what was broken before.
6. Open one pull request with `Implements #N` and `Closes #N`, paste the end of the output, and change the stage to `stage: in-review`.
7. If `development` has moved since, merge it into the branch and run `make ci` again. GitHub does not refuse a branch that is behind.
8. Run `make pr-check PR=<number>`, then merge with squash.
9. The ticket closes as completed and `stage: done` is set automatically. Check the card, and remove the worktree.

## See also (do not follow recursively)

- [../design/low-level/README.md](../design/low-level/README.md) - how a design document is written
- [../design/test/README.md](../design/test/README.md) - how a test plan is written
- [testing.md](testing.md) - what a verified test run includes
