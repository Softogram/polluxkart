# Test plan: E07-08 The first admin

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #98 (E07-08).
Design: [../low-level/issue-98-first-admin.md](../low-level/issue-98-first-admin.md)

## How these run

T1 runs the real program with the command, over a real PostgreSQL (`make ci-api`).
T2 runs `make admin` against the whole shop in containers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | The command, for somebody who is signed in on two devices | An admin with the same password, no session, one entry by `OPERATOR` in the audit log. One line in the log, without the address |
| T1.2 | The same again | Nothing changes, and it says so |
| T1.3 | An address without an account | Refused, and no account is created |
| T1.4 | A disabled account | Refused |
| T1.5 | No address, two addresses, or a misspelled command | Refused, and the message repeats no address |
| T1.6 | The command runs next to a shop that is open and uses the port | It works, and runs no jobs |
| T1.7 | Which classes can make an admin | The command and its service, and no other |
| T1.8 | Somebody registers and sends `"role": "ADMIN"` along | A customer |
| T1.9 | A stop while a listener has work and its thread has not started, has started, starts another one, fails, or never ends | It waits for all of them, and at most as long as the setting says |
| T2.1 | `make admin`, before and after there is an account | Refused, and then done |
| T2.2 | `make admin` without an address | It says what to type, and starts nothing |

## Seen failing

Sixteen mistakes were put into the code, one at a time. Fourteen made at least one test fail. Among them:

- the sessions of the new admin stay open;
- the audit log gets no entry;
- everybody becomes an admin;
- a disabled account becomes one too;
- the command prints the address;
- a missing account looks like success;
- a stop waits only for listeners whose thread runs, or waits for ever.

Two were not noticed at first: the command ran the jobs of the shop, and it opened a second web server. T1.6 checks both now.

T1.9 comes from a test run on a busy computer: the entry in the audit log was missing when the command had ended.
Spring waits only for listeners whose thread has started. `ListenerShutdown` counts them itself now.
