# Test plan: E07-04 A new password by email

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #94 (E07-04).
Design: [../low-level/issue-94-password-reset.md](../low-level/issue-94-password-reset.md)

## How these run

T1 runs with `make ci-api`, through real HTTP over a real PostgreSQL, with a clock that the test moves. T2 runs with `make ci-web`, and T3 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Ask, and choose a new password with the link | The new one works and the old one does not. Every session of the account has ended, and none began. Another account is untouched |
| T1.2 | After that | The owner gets an email about it |
| T1.3 | Ask with a known and an unknown address, while no email can be written | The same answer, and the same work in the database. Only the known one gets an email |
| T1.4 | A disabled account | No email |
| T1.5 | A link twice, another link of the same account, one after 30 minutes, a changed one | `link_expired`, and nothing changes |
| T1.6 | One link twice, or two links, at the same moment, ten times | Exactly one wins each time |
| T1.7 | Passwords that are too short, empty, common or the address itself | Refused, and the link goes on working |
| T1.8 | A fourth request for one address in an hour, with and without an account; a 21st from one connection | `rate_limited` |
| T1.9 | 101 links from one connection in 15 minutes | `rate_limited` |
| T1.10 | The rows in the database | Neither the secret of the link nor the address |
| T1.11 | Two people ask at the same moment | Both are answered, and each gets an email |
| T1.12 | The event about a changed password comes twice | One email |
| T1.13 | Links that nobody used | Deleted once they are over |
| T1.14 | After every one of these | No token, address or password is in any log line |
| T1.15 | The texts of both emails | The link, the time in India, and what to do if it was somebody else |
| T2.1 | Ask for a link, again, and for another address | The page never claims that there is an account |
| T2.2 | Choose a password: done, too common, link over, no secret in the address | What the design says, with the focus in the right place |
| T2.3 | Both pages | Not in search engines. A password never gets into the address |
| T3.1 | Phone, iPhone and laptop: the whole way, with the real email, while a stranger is signed in | The stranger lands on the sign-in page. The new password works. axe finds nothing |

## Seen failing

Twenty-one mistakes were put into the code, one at a time, such as:

- other sessions, or other links, go on after a reset;
- two requests with one link both win;
- nothing is written for an unknown address, so the answer comes sooner;
- the password of everybody is changed.

Twenty made a test fail at once. "A link never ends" did not, because the time was checked in two places. The second check was superfluous and is gone, and now a test fails.

## Not covered

- The gap that the design describes: signing in with the old password in the moment of the change.
- The time that an answer takes is measured by hand and not in `make ci`, because such a test would fail now and then for no reason. T1.3 checks the cause instead.
