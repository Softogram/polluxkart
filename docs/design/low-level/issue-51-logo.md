# E02-04 Logo and icons

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/components/brand/Logo.tsx`. The drawing and the icons are SUPERSEDED (2026-12-24) by the power p of #354: [issue-354-logo.md](issue-354-logo.md). The sizes, the words beside the drawing and what screen readers say stay.**
Ticket: #51 (E02-04), part of epic #12.
Test plan: [../test/issue-51-logo.md](../test/issue-51-logo.md)

## Words used below

- **SVG:** a picture written as shapes, so it is sharp at every size.
- **Gradient:** one colour that slowly turns into another. In an SVG each gradient has a name, which must be the only one of its kind on the page.

## What was already decided

- The logo is part of the theme, which stays as it is (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).

## The change

### The same drawing

`Logo` has the shapes, colours, sizes and text of the first version. The test draws both and compares them.

### The mistake that is gone

Every logo used the same names for its gradients. A page shows two or three: one for phones, one for computers, one in the footer.
All of them took their colours from the first. Where that one was hidden, the others could lose their colours.
Now each logo has names of its own.

### Icons

| File | Where it shows | Where it comes from |
|---|---|---|
| `icon.svg` | Browser tab | The first version's `favicon.svg`, unchanged |
| `apple-icon.png` | Home screen of an iPhone | The first version's `logo192.svg` as a picture of 180 by 180, with white corners |

iPhones do not read SVG files here, so the first version's icon never appeared there.

### Left out on purpose

`LogoIcon`, a second drawing in slightly other colours. No page of the first version used it. The icon files above keep its colours.

## What later tickets must do

- **E09-14:** place the logo in the header and the footer, inside a link named "PolluxKart home".
- **E19-06:** the tests read two more files in `legacy/`, `Logo.jsx` and `favicon.svg`. Move them next to the tests before that folder goes.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "The logo and the icons". The owner can change them.

1. **Is the logo covered by "don't change any color or theme"?** Yes.
2. **Which icon for the browser tab?** The existing file.
3. **What do screen readers say?** "PolluxKart home" for the link, "PolluxKart" for an icon alone.
