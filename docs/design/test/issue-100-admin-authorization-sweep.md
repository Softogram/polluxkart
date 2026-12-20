# Test plan: E07-10 A test that asks who may call what

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #100 (E07-10).
Design: [../low-level/issue-100-admin-authorization-sweep.md](../low-level/issue-100-admin-authorization-sweep.md)

## How these run

Through real HTTP with a real PostgreSQL, with `make ci-api`.

| Id | Case | Expected |
|---|---|---|
| T1 | Every address of the program | It is below `/api/v1/admin/`, or in exactly one list |
| T2 | Every address, as each of the four visitors | Whoever may call it gets in. Everybody else reads their own refusal |
| T3 | T2 found addresses for admins, and one that it knows | Otherwise it fails |
| T4 | Eleven other spellings of an address for admins, by the three visitors who may not call it | None gets in |
| T5 | An address that nobody opened, also outside of `/api` | 401 for a stranger |

## Seen failing

Fourteen mistakes were put into the code, one at a time, and each made at least one test fail. Among them:

- the admin area is open to everybody, to whoever is signed in, to shoppers, or to nobody;
- only reading is guarded there, and not deleting;
- an address to create a product, outside of `/api/v1/admin/`, as in the first version;
- an address that answers every method;
- a router that does not care about capital letters, so `/api/v1/ADMIN/` leads past the rule.
