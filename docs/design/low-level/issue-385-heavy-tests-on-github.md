# E00-19 The heavy tests run on GitHub Actions

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-25).**
Ticket: #385 (E00-19).
Test plan: [../test/issue-385-heavy-tests-on-github.md](../test/issue-385-heavy-tests-on-github.md)

## The problem

The full check took about 50 minutes on the owner's laptop and made it hot.
Two parts took 49 of them: the backend's tests (10 minutes) and the browser tests of the whole shop in containers (39 minutes).
On 2026-12-25 the owner decided that all heavy tests run on GitHub Actions, GitHub's machines that run checks ([decisions.md](../../platform/decisions.md), "Heavy tests run on GitHub Actions").

## What changes

| Command | What it does now |
|---|---|
| `make ci` | Runs the 22 light checks on the laptop. The groups in `HEAVY` of `tools/checks/checks.py` are left out |
| `make ci-heavy` | New, `tools/pull_requests/heavy.py`. Starts the workflows `api` and `e2e` for the pushed commit, and waits for both |
| `make pr-check` | Also asks GitHub whether both passed for exactly the files of the pull request |
| `make ci-api`, `make ci-e2e` | Unchanged. The two workflows run them on GitHub |

- **The files decide, not the commit.** Git gives all files of a commit one name, its tree. A merge that changed nothing has the same tree, so it needs no second run.
- **The newest run for these files counts.** One that failed, was stopped or still runs is no pass, also when an older one passed.
- **`make ci-heavy` starts nothing twice.** It waits for a run that is under way, and accepts one that passed.
- **It refuses files that GitHub does not have:** changes without a commit, or a commit that was not pushed.
- **A laptop that sleeps loses nothing.** The run goes on at GitHub, and the command asks again for ten minutes when no answer comes.
- **Documents alone need no heavy checks.** A pull request that changes only Markdown passes without them.
- **Dependabot's pull requests and a release need them too.**

## The workflows

- `api` and `e2e` start by hand only, which is what `make ci-heavy` does. They lost their start at a push to `main`.
- `e2e` installs gitleaks, which the check has needed since the images are searched for secrets. The first trial stopped there.
- `e2e` runs on an ARM machine, a kind of processor, because the images of the shop are built for the ARM servers. The second trial stopped there. So the browser tests now run on the same kind of machine as the real shop will.
  `tools/checks/linters.py` therefore names the ARM build of gitleaks too, with its own checksum.
- Both have more time than before, because GitHub's machines are slower than the laptop.
- **Linux runs the test classes in another order than a Mac,** so a test that lives on what an earlier one left behind shows itself there. `AccountAuditTest` did: it took entries of other tests for its own, and now it looks only at what was added since it began.
  Three tests of orders waited for, or tried again, events of other tests too, and now name their own.
- **Another speed shows what a fast laptop hides.** After a refused cancel the same sentence stood for a moment in the closing dialog and on the page, so a screen reader could read it twice. Now it stands in one of them.
- **It also showed a fault of Safari that a shopper could meet.** When the keyboard leads to a link, Safari plans to move the page there, and does it a few milliseconds later.
  When the page moves by itself in between, even by 2 pixels, Safari drops the plan, and the link stays hidden behind the bar at the bottom.
  This happened in two of three full runs on GitHub, and in none of 150 repeats of that test alone.
  The bar now looks again a moment after the focus came, and moves the page itself ([issue-341-product-bottom-bar.md](issue-341-product-bottom-bar.md)).
  What moved the page by those 2 pixels in the two runs is not proven. A card that rises under the pointer is the likely cause.
- The other six are switched off on GitHub one by one, and their files stay.

## What it cannot do

- **GitHub does not hold back a merge by itself.** `make pr-check` does, and whoever merges runs it.
- **What a run prints is public,** like the repository. The tests use only made-up people and made-up tax numbers.
- **A pull request could change a workflow so that it checks nothing.** Whoever reviews it sees the change.
