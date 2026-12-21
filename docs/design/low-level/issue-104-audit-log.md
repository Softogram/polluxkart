# E08-04 Audit log

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/audit/`, with the first entries from `api/identity/`. Waiting for review.**
Ticket: #104 (E08-04), part of epic #18.
Test plan: [../test/issue-104-audit-log.md](../test/issue-104-audit-log.md)

## Words used below

- **Audit log:** a list of who did what and when, kept for later questions, such as "who changed this price?".
- **Append-only:** one can add to it, and never change or delete.
- **Event:** a note that something happened. One part of the program publishes it and another one reacts. Ours are stored in the database together with the change ([#68](issue-68-durable-events.md)), so a restart loses none.
- **Subject:** what something was done to, for example the account whose password changed.

## What was already decided

- `audit` is a service of its own and depends on no other (owner decision, 2026-12-19, [service-boundaries.md](../high-level/service-boundaries.md), Rule 7).
- The running shop cannot rewrite the audit log (2026-12-19, [decisions.md](../../platform/decisions.md)).

## The change

### How a service writes an entry

In the transaction that makes the change:

```java
events.publishEvent(AuditEntry.now(clock, Actor.admin(admin), AuditedAction.USER_MADE_ADMIN, user));
```

`AuditEntry` belongs to `audit`, which listens to it and writes it down.

| What happens | The result |
|---|---|
| The change is undone | No entry |
| The server stops right after the change | The entry is written after the restart |
| The event arrives twice | One entry, because it has an id |

**This is not what the plan said.** There, each service was to listen to its own event and then call an interface `AuditApi`. That needs an event, a listener and a key for every single action, in eight services. Now it is one line. The direction of the dependencies is the same: every service knows `audit`, and `audit` knows none.

### What an entry says

| Field | Example |
|---|---|
| When | |
| Who | `ADMIN` or `CUSTOMER` with their id, `STRANGER` (nobody was signed in), `SHOP` (a job), `OPERATOR` (a command on the server) |
| What | One of a fixed list, `AuditedAction`, such as `USER_PASSWORD_CHANGED` |
| To what | An id |
| Changes | A list of fields, each with its value before and after |
| Request id | Leads to the log lines |

**Only fields of a fixed list, `AuditedField`, can be written down.** A password or a secret is not on it, so nobody can store one by mistake. The compiler refuses it.

There are no names, email addresses, phone numbers or internet addresses in the log. When a shopper deletes their account (E16-08), the ids stay and lead to nobody.

### Nobody can rewrite it

The shop's role in the database, `pk_app`, has the rights to read and to add, and no other. So even a break-in into the running shop cannot remove its traces from there.
Somebody with the password of `pk_migrator` could. The running shop does not know it (#77).

### The first entries

| Action | When |
|---|---|
| `USER_PASSWORD_CHANGED` | With the current password |
| `USER_PASSWORD_RESET` | With a link by email |
| `USER_LINKED_TO_GOOGLE` | An account that existed is opened with Google for the first time |
| `USER_DEVICES_SIGNED_OUT` | Somebody signs out one or all of their other devices |
| `USER_SIGN_IN_BLOCKED` | More than 10 tries in 15 minutes for one address. At most one entry an hour for each address. Without a subject, the address has no account |

## Events that would be lost

An event that is published without a transaction is stored nowhere, and no listener ever runs. Nobody would notice a missing entry.
So `LostEventGuard` refuses it at once, for every event of ours and not only for the audit log.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The entry cannot be written | It is tried eight times, and then a person is told, as for every event (#68). The change itself stands |
| An entry is written after a restart | It has the time and the request id of the change, and not of the restart |
| Somebody tries to sign in with an address without an account, again and again | An entry without a subject, after the same work as for other addresses. So the time of the answer tells nothing |
| The shop restarts during such an attack | Perhaps a second entry in the same hour |

## What later tickets must do

- **Every ticket with an action of an admin:** its own `AuditedAction`, the fields worth knowing, and a test that the entry is there.
- **#98 (first admin):** `USER_MADE_ADMIN`, by `OPERATOR`. Done.
- **E16-05 (users):** roles and disabled accounts.
- **E16-06 (the page for admins):** the way to read it, with its filters and an index. Nothing reads it before, so nothing is built for that yet.
  Revised 2026-12-21: built in #165, see [issue-165-audit-log-viewer.md](issue-165-audit-log-viewer.md).
- **E18-03 (alarms):** `event_given_up` with the listener `audit.write`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What the audit log keeps". The owner can change them.

1. **How long is it kept?** As long as the invoices. It holds no personal data of its own. Nothing is old enough to be deleted for years, so there is no job for that.
2. **Which personal details?** None, only ids.
3. **After how many failed sign-ins?** When the limit stops them, which is after 10 in 15 minutes.
4. **Is an action missing?** Not for what is built. Each later feature adds its own.
