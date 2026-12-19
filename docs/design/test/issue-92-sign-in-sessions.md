# Test plan: E07-02 Signing in, staying signed in, and signing out

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #92 (E07-02).
Design: [../low-level/issue-92-sign-in-sessions.md](../low-level/issue-92-sign-in-sessions.md)

## How these run

T1 runs with `make ci-api`, through real HTTP over a real PostgreSQL, with a clock that the test moves. T2 runs with `make ci-web`, and T3 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Sign in with the right password | The cookie with all its settings, and `/me` knows who it is |
| T1.2 | Read the database | It does not hold what the cookie holds |
| T1.3 | A wrong password, and an unknown address | The same answer after the same slow work, and no session |
| T1.4 | The address in other capitals | Works |
| T1.5 | No visit for 30 days | Signed out. One second less, and not |
| T1.6 | A visit every 20 days | Signed in until day 180, and then out |
| T1.7 | Many requests within a minute | The last use is written down once |
| T1.8 | Disable the account, or change its role | It counts from the next request on, and a disabled account cannot sign in |
| T1.9 | Sign out | The cookie is deleted, the old token is refused, and another browser stays signed in. Once more does no harm |
| T1.10 | Sign in with a cookie that a stranger planted, and twice in one browser | Always a new token, and one session |
| T1.11 | Empty and made-up cookies | A stranger like any other. Open addresses still answer |
| T1.12 | An 11th try for one address within 15 minutes, in any capitals | 429 with `Retry-After`, also with the right password. It works again after that time |
| T1.13 | A 101st try from one connection, each for another address | 429, and somebody else can still sign in |
| T1.14 | Missing and malformed input | Refused, with the field and the reason |
| T1.15 | Sign in or out without proof that it comes from our pages | `csrf_invalid` |
| T1.16 | A shopper opens an admin address | `forbidden`, and the log says who |
| T1.17 | The cleanup runs | It deletes what is over by either limit, and nothing else |
| T1.18 | Confirm a new address | Signed in at once |
| T1.19 | Ask with a cookie while the database is gone | `service_unavailable` |
| T1.20 | Any request of somebody signed in | Leaves the CSRF cookie alone |
| T1.21 | After every one of these | Neither address, password nor token is in any log line |
| T2.1 | Sign in with and without `next`, and with an address elsewhere | Goes on to the page, to the front page, and to the front page |
| T2.2 | 14 ways to write another website into `next` | All lead to the front page |
| T2.3 | A refusal | One message that does not say which of the two was wrong |
| T2.4 | Signing out fails | The page says that they are still signed in |
| T2.5 | `/account` signed in, and signed out | The address of the visitor's own account, and the sign-in page that leads back |
| T3.1 | Phone, iPhone and laptop: sign out, press the back button twice | The account does not come back |
| T3.2 | Then a wrong password, then the right one | The message, then the page that was asked for. axe finds nothing on the way |
| T3.3 | Register, and open `/account` without signing in | It shows the new address |

## Seen failing

Twenty-eight mistakes were put into the code, one at a time, and each makes at least one test fail. Among them:

- one of the two limits is missing, when asking or when cleaning up;
- a disabled account stays signed in;
- signing out deletes only the cookie, and the session goes on;
- the session that was there before signing in goes on;
- an unknown address answers faster;
- the token can be read in the database;
- the limit counts `PRIYA@example.com` and `priya@example.com` apart;
- a failed sign-out looks as if it had worked;
- `next` leads to another website.

One went unnoticed at first: the cleanup forgot the 180 days. T1.17 covers both limits now.

T1.20 failed by itself at first, and T2.2 did after two more addresses were added. Both are in the design under "Two faults found on the way".

## Not covered

- Whether a person could measure the difference between an unknown address and a wrong password. Both do the same slow work, and a test that measures time would fail now and then without a reason.
- The limits of 30 and 180 days in a real browser. The tests move the server's clock, and a browser's clock stays where it is.
