# E03-05 Validated configuration that fails at boot

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #59 (E03-05), part of epic #13.
Test plan: [../test/issue-59-validated-configuration.md](../test/issue-59-validated-configuration.md)
Depends on: #56 (E03-02).

## Words used below

- **Setting:** a value the program needs from outside, such as the database's address.
- **Environment variable:** a named value a program receives when it starts.
- **Boot:** the moment the program starts.
- **Profile:** in Spring, a named set of settings that can be switched on.
- **Record:** a Java class that only carries data.

## What was already decided

- **Payment keys are kept only locally and, on servers, in a secrets store,** never in git, documents or chat (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- **The repository is public,** so `.env.example` holds nothing real.

## The problem

The first version skipped its payment check whenever a secret was missing.
Anyone could then send a forged "payment received" message ([legacy audit](../../legacy/audit-2026-09.md), section 1.6).
The program must refuse to start instead.

## The change

### Settings are records with rules

| Record | Environment variable | Rule |
|---|---|---|
| `SiteSettings` | `POLLUXKART_SITE_PUBLIC_URL` | Starts with `https://` and has nothing after the name. `http://localhost` is allowed too |
| `DatabaseSettings` | `POLLUXKART_DATABASE_URL` | Starts with `jdbc:postgresql://` and holds no password |
| | `POLLUXKART_DATABASE_APP_PASSWORD` | Present and not blank |
| `MigratorSettings` | `POLLUXKART_DATABASE_MIGRATOR_PASSWORD`, and the address above | Present and not blank |

The two passwords belong to the two database roles that E03-06 creates.
The running shop needs only the first. Only the migrate command reads the second, since E03-06 (#60).
Any service can add a record of its own, named by the configuration class that uses it.

### No defaults and no profiles

The ticket proposed the profiles `local`, `test` and `prod`.
A profile is a switch that changes how strict the program is, and a wrong switch on a server is how checks get skipped.
So there is none.
Every environment sets the same environment variables, and a developer's values come from `.env.example`.

### The startup message names the setting and never its value

Spring Boot's own message prints the value it refused.
Someone who pastes `postgres://user:password@host/shop` as the database address would find the password in the log.
`SettingsFailureAnalyzer` writes this instead:

```
These settings are wrong:

    POLLUXKART_DATABASE_URL must start with jdbc:postgresql:// and hold no password
```

### `Secret`

A Java record prints all its fields, so one log line with a settings record in it would show a password.
`Secret` prints as `[secret]`, and gives its value only through `reveal()`.
It is a class and not a record, so the check from #58 refuses it in a contract between services.

### The time zone

The program sets its time zone to UTC as its first step.
A start script could forget to.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A variable is set but empty or only spaces | Treated as wrong, not as missing |
| Several settings of one record are missing | All are named at once |
| The shop starts without the migrator's password | It starts. It has no use for that password |
| Settings of two records are missing | One record is reported per start, because Spring stops at the first |
| A settings record without `@Validated` | Its rules would be silently skipped, so a build rule refuses it |
| A setting is added but not listed in `.env.example` | A test fails, and also when the file lists one that no longer exists |

## What is deliberately not covered

- **Settings for outside companies,** such as Razorpay. Their own tickets add them this way.
- **Where servers keep secrets.** E06 decides that and fills the environment variables.
- **Settings inside settings.** Each record is a flat list. The test on `.env.example` fails if one is not.

## Questions on the ticket, and how they were settled

The first two are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "Settings that stop the program when they are wrong". The owner can change them.

1. **Which profiles should exist?** None, for the reason above.
2. **Should staging enforce the same settings as production?** Yes, and without profiles it cannot do otherwise.
3. **Is AWS SSM Parameter Store where server secrets live?** Not answered here, because nothing in this ticket depends on it.
