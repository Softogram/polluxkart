# E02-03 Automated contrast test

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/tests/contrast.test.ts`. Waiting for review.**
Ticket: #50 (E02-03), part of epic #12.
Test plan: [../test/issue-50-contrast-test.md](../test/issue-50-contrast-test.md)

## Words used below

- **Contrast:** how much text stands out from what is behind it, from 1 (invisible) to 21 (black on white).
- **WCAG:** the standard for websites that everyone can use. It asks for 4.5 for normal text, and 3 for large text and outlines.
- **Pair:** a text colour and the background it stands on.

## What was already decided

- Colours stay as they are (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Ticket #48 asks the owner about the five pairs that are too faint. It is not answered yet.

## The change

One test does three things:

1. It computes the contrast of every listed pair from the theme file, with the formula of WCAG 2.
2. It reads every class list in `web/src`, finds which text stands on which background, and fails when a pair is not listed. A changed background under a mouse pointer counts too.
3. It lists the faint pairs of the first version apart from the others. If one of them becomes readable, it has to move to the normal list.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The text and its background are in two different elements | Not noticed here. The check on real pages (E05-06) finds it |
| A see-through colour, such as `bg-primary/90` | Counted as the full colour. The check on real pages measures what is really shown |
| A gradient behind text | Not noticed here, the same as above |

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Text that is hard to read". The owner can change them.

1. **Does the build fail for a pair that nobody listed?** Yes. Otherwise a new faint pair would go unnoticed.
2. **Do exceptions stay?** Until the owner answers #48, and at the latest until the check before launch.
   **2026-12-23:** the owner answered the teal buttons with dark text, so white on teal left the exceptions and is refused (`REFUSED` in `web/tests/colours.ts`). Four exceptions stay until the check before launch ([issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md)).
