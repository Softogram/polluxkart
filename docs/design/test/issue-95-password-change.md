# Test plan: E07-05 Changing the password

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #95 (E07-05).
Design: [../low-level/issue-95-password-change.md](../low-level/issue-95-password-change.md)

## How these run

T1 runs with `make ci-api`, through real HTTP over a real PostgreSQL. T2 runs with `make ci-web`, and T3 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Change the password on one of two devices | The new one works and the old one does not. This device stays signed in, and its old cookie is worth nothing. The other device is signed out. Another shopper is not |
| T1.2 | After that | The owner gets an email |
| T1.3 | A link to a new password that was asked for before | `link_expired` |
| T1.4 | A wrong current password, or a new one that is too short, common or the address | Refused, and everything stays as it is |
| T1.5 | Without being signed in | 401 |
| T1.6 | An eleventh try in 15 minutes | `rate_limited`, also with the right password and on another device. Another shopper is not |
| T1.7 | Two changes at the same moment, ten times | Exactly one wins each time, and only its device stays signed in |
| T1.8 | After every one of these | No token, address or password is in any log line |
| T2.1 | Change it on the page | It says so, the fields are empty, and the list of devices is loaded again |
| T2.2 | A wrong current password, and one that is easy to guess | Each at its own field, which gets the focus |
| T2.3 | A mistake after a success | The old news is gone |
| T3.1 | Phone, iPhone and laptop: a wrong try, the change, signing out and in again, while a second device is signed in | The second device lands on the sign-in page. axe finds nothing |

## Seen failing

Thirteen mistakes were put into the code, one at a time, and each makes at least one test fail. Among them:

- the current password is not checked;
- the second of two changes wins;
- old links go on working;
- the limit counts everybody together;
- this device is signed out too.

T3.1 failed now and then on the iPhone at first. It left the page while the list of devices was still being loaded again. Now it waits for the list, and passed 40 times in a row.

## Still open

The browser test about a lost phone (#93) failed once: for a moment, the page had no title. It passed 180 times after that, and we do not know the reason. The tests now report the browser's own errors before they look at the page, so the next time will tell more.
