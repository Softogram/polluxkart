# E07-10 A test that asks who may call what

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/app/src/test/`. Waiting for review.**
Ticket: #100 (E07-10), part of epic #17.
Test plan: [../test/issue-100-admin-authorization-sweep.md](../test/issue-100-admin-authorization-sweep.md)

## Why

In the first version, everybody with an account could create products, change orders and adjust the stock. Each of these addresses asked whether somebody was signed in, and none asked whether they were an admin ([audit](../../legacy/audit-2026-09.md), section 1.3).
Nobody noticed, because nothing ever asked the question for all addresses at once.

## The change

`WhoMayCallWhatTest` takes the list of all addresses from the running program, and calls each one over real HTTP as four visitors:

| Visitor | Where they may not go, they read |
|---|---|
| A stranger | 401 `unauthenticated` |
| A shopper | 403 `forbidden` |
| An admin who has entered only the password | 403 `totp_required` |
| An admin with the code | 403 `forbidden` |

For every address, somebody has to say who may call it:

| Kind | Where it is said |
|---|---|
| For admins | By its place. It begins with `/api/v1/admin/` |
| For everybody, for whoever is signed in, or for an admin who still needs the code | In one of three lists in the test |

**A new address that is in no list and not below `/api/v1/admin/` fails the build.** So nobody can add "create a product" in a place where shoppers reach it, and not be asked.
The ticket proposed a rule about controllers "for admins" outside of the path. A program cannot know what is meant for admins, and a list that somebody has to write down can.

The test also tries other spellings of an address, such as `/api/v1/%61dmin/`. The rule that guards an address and the router that finds it must read it in the same way.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The test finds no address for admins | It fails, because it would prove nothing. Until #105 brought real ones, the test had two of its own |
| A controller names no method (`@RequestMapping` alone) | It fails. Such an address would answer every method |
| An address with `%2F` or `%00` in it | Tomcat, the web server inside our program, refuses it with 400 and a short page of its own, before our program sees it. The page names neither Tomcat nor a version |
| The webhooks of Razorpay (E13) | They go into the list "for everybody". Their signature is their guard |
| An address that shows something of one shopper | This test says only that a shopper may call it. That they see only their own things is tested with each feature |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What somebody reads where they may not go". The owner can change them.

1. **Does the API answer "not allowed" or "not found"?** "Not allowed". The code is public, so the addresses are no secret.
2. **Are the admin pages of the website checked too?** Yes, with each page. A shopper reads "We could not find this page" there (#97).

## What later tickets must do

- **Every ticket with a new address:** put it below `/api/v1/admin/`, or name it in one of the lists.
- **The first ticket with a real address for admins (E09):** name it in the last check of the test, instead of the one that the test brings.
