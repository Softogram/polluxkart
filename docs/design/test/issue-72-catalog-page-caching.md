# Test plan: E04-04 Fast catalog pages that never show an old price

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #72 (E04-04).
Design: [../low-level/issue-72-catalog-page-caching.md](../low-level/issue-72-catalog-page-caching.md)

## How these run

`pnpm test` in `web/`. The rows K3 build and start the real website, with a small stand-in for the API that counts its calls.

| Id | Case | Expected |
|---|---|---|
| K1.1 | A catalog question with a cookie in it | The API never sees the cookie |
| K1.2 | The question itself | Carries its tags and the five minutes |
| K1.3 | Tags, real and made up | Only the five kinds are known |
| K2.1 | A reported change | Every tag in it is forgotten at once |
| K2.2 | Seven callers without the right secret | Refused, and nothing is forgotten |
| K2.3 | Nine reports that are broken, empty, too long or half right | Refused as a whole |
| K3.1 | Two visitors with different cookies | One question to the API, without a cookie |
| K3.2 | A report with the wrong secret, then with the right one | Only the second makes the website ask again |
| K3.3 | The API goes away | The page still shows. After a reported change it shows the error page |
| K3.4 | Building the website without the API | Works |
| K3.5 | No secret, or a short one | The website does not start, and says why |
| K4.1 | The same filters in another order | The same text |
| K4.2 | Empty, repeated, usual and unknown filters | Left out |

## Tried by hand, 2026-12-20

With the built website, and two seconds in place of the five minutes:

| Case | Result |
|---|---|
| The time is over | The next visitor still got the old answer, and the one after that the new one |
| The time is over, and the API is gone | The page went on showing the last answer |
