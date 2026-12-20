# Test plan: E09-01 Categories and their specifications

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #105 (E09-01).
Design: [../low-level/issue-105-categories-spec-fields.md](../low-level/issue-105-categories-spec-fields.md)

## How these run

T1 goes through real HTTP with a real PostgreSQL (`make ci-api`). T2 tests the website with a stand-in for the API (`make ci-web`). T3 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | Add a category and read it | As entered, and tidied |
| T1.2 | Another name | The web address stays |
| T1.3 | Two names with the same web address | 409 `category_exists`, and the database refuses it too |
| T1.4 | Names with signs, accents, capitals, or no Latin letter | A readable web address, or 400 `name_without_letters` |
| T1.5 | Each field missing or wrong | 400 that names the field |
| T1.6 | A third level: by adding, by moving, below itself, and past our code | 409 `category_too_deep`, and the database refuses it too |
| T1.7 | Delete a category that holds another, then in the right order | 409 `category_in_use`, then gone with its fields |
| T1.8 | Add a field and read it, with an empty line in its list | As entered, without the empty line |
| T1.9 | What does not fit the kind: no list, the same answer twice, a unit for a list, versions by a number, a filter by a text | 400 `spec_field_contradiction`, and nothing is saved |
| T1.10 | Change a field, and try to change its kind | The key stays, and the kind is refused |
| T1.11 | The same field twice in a category, and in two categories | 409 `spec_field_exists`, and allowed |
| T1.12 | Move up, also after one was deleted, and the first one | The order is right each time |
| T1.13 | Reach a field through another category | 404, and nothing has changed |
| T1.14 | The audit log after each kind of change | One entry each with the admin and the values before and after, and none where nothing changed |
| T1.15 | The list for everybody, without an account | Alphabetical, with those inside |
| T1.16 | Save a category and a field from a page that is older than the newest change | 409 `concurrent_update`, and what the other admin saved stays |
| T1.17 | Two admins add the same category at the same moment, ten times | One 201 and one 409 each time |
| T1.18 | Two categories move into each other at the same moment, ten times | One 204 and one 409 each time |
| T1.19 | Each rule of the two tables, with a row sent straight to the database (21 cases) | Refused, and by that rule |
| T1.20 | Every address of the API as a stranger, a shopper, and an admin without a code | Refused at every address for admins (the test of #100) |
| T2.1 | The forms: new, change, wrong rates, mistakes from the API | Sends what was typed, and each mistake stands next to its field |
| T2.2 | The form of a field for each kind | Asks only for what fits |
| T2.3 | The list: move up, delete after a question, and a refusal | It says what happened |
| T2.4 | Each admin page is built on the server | Its own title, and "not found" for a field that does not exist, or an address that is not complete |
| T2.5 | Somebody else was faster | The form says so, and keeps what was typed |
| T3.1 | An admin adds a category with two fields, moves, changes and deletes them | It works on a phone, an iPhone and a laptop. axe, a program that looks for barriers for people with a disability, finds nothing on the way |
| T3.2 | The check of a page itself: a box to tick with a small label, and with a large one | Noticed, and let through. A press on the label ticks the box, so the label is what a thumb must hit |

## Seen failing

29 mistakes were planted one by one, such as a web address that changes with the name, a category that stands in itself, a save from an old page that is accepted, a deletion that is missing in the audit log, and a GST rate of 50 percent.
The tests noticed 27 of them.
Two they did not: "Move up" that goes to the very top, and an order in which capital letters come first.
Both tests got one more case, and now every mistake is noticed.

The browser test also found two real mistakes: the link with our name at the top of the admin pages was too low for a thumb, and a program for blind people read another name than the one on the screen.
