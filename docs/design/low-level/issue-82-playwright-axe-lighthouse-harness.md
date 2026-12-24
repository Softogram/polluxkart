# E05-06 The shop in real browsers

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/e2e/` and `web/playwright.config.ts`. Waiting for review.**
Ticket: #82 (E05-06), part of epic #15.
Test plan: [../test/issue-82-playwright-axe-lighthouse-harness.md](../test/issue-82-playwright-axe-lighthouse-harness.md)

## Words used below

- **Playwright:** a tool that drives a real browser, as a person would.
- **axe:** a program that looks for what shuts out people with a disability.
- **Lighthouse:** Google's program that measures how fast a page is, and whether search engines can read it.
- **Content Security Policy:** our rule that tells the browser which scripts it may run (#73).

## What was already decided

- The colours stay as they are (owner decision, 2026-09-13). The faint ones are the question of #48.
- No retries and no fixed waiting times, as the testing skill says.
Since 2026-12-24, one second try, only when the computer's network changed during the first ([issue-370-network-change.md](issue-370-network-change.md)).

## The change

`make ci-e2e` starts the shop as before, and now also uses it in three browsers: an Android phone, an iPhone and a laptop.

| File | What it does |
|---|---|
| `web/e2e/shop.ts` | The start of every test. It looks at the page when the test ends |
| `web/e2e/pages.spec.ts` | Opens every page that exists |
| `web/e2e/speed.spec.ts` | Measures the front page three times and takes the middle result |
| `web/e2e/shop.spec.ts` | Puts a mistake into a good page, and expects it to be noticed |

### A test cannot forget to look

When a test ends, these fail it without another line of code:

- anything that axe finds;
- a button or field smaller than 44 by 44 pixels;
- a page that is wider than the screen;
- any error in the browser, also a script that our policy stopped.

Only the colour pairs of #48 are let through. The list is in `web/tests/colours.ts`, and the test of the theme reads the same one.
**Revised 2026-12-23:** white on teal is no longer one of them, because the owner chose dark text on teal ([issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md)). Four pairs are let through.

### What it found at once

The pages "We could not find this page" and "That did not work" had no main heading, so a screen reader had nothing to announce.
The second one also lacked the mark for the page's main part on `/account`. Both are repaired.

### Installing the browsers

`pnpm browsers` fetches them. Playwright's own command also deletes browsers that it believes nobody uses, and this hit another project on the same computer while we built this. Ours never deletes any.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A test fails | Its steps with pictures stay in `web/test-results/`, and the output says how to open them |
| A link inside a sentence | May be lower than 44 pixels |
| Our test shop forbids search engines | Lighthouse leaves that one question out. `web/tests/addresses.test.ts` asks it |

## What later tickets must do

- **Each ticket with a page:** a test in `web/e2e/` that goes through it, and `look()` on every page on the way. It waits until the page has loaded and nothing moves (#103).
- **E09 (category and product pages):** add them to the list in `speed.spec.ts`.
- **E07 and later:** each test registers its own shopper through the website.
- **E18-08:** decides where the nightly tests against the real Razorpay test mode live.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "The shop in real browsers". The owner can change them.

1. **The speed limits?** As proposed. Raising one needs the owner's decision.
2. **Which sizes?** 360 and 1366 pixels wide, and an iPhone.
3. **Which browsers?** The engines of Chrome and of Safari.
4. **Which accessibility problems fail?** All that axe finds.
