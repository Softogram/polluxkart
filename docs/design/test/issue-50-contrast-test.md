# Test plan: E02-03 Automated contrast test

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #50 (E02-03).
Design: [../low-level/issue-50-contrast-test.md](../low-level/issue-50-contrast-test.md)

## How these run

`pnpm test` in `web/`.

| Id | Case | Expected |
|---|---|---|
| K1.1 | Eight pairs measured by hand for the design system | The same numbers, to two decimals |
| K1.2 | Class lists with one pair, a pair under the mouse pointer, a see-through background, and no pair | Found, or not |
| K2.1 | Every listed pair | Enough contrast |
| K2.2 | The faint pairs of the first version | Still too low, so the list stays honest |
| K2.3 | Every pair in the code | Is in one of the two lists |

## Tried by hand, 2026-12-20

| Case | Result |
|---|---|
| A component with teal text on lime | K2.3 fails, and names the pair and the file |
| `muted-foreground` made lighter in the theme | K2.1 and K1.1 fail, with the numbers |
