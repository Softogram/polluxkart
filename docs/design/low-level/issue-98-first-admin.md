# E07-08 The first admin

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/app/` and `api/identity/`. Waiting for review.**
Ticket: #98 (E07-08), part of epic #17.
Test plan: [../test/issue-98-first-admin.md](../test/issue-98-first-admin.md)

## Words used below

- **Admin:** somebody who runs the shop and may use the admin area.
- **Command:** something that a person types on the server itself. It has no web address.
- **Session:** what keeps a browser signed in.

## Why

The first version had a web address that created the first admin. Its key stood in the code, so everybody could read it.

## The change

The person creates an account on the website first, as every shopper does. Then somebody with access to the server runs:

```
java -jar app.jar make-admin priya@example.com
```

On the local shop, this is `make admin EMAIL=priya@example.com`. How to run it on a server is in the [runbook](../../platform/runbook.md), "Make somebody an admin".

| The account | What happens | What it says |
|---|---|---|
| Exists | It becomes an admin, all its sessions end, and the audit log gets an entry by `OPERATOR` | Done. They are signed out everywhere, and an admin when they sign in again. |
| Is an admin already | Nothing | Nothing has changed, because they are an admin already. |
| Does not exist, or is disabled | Nothing | No account has this address. They have to create one first |

The command is the same program as the shop. It does its work next to the one that is open, answers no visitor and runs no jobs.
It says this in one line of the log, as every other part of the shop does. The line has no address in it, because logs are kept.

### Why it creates no account

The plan was that the command creates the account and sends a link to choose a password. This way is better:

- **A typing mistake harms nobody.** With the plan, a stranger with the mistyped address would have got the link, and with it the admin area.
- The address is confirmed, and only the owner of the account knows the password. Nobody types one into a terminal.
- It works without emails, for example when the mail service has a problem.

### No web address can do this

Two classes can make an admin, the command and the service that it calls. A test fails when a third one tries.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The address is written with other capital letters | The same account |
| The command is stopped in the middle | Either everything is done or nothing. If the entry in the audit log is missing, the open shop writes it some minutes later |
| The database does not answer | The command fails, and nothing has changed |
| Somebody used Google and has no password | They choose one with "Forgot your password?", because admins cannot use Google |
| A typing mistake hits another shopper's address | That shopper would be an admin. So check the address, and see who became one in the audit log |

## What later tickets must do

- **#97 (admin codes):** the way into the admin area, and a command for an admin who lost their phone. Done.
- **#87 (E06-05, the servers):** the runbook names the compose file of the server.
- **E16-05 (users):** one admin makes another one an admin on a page, or takes the right away. It has to go through `Admins` too. **Revised 2026-12-21:** no page does; `remove-admin` on the server takes the right away (#164).

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How somebody becomes an admin". The owner can change them.

1. **Who are the admins at launch?** Only the owner can say. The addresses never go into this repository.
2. **Does the command work when there is an admin already?** Yes. It is the way back in when every admin is locked out. Whoever can run it can change the database anyway.
3. **How do they get a password?** They have one, because they create the account themselves.
4. **On staging too?** Yes, the same command.
