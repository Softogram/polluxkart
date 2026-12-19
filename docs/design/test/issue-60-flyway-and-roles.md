# Test plan: E03-06 Flyway migrations per service schema and the two database roles

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #60 (E03-06).
Design: [../low-level/issue-60-flyway-and-roles.md](../low-level/issue-60-flyway-and-roles.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running. Testcontainers starts a real PostgreSQL 18 once per run and removes it afterwards.
- The roles come from `ops/database/create-roles.sql`, the script the servers use.
- `migrationfixtures/good/sample` is a made-up service that follows the written pattern. `migrationfixtures/bad` holds the mistakes.

## Flow 1: applying migrations

| Id | Case | Expected |
|---|---|---|
| M1.1 | An empty database, twice in a row | The first run applies files, the second applies none, and every schema has its own record |
| M1.2 | The folders on disk compared with the list in the code | The same, and each folder is in the right module |
| M1.3 | Each schema's migrations with no other service present | They work, and create tables only in their own schema |
| M1.4 | A migration that creates a table in another schema | Noticed |
| M1.5 | A misspelled file name, and a folder that does not exist | Both stop the run |

## Flow 2: what the running shop may do

| Id | Case | Expected |
|---|---|---|
| R2.1 | The role the started program uses | `pk_app` |
| R2.2 | Add, change, read and delete a row | Allowed |
| R2.3 | Create a table or a schema, alter, drop or empty a table, read Flyway's records | Refused by the database |
| R2.4 | Add a row to an append-only table | Allowed |
| R2.5 | Change or delete a row in it | Refused by the database |
| R2.6 | Compare `A@Shop.in` with `a@shop.in` | Equal |

## Flow 3: the migrate command

| Id | Case | Expected |
|---|---|---|
| C3.1 | `migrate` on an empty database | The tables exist, no web server started, and the password is not in the output |
| C3.2 | The wrong password | Fails |
| C3.3 | `migrte` | Refused, naming the right command |

## Flow 4: tried by hand, 2026-12-19

On a throwaway PostgreSQL 18, with the packaged program.

| Id | Case | Result |
|---|---|---|
| H4.1 | The setup script as an administrator that may create roles and databases and is not a superuser, as on AWS | Works, and works again the second time |
| H4.2 | The setup script with a password missing | Stops, and no database was created |
| H4.3 | A password with a quote and a space in it | Works |
| H4.4 | The packaged program: migrate, migrate again, then open the shop without the migrator's password | All work, and the second migrate says the schema is up to date |
| H4.5 | Two migrate commands started together on an empty database, five times | Both succeeded each time, and each file was applied once |
| H4.6 | `citext` moved out of sight | The email was not found, which is why it must be in `public` |

## What is deliberately not covered, and why

- **AWS itself.** There is no server there yet. H4.1 imitates its administrator.
- **Going back to the previous version after a migration.** There is no previous version yet. E06-05 tries it.
