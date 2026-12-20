# E02-05 Loading, empty, no matches, error

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/components/states/`. Waiting for review.**
Ticket: #52 (E02-05), part of epic #12.
Test plan: [../test/issue-52-list-states.md](../test/issue-52-list-states.md)

## Words used below

- **Component:** a piece of a page that is written once and used in many places.
- **Screen reader:** a program that reads a page aloud, for people who cannot see it.
- **Request id:** a code that one request carries through the website and the API, so that its log lines can be found (#62).

## What was already decided

- Colours, fonts and theme stay as they are (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- The store is rebuilt because, among other things, the first version showed products that did not exist (owner decision, 2026-09-13).

## The change

| Component | When | What it offers |
|---|---|---|
| `Loading` with `Skeleton` | Content is on its way | Grey boxes as large as the content, so that nothing jumps |
| `Empty` | Nothing exists yet | One way on, such as "Continue shopping" |
| `NoMatches` | The filters leave nothing | The filters by name, and "Clear filters" |
| `Failed` | Something went wrong | What happened, "Try again", and a reference |

They look like the empty cart of the first version: a round sign, a heading, a sentence and a button.

`Empty` and `NoMatches` are separate on purpose. "We have no phones yet" and "no phone matches your filters" lead to different places.

"Try again" lets the server build the page again. A page can pass its own action instead.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two presses on "Try again" | The second does nothing while the first is being worked on |
| The connection is gone, so no request has an id | The reference is left out |
| Only one tab is empty | The page has to say which, in the title: "No delivered orders" |

## What later tickets must do

- **E04-03 (#71):** the sentences for each error.
- **Each page ticket:** its own titles, and grey boxes in the size of its content.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "When there is nothing to show". The owner can change them.

1. **Do shoppers see the request id?** Yes, as "Reference".
2. **Who approves the words?** The general ones here, the others in each page's ticket.
3. **The sentence for a lost connection?** As proposed. It is built in E04-03.
4. **Does a page try again by itself?** No.
