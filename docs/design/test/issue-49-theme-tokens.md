# Test plan: E02-02 Theme tokens in Tailwind v4

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #49 (E02-02).
Design: [../low-level/issue-49-theme-tokens.md](../low-level/issue-49-theme-tokens.md)

## How these run

`pnpm test` in `web/`. `theme.test.ts` reads the first version's files and asks Tailwind what it makes of each class.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Every variable of the light and the dark block | The same value as in the first version |
| T1.2 | Every colour, corner, shadow, gradient and animation as a class | Gives the first version's value |
| T1.3 | `bg-white`, `text-gray-500`, `shadow-2xl` and others outside the theme | No effect |
| T2.1 | The built website | Has both fonts, uses Inter for text, and never mentions Google's servers |
| T2.2 | The built website | The dark values are not switched on |
| T3.1 | A page with Tailwind's colours, a colour by value, a size in brackets, or `dark:` | Refused by `pnpm lint` |
| T3.2 | A page with the theme's own classes | Accepted |

## Tried by hand, 2026-12-20

A temporary page with every colour, in Chrome:

| Case | Result |
|---|---|
| Headings and text | Space Grotesk and Inter, also for the rupee sign. All requests went to our own address |
| Colours, corners, glow | The first version's values |
| The device asks for less movement | The endless animation and the lifting stop |

## Found by these tests

Text would have appeared in the device's own font. Tailwind did not publish the variable that the page style pointed at, and nothing said so.
