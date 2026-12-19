# Test plan: E04-01 Next.js app scaffold

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #69 (E04-01).
Design: [../low-level/issue-69-nextjs-scaffold.md](../low-level/issue-69-nextjs-scaffold.md)

## How these run

`pnpm test` in `web/`. It builds the website with an API address where nothing answers, starts it, and asks for pages.

| Id | Case | Expected |
|---|---|---|
| W1.1 | Build without an API | Works |
| W1.2 | `/`, `/login`, `/account`, `/about`, `/admin` | 200, with the heading already in the page and the language `en-IN` |
| W1.3 | An address without a page, and two of the first version | 404 |
| W1.4 | `/internal/revalidate` | 501 |

## Tried by hand, 2026-12-20

| Case | Result |
|---|---|
| A fresh copy of the repository: `pnpm install --frozen-lockfile`, `pnpm build` | Works, with Node.js 26 from pnpm on a machine that has 24 |
| `pnpm dev` | The same five pages answer, and an unknown address does not |
| A value of unknown type, a link to `/nowhere`, a list entry used without a check | Each fails `pnpm typecheck` and `pnpm build` |
| The word `any` written out | Passes. The lint rules of E04-08 will refuse it |
