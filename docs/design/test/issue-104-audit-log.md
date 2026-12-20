# Test plan: E08-04 Audit log

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #104 (E08-04).
Design: [../low-level/issue-104-audit-log.md](../low-level/issue-104-audit-log.md)

## How these run

All of them run with `make ci-api`, over a real PostgreSQL, with the rights that the running shop has. T2 goes through real HTTP.

| Id | Case | Expected |
|---|---|---|
| T1.1 | An entry with everything in it | Every value is in the table, with the request id of whoever caused it |
| T1.2 | The change is undone | No entry |
| T1.3 | The same entry arrives twice | Written once |
| T1.4 | The shop changes, deletes or empties the table, or changes its rules | The database refuses each |
| T1.5 | An admin without a user, or a job with one | Refused before it is written |
| T1.6 | An event of ours without a transaction | Refused at once |
| T1.7 | The contract of `audit` is sent through JSON and back | Nothing is lost |
| T1.8 | The program is paused and goes on, as Spring does between two classes of tests | An event is still delivered |
| T2.1 | Change the password, as a customer and as an admin | One `USER_PASSWORD_CHANGED` with the right kind of person, about that account, with the request id of the answer |
| T2.2 | A refused change of the password | No entry |
| T2.3 | A new password with a link | `USER_PASSWORD_RESET` by a stranger |
| T2.4 | Sign out one device, and all others | One entry each, and none when there is no such device |
| T2.5 | Sign in with Google to an account that existed, twice | `USER_LINKED_TO_GOOGLE` once. None for a new account |
| T2.6 | Fifteen wrong tries for one address, and again an hour later | Two entries `USER_SIGN_IN_BLOCKED` |
| T2.7 | The same for an address without an account | The same, without a subject |
| T2.8 | Eleven wrong tries for each of two addresses | An entry for each |

What happens when the server stops between the change and the entry is tested for all events (#68, `EventsAcrossRestartsTest`).

## Seen failing

Seventeen mistakes were put into the code, one at a time. Sixteen made at least one test fail. Among them:

- the shop may change or delete entries;
- an entry that arrives twice is written twice;
- an event without a transaction is let through;
- an entry has no request id, or the wrong kind of person;
- an action leaves no entry;
- each refused try leaves an entry.

One was not noticed at first: only one blocked address an hour was written down, for all addresses together. T2.8 checks that now.

T1.8 comes from the first full run. Some entries never arrived there, although the same tests passed alone.
Spring had paused the program between two classes of tests, and `ListenerShutdown` (#68) had closed the listeners for good. It only waits for them now, and closes nothing.
The shop itself is never paused, so this only ever concerned tests.
