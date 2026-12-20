# Test plan: E07-06 Sign in with Google and account linking

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed. The real Google was never asked.**
Ticket: #96 (E07-06).
Design: [../low-level/issue-96-google-sign-in.md](../low-level/issue-96-google-sign-in.md)

## How these run

T1 and T2 run with `make ci-api`, through real HTTP over a real PostgreSQL and a stand-in for Google in a container. T3 runs with `make ci-web`, and T4 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | The first time, and again on another device | One account without a password, one `UserRegistered`, both devices signed in |
| T1.2 | The same person with another address, which belongs to another account here | Their own account |
| T1.3 | An `@gmail.com` address that has an account with a password | Linked, also when written in capitals. The password still works |
| T1.4 | An account at `example.com`, `notgmail.com` or `gmail.com.example` | `google_not_linked`, and nobody is signed in. When Google says that it handles the emails of that organisation, it is linked |
| T1.5 | Somebody else was first with the address. Its owner chooses a password with the link by email | The other one is signed out, and Google no longer opens the account for them |
| T1.6 | Another person at Google, with an `@gmail.com` address that is linked | They take the place of the first |
| T1.7 | Google has not confirmed the address, says nothing about it, or sends something that is no address | `google_email_unconfirmed`, and no account |
| T1.8 | The state, the nonce or the PKCE challenge was changed on the way | `google_failed`, and no account |
| T1.9 | A link back from Google, opened in a browser that never left, or left for another visit | `google_failed`. In the right browser the same link works |
| T1.10 | The same code twice, with the same cookies | Only the first is signed in |
| T1.11 | The cookie of the visit | Closed to scripts, only with HTTPS, 10 minutes, and gone after the return |
| T1.12 | What we ask Google for | The address only, the choice of the account, and to come back to our address |
| T1.13 | Ten values of `next`, five of them other websites in disguise | Pages of ours as they are, and the front page for everything else |
| T1.14 | "Cancel" at Google | The sign-in page, with `next` and without a message |
| T1.15 | A disabled account, and an admin | `google_failed`, and not linked |
| T1.16 | A registration that waits for its link | The link is worth nothing any more, and what they had entered is deleted |
| T1.17 | A password for an account without one, at the sign-in page and on "Security" | Refused, after as much slow work as for any other |
| T1.18 | Two first visits at the same moment, ten times | One account, both signed in |
| T1.19 | More than 100 tries from one connection in 15 minutes | `rate_limited`, and it works again later |
| T1.20 | After every one of these | No address, number at Google, code or nonce is in any log line |
| T2.1 | A statement with another signature, sender or shop | `google_failed` |
| T2.2 | Google cannot be reached, for the code or the keys, or never answers | `google_failed`, in less than 9 seconds |
| T2.3 | A setting is missing, or an address has no HTTPS | The API does not start and names it |
| T3.1 | The sign-in page with a page of ours, another website, or two pages in its address | The link to Google takes a page of ours along |
| T3.2 | The sign-in page with a problem in its address | Our sentence for it. Words that somebody wrote there are never shown |
| T3.3 | "Security" with and without a password | The form, or the link by email |
| T4.1 | Phone, iPhone and laptop: first visit, "Security", sign out, and again from "Create your account" | The same account. axe finds nothing |
| T4.2 | The same three, with an address that Google has not confirmed | The page says so |

## Seen failing

Thirty-one mistakes were put into the code, one at a time. Twenty-nine made at least one test fail. Among them:

- the state or the nonce is not compared, or the statement may be for another shop;
- an address that Google has not confirmed is taken;
- every address counts as one that Google handles, or `notgmail.com` does;
- a disabled account or an admin gets in;
- Google still opens an account after its owner chose a password by email;
- the answer is quicker for an account without a password;
- the page in `next` may belong to another website;
- a call to Google waits for ever.

One was not noticed at first: the waiting registration stayed in the table, although its link no longer worked. T1.16 checks that now.
Another one showed that a line of code did nothing, and it is gone.

## Not tested

- The real Google. #90 creates the registration, and then somebody signs in on staging once by hand.
- The button next to Google's rules, which only Google can judge.
