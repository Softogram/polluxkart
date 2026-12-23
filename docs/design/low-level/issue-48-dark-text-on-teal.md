# E02-01 Dark text on the teal buttons

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23).**
Ticket: #48 (E02-01), part of epic #12.
Test plan: [../test/issue-48-dark-text-on-teal.md](../test/issue-48-dark-text-on-teal.md)

## Words used below

- **Contrast:** how much text stands out from what is behind it, from 1 to 1 (invisible) to 21 to 1 (black on white).
- **WCAG:** the standard for websites that everyone can use. It asks for 4.5 to 1 for normal text.
- **Pair:** a text colour and the background it stands on.
- **axe:** a program that the browser tests run on every page, to find what shuts out people with a disability, such as text that is too faint.

## What was decided

- The owner chose dark text on the teal buttons on 2026-12-23, answering #48 ([decisions.md](../../platform/decisions.md), "Dark text on the teal buttons").
- No colour value changes. Only which colour of the theme stands on the teal.
- The other four faint pairs stay as they were, because the owner answered the buttons only.

## The change

White on our teal (`primary-foreground` on `primary`) is about 2.2 to 1.
The theme's own dark text (`foreground` on `primary`) is about 6.9 to 1.
Three places put text on teal, and all three take `text-foreground`:

| Place | File |
|---|---|
| The teal button, and every link that looks like one (`buttonStyle()`) | `web/src/components/ui/Button.tsx` |
| The teal badge | `web/src/components/ui/Badge.tsx` |
| The count on the cart button | `web/src/components/cart/CartDrawer.tsx` |

The icons and the spinner inside a button take the text's colour, so they turn dark too.
Under the mouse pointer the teal is a little lighter (`hover:bg-primary/90`), and the dark text stands out even more there.
The admin pages use the same button, so they follow the same answer.

The token `primary-foreground` keeps its value, white, because the theme's values never change.
No part of the website uses it on teal any more.

### The build refuses white on teal

- `web/tests/colours.ts` takes white on teal out of `KEPT_FOR_NOW`, the faint pairs that are let through for now, and names it in `REFUSED`.
- `web/tests/contrast.test.ts` lists dark text on teal among the readable pairs, and fails when any class list in `web/src` puts white on teal, with the message that the owner chose another pair.
- The browser tests let through only what `KEPT_FOR_NOW` names, so axe now refuses white on teal on every real page.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A new teal button somewhere | It is the shared `Button`, so it has dark text |
| Somebody writes `bg-primary text-primary-foreground` again | The contrast test fails and names the file |
| White on teal made in another way, such as two elements or a style | axe in the browser tests finds it on the page |
| A disabled teal button, at half strength | axe does not measure disabled controls, as before |
| The tick of a teal box to tick (`accent-primary`) | The browser draws it, and it is no text. Unchanged |

## What stays open

The four other faint pairs of "Text that is hard to read (2026-12-20)" stay as the first version had them, and are looked at again before launch:

1. Teal text on white, for links and other small teal text.
2. `muted-foreground` on `muted`, secondary text on soft grey panels.
3. White on the success colour, or the success colour as text on white.
4. The teal focus ring on white.

The logo is not touched here: its new drawing is #354.
