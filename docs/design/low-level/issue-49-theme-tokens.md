# E02-02 Theme tokens in Tailwind v4

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/styles/globals.css`. Waiting for review.**
Ticket: #49 (E02-02), part of epic #12.
Test plan: [../test/issue-49-theme-tokens.md](../test/issue-49-theme-tokens.md)

## Words used below

- **Token:** a named design value, such as `primary` for our teal.
- **Tailwind:** a tool that turns class names such as `bg-primary` into styles.
- **Lint rule:** a check that reads the code and refuses certain ways of writing.

## What was already decided

- The store's colours, fonts and theme stay as they are (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).

## The change

### Every value is copied, not typed again

The colours, corners, shadows, gradients, transitions and animations come from `legacy/frontend/src/index.css` and `tailwind.config.js`.
Class names stay the same, so `bg-primary` still gives the same teal.

### Everything else is gone

Tailwind brings colours, shadows, corners and fonts of its own. They are removed, so `bg-white` or `text-gray-500` has no effect.
The first version used such greys in about 75 places. Those were never part of its theme. A new page uses `muted-foreground`, `muted` and `border` there.

A class without effect is easy to miss. So `pnpm lint` refuses Tailwind's colours, colours by value, sizes in brackets and `dark:`.

### Fonts

Next.js fetches Space Grotesk and Inter while building, and the shop serves them itself.
Until they arrive, the browser shows a font of the device, stretched to the same size, so nothing jumps.

### Kept on purpose

- A hand appears over buttons, as in the first version. Newer versions of Tailwind show an arrow.

### Left out on purpose

- The debugging styles of the tool that built the first version.
- The folding animation, and the plugin for animated dialogs. They come with the first component that needs them (#53).

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Google cannot be reached during a build | The build fails. A running shop does not need Google |
| The rupee sign | It is in a second part of each font, which the browser fetches when a page shows a price |
| Someone changes a value | The test fails and shows both values |

## What later tickets must do

- **E02-04 (#51):** the logo is the one place with colours of its own, so the lint rule needs an exception for that file.
- **E02-06 (#53):** the first version wrote a bare `shadow` and `rounded` in some components. Both give nothing now. Use `shadow-sm` and `rounded-sm`, which come closest, or add a named token.
- **E19-06:** the test reads two files in `legacy/`. Before that folder goes, move them next to the test.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How the fixed theme is carried over". The owner can change them.

1. **Fonts from our own address?** Yes.
2. **Light only?** Yes.
3. **Less movement for those who ask for it?** Yes.

The ticket waited for #48, which colours may stand on each other. Nothing here depends on it: no value changes, whatever the answer is.
