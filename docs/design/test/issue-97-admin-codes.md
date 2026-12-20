# Test plan: E07-07 Admins enter a code from their phone

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #97 (E07-07).
Design: [../low-level/issue-97-admin-codes.md](../low-level/issue-97-admin-codes.md)

## How these run

T1 tests single classes. T2 goes through real HTTP with a real PostgreSQL and a clock that the test moves. Both run with `make ci-api`.
T3 tests the website with a stand-in for the API (`make ci-web`). T4 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | The test values of RFC 6238, and those of RFC 4648 for the key | The same |
| T1.2 | A code up to 30 seconds early or late, and later than that | Taken, and refused |
| T1.3 | The wrong length, letters, digits of other scripts | Refused |
| T1.4 | What was encrypted: another key, a changed byte, another owner | Refused |
| T2.1 | The first time: start, scan, enter the code | The session is open, has a new secret, and the old one is worth nothing. Neither key nor code is in the log |
| T2.2 | Every real address of the API, with the password only | 403 `totp_required`, except for the three |
| T2.3 | A shopper calls the three, and an address for admins | 403 `forbidden` |
| T2.4 | A wrong code, one from a minute ago, and then the right one | Refused twice, and then in |
| T2.5 | The same code again, or the one before it | Refused. The next one works |
| T2.6 | The same code in two browsers at the same moment | One gets in |
| T2.7 | Six tries, the last one right, another session, and another admin | `rate_limited`, also in the other session, and one entry in the audit log. The other admin does not notice |
| T2.8 | Something that cannot be a code | `validation_failed`, and it is not counted |
| T2.9 | Two starts, also between reading the key and writing down its code | Only the second key counts |
| T2.10 | A start although an app is set up, with and without the code | 409 `authenticator_exists` |
| T2.11 | The table: the key in it, and the row moved to another admin | Encrypted, and worth nothing there |
| T2.12 | An app was set up | One email and one entry in the audit log |
| T2.13 | 30 minutes without a visit, and 12 hours with visits | Signed out. A shopper of the same time is not |
| T2.14 | A new password | A code again, from the same app |
| T2.15 | `forget-authenticator`, twice | The app and the sessions are gone, with one entry. The second time changes nothing |
| T2.16 | The program starts without the encryption key, or with a short one | It refuses, and prints no value |
| T3.1 | The code typed as `123 456` | Sent as six digits, and then the wanted page opens, never another website |
| T3.2 | A wrong code | The sentence stands next to the field |
| T3.3 | Setting up | Picture, link and key appear after the press. A decoder reads the picture |
| T3.4 | `/admin` for a stranger, a half-open admin, an admin and a shopper | The sign-in, the code, the page, and "not found" |
| T4.1 | An admin sets up an app, signs in again the next day, enters an old code and then the next one | It opens. axe, a program that looks for barriers for people with a disability, finds nothing on the way |
| T4.2 | A shopper opens `/admin` and `/login/code` | "Not found", and their account |

## Seen failing

Thirty-two mistakes were put into the code, one at a time. Thirty made at least one test fail. Among them:

- an admin needs no code, or can read their own account before it;
- a code works twice, or an earlier one after a later one;
- an app that is set up is replaced by somebody who has only the password;
- the key is stored as it is, or tied to nobody;
- admins stay signed in as long as shoppers;
- the sessions stay after a lost phone.

Two were not noticed, so two tests were added:

- A code that fits the key before finished the set-up of a new one. It takes two requests at the same moment, and a test asks the table directly now.
- All admins shared one limit, so a stranger could have kept every admin out. T2.7 asks a second admin now.
