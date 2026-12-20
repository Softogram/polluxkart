# Test plan: E09-02 Brands

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #106 (E09-02).
Design: [../low-level/issue-106-brands.md](../low-level/issue-106-brands.md)

## How these run

T1 goes through real HTTP with a real PostgreSQL (`make ci-api`). T2 tests the website with a stand-in for the API (`make ci-web`). T3 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | The list for everybody, without an account | In alphabetical order, capital letters as typed, spaces at the ends gone |
| T1.2 | One brand by its web address, and one that does not exist | The brand, and 404 `brand_not_found` |
| T1.3 | Rename a brand, and then once more | The web address stays, and no other brand has changed |
| T1.4 | Add the same name in other letters | 409 `brand_exists` |
| T1.5 | Give a brand the name of another one in other letters. Add a brand with the new name, and one with the old web address, of a renamed one | 409 `brand_exists` each time, and nothing has changed. Once the name is free, it is accepted |
| T1.6 | Give a brand its own name in other letters | 204 |
| T1.7 | No name, or one of 61 characters, for a new brand and for a new name. One of 60 | 400 that names the field. 201 |
| T1.8 | A name in Hindi letters only | 400 `name_without_letters` |
| T1.9 | Save a brand from a page that is older than the newest change | 409 `concurrent_update`, and what the other admin saved stays |
| T1.10 | Two admins add the same brand at the same moment, ten times | One 201 and one 409 each time |
| T1.11 | Two admins rename the same brand at the same moment, ten times | One 204 and one 409 `concurrent_update` each time |
| T1.12 | Two brands get the same new name at the same moment, ten times | One 204 and one 409 `brand_exists` each time |
| T1.13 | Each rule of the table, with a row sent straight to the database (5 cases) | Refused, and by that rule |
| T1.14 | Delete a brand, then delete or rename it again | Gone, then 404. No other brand has changed |
| T1.15 | The audit log | One entry for each change with the admin and the name before and after, and none where nothing changed |
| T1.16 | Every address as a stranger, a shopper, and an admin without a code | Refused at every address for admins (the test of #100) |
| T2.1 | The form: new, rename, a name that exists, a name without letters | Sends what was typed and the version, and the mistake stands next to the field |
| T2.2 | Somebody else was faster | The form says so, and keeps what was typed |
| T2.3 | The button to delete: the question, and a refusal | Deletes only after the question, and says why it cannot |
| T2.4 | Each page is built on the server | Its own title, and "not found" for a brand that does not exist |
| T3.1 | An admin adds, renames and deletes a brand | It works on a phone, an iPhone and a laptop. axe, a program that looks for barriers for people with a disability, finds nothing on the way |

## Not covered here

That a brand with products cannot be deleted, and that shoppers see only brands with something on sale. Both come with the products (#107).

## Seen failing

22 mistakes were planted one by one, such as a web address that changes with the name, a save from an old page that is accepted, two brands with one name in other letters, a deletion that is missing in the audit log, and a list that strangers cannot read.
The tests noticed 21 of them.
One they did not: a page that always gets the version 0, so that an admin could rename a brand once and never again.
The test of the audit log now checks that the second change was accepted too.
The tests of categories and their fields had the same hole, and it is closed there as well.
Now every mistake is noticed.
