# Test plan: E04-05 What a browser may do on our pages

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #73 (E04-05).
Design: [../low-level/issue-73-content-security-policy.md](../low-level/issue-73-content-security-policy.md)

## How these run

`pnpm test` in `web/` builds and starts the real website and asks for its pages.

| Id | Case | Expected |
|---|---|---|
| P1.1 | One page of each group, and one that does not exist | Exactly the policy from the design, without any other company's address |
| P1.2 | Every script inside these pages | Carries the number from the policy |
| P1.3 | Two visits, one with a policy of the visitor's own | Two numbers, and nothing of the visitor's |
| P1.4 | A page that breaks | Has the policy |
| P2.1 | A page, a picture and a missing page | The three other headers, and no word about Next.js |

## Tried by hand, 2026-12-20

In Chrome, with the built website and a temporary page:

| Case | Result |
|---|---|
| Our own button, dialog and picture | Work, and the console stays empty |
| A smuggled script, one on a picture, one in a link | Stopped |
| A smuggled style sheet, and a form to another website | Stopped |
| Loading a script from elsewhere, sending data elsewhere, `eval` | Stopped |
| The last-resort error screen | Shows as before |
| `pnpm dev` | Works, with an empty console |
