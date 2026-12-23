# E02-06 Buttons, links, badges and form fields

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/components/ui/`. Waiting for review.**
Ticket: #53 (E02-06), part of epic #12.
Test plan: [../test/issue-53-base-components.md](../test/issue-53-base-components.md)

## Words used below

- **Component:** a piece of a page that is written once and used in many places.
- **Focus:** where the keyboard is at the moment. A ring shows it.
- **Screen reader:** a program that reads a page aloud, for people who cannot see it.

## What was already decided

- Colours, fonts and theme stay as they are (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- The five colour pairs that are too faint stay until the owner answers #48 (delegated choice, 2026-12-20).

## The change

| Component | For |
|---|---|
| `Button` | Anything that does something. `pending` shows that it is being worked on, and takes no second press |
| `buttonStyle()` | A link that looks like a button |
| `TextLink` | A link inside a text |
| `Badge` | A short word with a colour, such as "Delivered" |
| `Field` with `Input`, `Textarea` or `Select` | A form field with its label, hint and error |
| `Checkbox`, `Radio` | One choice. The whole line can be pressed |
| `FormAlert` | A mistake that belongs to no single field |
| `ConfirmDialog` | The question before something that cannot be undone |

### The browser's own elements

Lists, boxes and the dialog are the ones every browser has.
They work with keyboard and screen reader without code of ours, and a phone shows the list its owner knows.

The dialog keeps the keyboard inside, closes with Escape, and gives the focus back to the button that opened it. All of that comes from the browser.
"Go back" comes first, so that Enter does no harm.

### One focus ring

`globals.css` gives the same ring to everything that can have the focus. No component can forget it.

### Where a look can be changed

Each colour pair stands in one place, at the top of `Button.tsx` or `Badge.tsx`.
When the owner answers #48, one line changes.
**2026-12-23:** the owner chose dark text on teal, and one line of each changed ([issue-48-dark-text-on-teal.md](issue-48-dark-text-on-teal.md)).

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two presses on "Place order" | The second does nothing while the first is being worked on |
| A button inside a form | Sends the form only when it has `type="submit"` |
| Two fields with the same label on one page | Each label belongs to its own field |
| Escape while the dialog's answer is being worked on | Nothing, so the result is not missed |

## What later tickets must do

- **E04-03 (#71):** put the API's field errors into `error`, and the others into `FormAlert`.
- **E05-06:** the checks for accessibility on real pages.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Buttons, links, badges and form fields". The owner can change them.

1. **Larger controls than in the first version?** Yes, 44 pixels.
2. **Every old button style?** No, only those that new pages use.
3. **Are links underlined?** Inside a text, always.
