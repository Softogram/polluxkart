# E03-12 OpenAPI generation, committed spec and drift test

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app` (tests), `api/openapi` and `tools/checks`. Waiting for review.**
Ticket: #66 (E03-12), part of epic #13.
Test plan: [../test/issue-66-openapi.md](../test/issue-66-openapi.md)
Depends on: #61 (E03-07).

## Words used below

- **OpenAPI:** a standard way to describe an API in one file that programs can read.
- **springdoc:** a library that writes such a file by looking at our controllers.
- **Swagger UI:** a web page that shows an OpenAPI file and lets you try every address.
- **oasdiff:** a tool that compares two OpenAPI files and knows which changes break a client.

## What was already decided

- Website and API live in one repository and can change in one pull request (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).

## The change

### One file, always right

`api/openapi/openapi.json` is in the repository, and the website's code is generated from it (E04-02).
`ApiDescriptionTest` describes the API as it is now and compares. With `-Dapi.description=write` it writes the file.
Everything in it is sorted, so a difference in the file is always a difference in the API.

### The library is only in the tests

springdoc normally adds an address to the running program that shows everything.
Here it is a test dependency, so the program that we ship does not contain it.

### What springdoc cannot know

`ApiDescription`, a test class, adds it:

| Left alone | With our rules |
|---|---|
| Every field may be missing | A field is always there, unless the code marks it `@Nullable`. Then it may be null |
| No errors | Every address can answer a `Problem`, with the list of all codes |
| Two records called `View` become one | `OrderView` and `CartView`. Two that still share a name fail the build |
| Methods with one name become `get_1`, `get_2`, and swap when one is added | A name may be used once. A second one fails the build |
| What Spring hands to a method is shown as something the client sends | Left out |

Three small changes in the program make it say what is true: `GET /api/v1/csrf` states its 204 (until #99), the field codes are an enum (`FieldCode`), and the list of wrong fields is marked as sometimes missing.

### Reporting a change that breaks the website

The check `api-changes` in `make ci` compares the file with the one where the branch left `development`.
It prints what breaks, and passes.
A new error code is never reported, because nearly every ticket adds one and it would appear once for every address.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Someone forgets to write the file again | The build fails and says where to find the command |
| `development` has no file yet | The check says so, and passes |
| Others added addresses to `development` meanwhile | Not reported as removed, because the comparison starts where the branch began |
| The file is broken or deleted | The check fails |
| springdoc catches an error of ours and goes on | Clashes are collected and refused at the end. Tried, because the first version only looked safe |

## What later tickets must respect

- **E04-03:** a general sentence for an error code that the website does not know.
- **E05-04:** `make gen-api` runs the command above and then writes the website's types.
- **E07-02:** whatever hands the signed-in user to a controller is added to what is left out.

## What is deliberately not covered

- Descriptions in words of each address and field. The names should be enough, and the code says the rest.

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "The API's description". The owner can change them.
