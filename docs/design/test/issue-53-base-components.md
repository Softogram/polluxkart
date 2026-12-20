# Test plan: E02-06 Buttons, links, badges and form fields

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #53 (E02-06).
Design: [../low-level/issue-53-base-components.md](../low-level/issue-53-base-components.md)

## How these run

`pnpm test` in `web/`. `ui.test.tsx` finds each component the way a screen reader does: by its role and its name.

| Id | Case | Expected |
|---|---|---|
| U1.1 | A button, with the keyboard, inside a form | Works with Enter and the space bar, and does not send the form |
| U1.2 | A press while the first is being worked on | Nothing happens |
| U2.1 | A link in a text | A real link with the right address. One to an unknown address fails the type check |
| U3.1 | Field with input, text area and list | Has its label as its name |
| U3.2 | A hint and an error | Both are read out with the field, and it is marked as wrong |
| U3.3 | Two fields with the same label | Each label belongs to its own |
| U4.1 | Checkbox and radio | Start empty, and the whole line can be pressed |
| U5.1 | A mistake without a field | Is read out as soon as it appears |
| U6.1 | The dialog | Has a name and says what will happen, with the harmless answer first |
| U6.2 | Both answers, and Escape | The page hears of each. Nothing is lost while it works |
| U7.1 | Every colour pair used here | Listed and measured (#50) |

## Tried by hand, 2026-12-20

In Chrome, at the width of a phone, on a temporary page with every component:

| Case | Result |
|---|---|
| Size of every button and field | At least 44 by 44 pixels, and nothing sticks out sideways |
| The Tab key | A teal ring shows where the keyboard is |
| The dialog | Opens with the focus on "Go back". Escape closes it, and the focus returns to the button that opened it |
