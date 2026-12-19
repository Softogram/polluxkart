# Test plan: E03-12 OpenAPI generation, committed spec and drift test

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #66 (E03-12).
Design: [../low-level/issue-66-openapi.md](../low-level/issue-66-openapi.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running: `ApiDescriptionTest`, `ApiDescriptionRulesTest` and `ApiDescriptionClashTest`.
- `make ci`: `tools/checks/test_api_changes.py`, which makes small real repositories and runs the real tool on them.

## Flow 1: the file

| Id | Case | Expected |
|---|---|---|
| O1.1 | The file and the API as it is now | The same |
| O1.2 | The address of the machine, and addresses outside `/api/v1/` | Not in it |

## Flow 2: the rules, on two made-up addresses

| Id | Case | Expected |
|---|---|---|
| O2.1 | Fields with and without `@Nullable`: a text, a record and an enum | Only those without are always there, and the others may be null |
| O2.2 | Every address | Has a name, a service, and `Problem` for every error |
| O2.3 | 201 and 204 | Shown as such |
| O2.4 | What Spring hands to a method | Not shown |
| O2.5 | Error codes and field codes | All of them, found without a list |
| O2.6 | Two records, and two methods, with one name | Refused, naming all four |

## Flow 3: reporting

| Id | Case | Expected |
|---|---|---|
| O3.1 | A field was removed | Reported, and the check passes |
| O3.2 | A field was added, or an error code | Nothing to report |
| O3.3 | `development` moved on meanwhile | Nothing to report |
| O3.4 | `development` has no file | Says so, and passes |
| O3.5 | A file that is no JSON, no OpenAPI, or deleted | Fails |

## Tried by hand, 2026-12-19

- A field was renamed without writing the file again: the build failed and named the section with the command.
- The packaged program was searched for springdoc and Swagger: nothing.
- The three test classes pass in either order. springdoc keeps its settings in one place for the whole test run, so this could have mattered.
- Two records with one name were first only refused when asked directly, and passed through springdoc unnoticed. O2.6 now goes the real way.
