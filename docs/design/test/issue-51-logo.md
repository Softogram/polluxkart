# Test plan: E02-04 Logo and icons

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed. G1.1, G1.2, G2.1 and G2.2 are SUPERSEDED (2026-12-24) by the power p of #354: [issue-354-logo.md](issue-354-logo.md).**
Ticket: #51 (E02-04).
Design: [../low-level/issue-51-logo.md](../low-level/issue-51-logo.md)

## How these run

`pnpm test` in `web/`. `Logo.test.tsx` draws the first version's own component next to the new one.

| Id | Case | Expected |
|---|---|---|
| G1.1 | All four sizes, with and without text | The same drawing as in the first version |
| G1.2 | Two logos on one page | Each uses only gradients of its own |
| G1.3 | What a screen reader gets | "PolluxKart" once, with or without the text |
| G2.1 | The icon of the browser tab | The first version's file, byte for byte |
| G2.2 | The icon for iPhones | A PNG picture |

Looked at by hand, 2026-12-20: the picture for iPhones shows the shop's icon, with white corners.
