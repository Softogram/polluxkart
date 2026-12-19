# E03-06 Flyway migrations per service schema and the two database roles

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app` and `ops/database`. Waiting for review.**
Ticket: #60 (E03-06), part of epic #13.
Test plan: [../test/issue-60-flyway-and-roles.md](../test/issue-60-flyway-and-roles.md)
Depends on: #56 (E03-02) and #59 (E03-05), which checks the database settings.

## Words used below

- **Schema:** a named group of tables inside one database, like a folder.
- **Migration:** a numbered SQL file that changes the structure of the database.
- **Flyway:** a tool that applies migrations in order, once each, and records which ones ran.
- **Role:** a database user with its own password and rights.
- **Append-only:** rows can be added, and never changed or deleted.
- **Hibernate:** the library that maps Java classes to tables.

## What was already decided

- **Start with a clean database** (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- **Each service could later move to its own server** (owner decision, 2026-09-13).
- **PostgreSQL 18** (owner decision, confirmed 2026-09-27).

## The change

### One Flyway per schema

`Migrations` in `app` runs Flyway once for each schema, in a fixed order.
Each schema has its own files and its own record of what ran, so a service can take both along when it moves.

A service joins with its first migration, by adding its schema to the list in `Migrations`.
A list can be forgotten, so a test compares it with the folders that exist.

Two Flyway settings are stricter than its defaults.
By default it ignores a folder that does not exist and a file whose name is misspelled, and says the database is up to date.
Both now stop it.

### A command that updates the database and stops

```
java -jar app.jar migrate
```

It is the same program, so the migrations and the code that needs them can never be from different versions.
It opens no web address, and ends with an error code if anything fails, so a deploy stops.
A mistyped command is refused, because it would otherwise open the shop and skip the migrations.

### Two roles

`ops/database/create-roles.sql` creates them, and the tests use the same script.

- `pk_migrator` owns the database. Only the migrate command connects with it.
- `pk_app` is the running shop. It gets rights from the migrations, table by table. It cannot create, change or empty a table, and cannot read Flyway's own records.

The shop is never given the migrator's password.
#59 had asked for both passwords in one settings record, and this ticket splits them.

### The first migration

It creates the `platform` schema, which is for tables the program itself needs.
Job locks (E03-13) and stored events (E03-14) come later.

It also installs two PostgreSQL extensions (optional features): `citext`, which compares text without regard to case, and `pg_trgm`, which finds misspelled words.
They go into the `public` schema on purpose.
In any other schema, PostgreSQL would not find the `citext` comparison and would use the ordinary one without saying so.
`A@shop.in` and `a@shop.in` would then be two customers.
This was tried, and it happens.

### Hibernate only checks

Hibernate compares its classes with the tables at startup and refuses to start if a column is missing.
It never changes a table.

### Tests that need a database live in `app`

Only `app` can start the whole program as a server does.
`@IntegrationTest` starts it against a real PostgreSQL 18, connected as `pk_app`, so a missing right shows up in a test.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two migrate commands run at once | Flyway takes a lock, and the second finds nothing left to do |
| A migration fails halfway | PostgreSQL undoes that file completely, and the command ends with an error |
| A service's migration uses another service's tables | A test runs each service's migrations without the others, so it fails there |
| A migration creates a table outside its own schema | The same test notices |
| The setup script runs without a password set | It stops before it creates the database |
| The shop starts before the migrations ran | Hibernate refuses to start once any class needs a table that is missing |

## What is deliberately not covered

- **Any service's tables.** Each feature ticket adds its own.
- **Roles on AWS.** E06-02 and E18-01 run the same script there.
- **The step in the deploy script.** E06-05 calls the command.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "Database changes and the two database roles". The owner can change them.

1. **Are the database rules in the decision log confirmed?** They are followed as written.
2. **Which records are append-only?** The audit log, stock movements, order status history and received payment messages. Each of them answers "what happened?" in a dispute, and is worth nothing if it can be edited. Payment messages keep two columns the shop can change, to mark them as processed.
3. **Are forward-only migrations accepted?** Yes. An undo script is rarely tested, and cannot bring back deleted data.
