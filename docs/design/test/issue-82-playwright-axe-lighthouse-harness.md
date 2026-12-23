# Test plan: E05-06 The shop in real browsers

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #82 (E05-06).
Design: [../low-level/issue-82-playwright-axe-lighthouse-harness.md](../low-level/issue-82-playwright-axe-lighthouse-harness.md)

## How these run

T1 runs with `make ci-e2e`, in all three browsers. T2 runs with `make ci-web`. T3 was tried by hand.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Every page that exists, and one that does not | Has its heading, and nothing to complain about |
| T1.2 | A picture without a text, or text that is too faint | Noticed |
| T1.3 | A button of 30 pixels, or a page twice as wide as the screen | Noticed |
| T1.4 | Teal text on white, one of the four faint pairs that #48 left open. White on teal was let through until the owner chose dark text on teal (2026-12-23), and is noticed since, in T1.2 | Let through |
| T1.5 | A script from another website, or a program that fails | Noticed |
| T1.6 | The speed of the front page | Within the limits |
| T2.1 | A browser test with `skip`, `only`, `fixme` or a fixed waiting time | Refused by `pnpm lint` |
| T2.2 | A message that fills the whole page, and one inside a page | A main heading, and one below it |
| T3.1 | A page that keeps the phone busy | Refused: 1,242 of 200 milliseconds allowed, and a score of 76 |
| T3.2 | A page that forbids search engines | Refused |
| T3.3 | `/` and `/account` while the API is stopped | "That did not work" with a main heading, and nothing from axe |
| T3.4 | All tests twice in a row on one shop | Pass both times |

## Not covered

- Firefox.
- The workflow has not run on GitHub yet, because GitHub Actions does not start at the moment.
