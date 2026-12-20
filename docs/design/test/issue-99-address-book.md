# Test plan: E07-09 The shopper's name and addresses

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #99 (E07-09).
Design: [../low-level/issue-99-address-book.md](../low-level/issue-99-address-book.md)

## How these run

T1 goes through real HTTP with a real PostgreSQL (`make ci-api`). T2 tests the website with a stand-in for the API (`make ci-web`). T3 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | Add an address and read it | Exactly the fields of the design, as entered |
| T1.2 | Phone numbers and pincodes as people write them, line breaks, and a name in Malayalam | Tidied, and the Malayalam name is unchanged |
| T1.3 | Each field missing, wrong or too long | 400 that names the field, and nothing is saved |
| T1.4 | Change an address | All its fields, and no other address |
| T1.5 | The default one: nobody chose, choose two after each other, delete the default | Always exactly one, and it is the first |
| T1.6 | The 21st address, and the first one of somebody else | 409 `too_many_addresses`, and saved |
| T1.7 | Somebody else changes, chooses or deletes the address by its real id | 404 as for an id that does not exist, and nothing has changed |
| T1.8 | Another service asks for an address and for the contact | A copy, and nothing for somebody else's |
| T1.9 | Say, change and remove the name | It is tidied and stored |
| T1.10 | The account is deleted | The addresses go too |
| T1.11 | The state codes | 36, all different, and the ones that changed in 2014, 2019 and 2020 are right |
| T1.12 | The logs of all these tests | No name, phone number or address |
| T2.1 | The list | As it stands on a parcel, with one "Default" |
| T2.2 | Make default, delete after a question, and a mistake | It says what happened, and loads the list again |
| T2.3 | The form: new, change, missing fields, a mistake from the API | Sends what was typed, and each mistake stands next to its field |
| T2.4 | The name | Saved, and a later mistake takes "Saved." away |
| T2.5 | The token for a change, while the cookie with it is not there yet | It is read from the answer, and the first try works |
| T3.1 | A shopper adds two addresses, corrects one, changes the default, and deletes one | It works on a phone, an iPhone and a laptop. axe, a program that looks for barriers for people with a disability, finds nothing on the way |

## Seen failing

Twenty-four mistakes were put into the code, one at a time.
Twenty-three made at least one test fail. Among them:

- changing, choosing, deleting or reading reaches the address of somebody else;
- the limit of 20 counts the addresses of everybody;
- the newest address becomes the default one;
- a change forgets the landmark;
- a landline number, or a pincode that begins with 0, is accepted;
- tidying removes the invisible signs that Malayalam needs.

One was not noticed: a new name went to every account, and not only to the one that asked.
The test of the name looks at a second shopper now, and fails with this mistake.
