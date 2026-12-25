# PolluxKart: instructions for agents and contributors

PolluxKart is an electronics online store for a family business in India, being rebuilt from scratch.
The first version is in `legacy/` as reference only.
Start every piece of work by reading `docs/README.md`.

## Rule one: finished work is merged, and the full check is the only gate

**Owner decisions, 2026-12-19, 2026-12-20 and 2026-12-25.
They replace the rule of 2026-09-13 that nothing is implemented without the owner's approval.**

- Every piece of work is a GitHub ticket, grouped under an epic, linked to its design documents.
- **Finished work is merged into `development` without waiting for a label or for the owner, once `make ci` has passed on this laptop and `make ci-heavy` on GitHub.**
Never merge around a failing check.
- The owner (GitHub `CosmicSaaurabh`) is asked only when something is very important: money, the law, the owner's accounts, something that cannot be undone, or a choice that changes what the shop is.
- Settle a smaller question with the recommended option, and record it in `docs/platform/decisions.md` as "Delegated choice" with its date, never as "Owner decision".
The latest dated entry there holds.
- **Releases into `main` belong to the owner alone.**
- One ticket owns five parts: feature planning, test planning, feature implementation, test implementation, verified test run.
- All five may arrive in one pull request that says `Implements #N` and `Closes #N`.
The feature and its tests always arrive together.
A pull request that only plans says `Plans #N` and changes only Markdown.
- Work in small sessions: one ticket or a small group, merged before the next begins.
- Agents never apply, create, rename or delete the old approval label, even when running with the owner's login.
`.claude/settings.json` blocks such commands.
- Full rules: `docs/platform/development-process.md`.
Agent workflow: the `polluxkart-workflow` skill.

## Stages

`stage: planning` -> `stage: in-progress` -> `stage: in-review` -> `stage: done`.
A ticket that waits for an answer from the owner is at `stage: awaiting-approval`.
The labels show where a ticket stands.
They allow and forbid nothing.

The [PolluxKart project board](https://github.com/orgs/Softogram/projects/2) has one column per stage.
Cards follow those labels.

## Stack (owner decisions and proposals are marked in docs/platform/decisions.md)

- Backend: Java with Spring Boot, independent services in one codebase (`api/`).
- Frontend: Next.js with TypeScript (`web/`).
- Hosting: AWS, Mumbai region.
- The store's colours, fonts and theme are fixed and must not change.

## Git

- `development` is the default branch and the base of every pull request; `main` is the release branch.
- Pull requests into `development` squash.
Releases are merge commits of `development` into `main`.
Only this repository's `development` branch may open a pull request into `main`.
- One git worktree per task, created from a freshly fetched `origin/development`, removed after merge.
- Enable the committed hooks once per clone: `git config core.hooksPath .githooks`.
The pre-commit hook checks staged docs.
The pre-push hook refuses a direct push to `development` or `main`, and runs `make ci` when the branch has an open pull request.
- `SKIP_LOCAL_CI=1 git push` skips `make ci` in an emergency; say so in the pull request.
It never allows a direct push to `development` or `main`.
- Stage explicit paths only.
Never `git add -A`, `git add .`, `git commit -a`, `git stash`, `git reset --hard`, `git clean`, `git rebase`, or a force push.
- Read `git status --short` and `git diff --cached --stat` before every commit.
- No agent co-author lines in commit messages.
No em dashes in any written text.
- Dependabot pull requests need no ticket.
An agent may merge one after running `make ci` and `make ci-heavy` on its branch, because nothing else has checked it (owner decisions, 2026-09-23 and 2026-12-20); a major version bump still goes to the owner.

## Commands

- `make doctor`: check this machine has the tools the checks need.
Run once per machine, and after installing a tool.
- `make ci`: every light check, on this laptop, in about three minutes.
Run before every pull request.
- `make ci-heavy`: every heavy check, on GitHub, for the commit that you pushed.
It starts them, waits for them and says how they ended.
Run before every merge.
- `make pr-check PR=...`: check one pull request's ticket, tests and branch, and that the heavy checks passed for its files.
Run before merging it.
- `make up`: start the whole shop in containers and print its address.
`make down` stops it, and `make db-reset` gives it an empty database.
- `make admin EMAIL=...`: make an admin of somebody who has an account in that local shop.
- `make pincodes FILE=...`: bring a file of the India Post directory of pincodes into that local shop.
`infra/compose/sample-pincodes.csv` is a made-up one.
Running it twice changes nothing.
- `make images`: build the images of the API and the website for the servers, `polluxkart-api:<commit id>` and `polluxkart-web:<commit id>`, and check every layer for secrets.
It refuses files that differ from the commit.
`POLLUXKART_IMAGES=<commit id> make up` starts the shop from them.
- `make shop`: bring the shop's name and web address into the API and the website, after a change in `shop.json`.
Both stand only in that file.
Everywhere else, take `SHOP_NAME`, `OurShop.NAME` or `${shop}` in an email, and `make ci` refuses a file that writes them itself.
- `make logo`: write every copy of the logo again, after a change of its drawing in `web/src/components/brand/Logo.tsx`.
`make ci` refuses a copy that differs from the drawing.
- `make gen-api`: write the API's description and the website's types again, after a change in `api/`.
- `make ci-web`: only the checks of the website.
- `cd web && pnpm format`: bring the website's code into the one form that the checks accept.
- `make help`: every other target, with what it does.
It is generated from the Makefile, so it cannot go stale.
- `git config core.hooksPath .githooks`: enable the committed hooks.
Run once per clone.

Only commands that exist today are listed here (owner decision, 2026-09-14).
A ticket that adds an everyday command adds its line here in the same pull request, and every target needs a `##` help comment.

## Writing

- Explain every technical term the first time it appears; short sentences; one sentence per line in long Markdown.
- The repository is public: account ids, live resource ids and credential status never go into it.
- Docs rules are checked by `python3 tools/docslint/docslint.py`.

## Heavy tests run on GitHub, never on the laptop

**Owner decision, 2026-12-25: "all heavy tests will run on GHA".
GHA is GitHub Actions, GitHub's machines that run checks.
They made the owner's laptop hot.**

- **Heavy** is the whole test suite of the backend, and the browser tests of the whole shop in containers.
Never run `make ci-api`, `make ci-e2e` or `./mvnw verify` on the laptop.
- **On the laptop,** run `make ci`, and while you build only the test class or test file that you work on.
- Only the workflows `api` and `e2e` are switched on, and they start only through `make ci-heavy`.
Never let a check start by itself, and never switch on or add another workflow unless the owner asks.
- This holds for PolluxKart alone, because GitHub Actions costs nothing for a public repository.

## Checks before a pull request

- `make doctor` once per machine, to check the tools the checks need
- `make ci` before every pull request
- `make ci-heavy` after the push, before every merge, and before a release into `main`
- `make pr-check PR=...` before every merge

## Skills

`.claude/skills/README.md` indexes every skill.
`polluxkart-*` skills win over vendored ones, and `polluxkart-workflow` wins over all of them on process.
