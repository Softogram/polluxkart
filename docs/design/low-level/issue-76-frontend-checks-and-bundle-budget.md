# E04-08 What the website's checks refuse

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/` and `tools/checks/`. Waiting for review.**
Ticket: #76 (E04-08), part of epic #14.
Test plan: [../test/issue-76-frontend-checks-and-bundle-budget.md](../test/issue-76-frontend-checks-and-bundle-budget.md)

## Words used below

- **Lint:** a program that reads the code and points at risky places, without running it. Ours is ESLint.
- **Formatter:** a program that lays out the code in one form. Ours is Prettier.
- **Scripts:** the JavaScript that a page sends to the browser. A phone must download and run it before buttons work.
- **Compressed:** packed small for the way, as our server sends it.

## What was already decided

- Every pull request passes `make ci` on the developer's machine. GitHub runs the same checks at release only (owner decision, 2026-09-16, [decisions.md](../../platform/decisions.md)).
- The colours, fonts and theme are fixed (owner decision, 2026-09-13). Lint has refused other colours since #49.

## The change

`make ci-web` runs five checks, and `make ci` runs them too:

| Check | What it refuses |
|---|---|
| `web-install` | Libraries that differ from the written list of exact versions |
| `web-lint` | Risky code, and code that the formatter would lay out differently |
| `web-types` | A field, an address or a type that does not exist |
| `web-tests` | A failing test. The tests build and start the real website, measure its pages, and compare the API's types with its description |
| `web-vulnerabilities` | A library with a known security hole, high or critical |

New in lint:

- **Mistakes that stay silent:** a forgotten `await`, the word `any` (which switches the type check off), a variable that nobody uses, and wrong use of React's hooks.
- **Pages that not everybody can use:** a clickable `<div>` that a keyboard cannot reach, a field without a label, a picture without a text.
- **Next.js' own advice,** such as its picture component instead of a plain `<img>`.

### The size of a page

The test starts the built website, asks for every page under `src/app/` except admin, and adds up the compressed scripts that the page names.
A new page is measured without anybody adding it to a list.

An empty page measured 151 KB at first. React and Next.js take about 130 KB, and cannot be made smaller.
But the error screen is part of every page, and it brought links and icons along that it does not use.
In its own file it is smaller, and an empty page now measures 145 KB.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| pnpm is missing | The five checks fail with "not installed; run make doctor" |
| pnpm is started outside `web/` | It would use another version of itself and fail. So the checks start inside `web/` |
| No network | `web-vulnerabilities` fails, because it cannot know. `SKIP_LOCAL_CI=1` is the way out, as for every check |
| A page with a changing address, such as `/p/[slug]` | The test fails until it gets an example address |
| Scripts for browsers from before 2018 | Not counted, because newer browsers do not load them |

## What later tickets must do

- **E09-09 and the other pages with a changing address:** add an example to the test of sizes.
- **E05-05 (#81):** the workflow `web.yml` exists and runs at release. A test demands a workflow for each group of checks, so it came with this ticket.
- **E05-06 (#82):** speed and accessibility on real pages in a real browser.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What the website's checks refuse". The owner can change them.

1. **Is 150 KB the limit?** 180 KB, because the empty page already takes 145 KB.
2. **A limit for admin?** No.
3. **Does a known security hole stop every pull request?** Yes, with a written exception as the way out.
