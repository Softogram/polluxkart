# Test plan: E02-05 Loading, empty, no matches, error

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #52 (E02-05).
Design: [../low-level/issue-52-list-states.md](../low-level/issue-52-list-states.md)

## How these run

`pnpm test` in `web/`. `states.test.tsx` finds everything the way a screen reader does: by its role and its name.

| Id | Case | Expected |
|---|---|---|
| S1.1 | Loading | Read out as busy, with what is coming. The grey boxes are not read out |
| S2.1 | Empty | A heading, and a link that leads on |
| S3.1 | No matches | Another heading, every filter by name, and a link without the filters |
| S4.1 | Error with and without a request id | The sentence is read out at once. The reference shows only if there is one |
| S4.2 | One press on "Try again" | The server is asked once, and never without a press |
| S4.3 | Two presses with an action of the page's own | The action runs once. The button works again afterwards |

The look and a real retry are tried in a browser with E04-03 (#71), which has the first page that can fail.
