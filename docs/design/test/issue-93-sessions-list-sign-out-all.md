# Test plan: E07-03 Where somebody is signed in

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #93 (E07-03).
Design: [../low-level/issue-93-sessions-list-sign-out-all.md](../low-level/issue-93-sessions-list-sign-out-all.md)

## How these run

T1 runs with `make ci-api`, through real HTTP over a real PostgreSQL. T2 runs with `make ci-web`, and T3 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Sign in on two devices and read the list on one | Both, this one first, with exactly the five fields of the design |
| T1.2 | A session that is over | Not in the list |
| T1.3 | End one of three devices from another | That one is signed out, and the other two are not |
| T1.4 | End the session of another shopper, and one that does not exist | `session_not_found` for both, and nothing changes |
| T1.5 | Sign out everywhere else | All other devices are signed out. This one and other shoppers are not |
| T1.6 | All three without being signed in | 401, and nothing changes |
| T1.7 | What twelve real browsers and programs send | The name that its owner would use, or none |
| T1.8 | After every one of these | No token, address or password is in any log line |
| T2.1 | The list with one and with two devices | This device is marked and has no button. With one device there is no button at all |
| T2.2 | Press either button | It says what was done, the list is loaded again, and the keyboard stays in place |
| T2.3 | The device was signed out already | It says so, and the list is loaded again |
| T2.4 | A time just before midnight in London | The next day, as in India |
| T2.5 | Open the page signed out | The sign-in page, which leads back |
| T3.1 | Phone, iPhone and laptop: sign in on a second device and end it from the first | The second one lands on the sign-in page. axe finds nothing |

## Seen failing

Fourteen mistakes were put into the code, one at a time, and each makes at least one test fail. Among them:

- anybody can end any session;
- "everywhere else" ends this device too, or everybody's;
- the list shows the devices of everybody, or those whose time is over;
- a failure looks as if it had worked;
- times are those of the server.

## Not covered

- Browsers that we do not know. They show the system, or "Unknown browser".
