# Test plan: E04-03 What a shopper reads when something fails

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #71 (E04-03).
Design: [../low-level/issue-71-api-error-mapping-and-screens.md](../low-level/issue-71-api-error-mapping-and-screens.md)

## How these run

`pnpm test` in `web/`. The rows E5 build and start the real website, with a small stand-in for the API.

| Id | Case | Expected |
|---|---|---|
| E1.1 | Every code in the API's description | Has a sentence without code, number or technical word |
| E1.2 | An unknown code, or an error of our own code | The general sentence |
| E1.3 | No answer, in the browser and on our server | Only the browser's sentence speaks of the shopper's connection |
| E2.1 | Mistakes in a form | Each on its field, also one inside the address |
| E2.2 | A mistake for no field, an unknown one, or none named | Never dropped |
| E3.1 | The way back after signing in | Keeps the whole address |
| E3.2 | Twelve ways to write another website or nonsense | All lead to our front page |
| E4.1 | A page without its data | Sentence and reference. In the log only when it is our fault |
| E4.2 | Signed out, and not found | To the sign-in page with the way back, and to the not-found page |
| E4.3 | Something that is not an error of the API | Is passed on |
| E5.1 | An unknown address | Status 404, our page, and not for search engines |
| E5.2 | Signed out, on the real website | Sent to `/login?next=%2Faccount` |
| E5.3 | The API is gone | `/account` says so with a reference. The front page still works |

## Tried by hand, 2026-12-20

In Chrome, with the built website:

| Case | Result |
|---|---|
| A page that breaks | Status 500, our screen, and the same number on the screen and in the log. The browser got no detail |
| The frame around every page breaks | The same screen, with our fonts and colours |
| "Try again" after the API came back | The page shows its content, without loading everything again |
| "No matches" and grey boxes (#52) | Look like the first version |
