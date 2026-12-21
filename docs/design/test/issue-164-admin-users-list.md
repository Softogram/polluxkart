# Test plan: E16-05 The list of accounts for admins

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #164 (E16-05).
Design: [../low-level/issue-164-admin-users-list.md](../low-level/issue-164-admin-users-list.md)

## Words used below

- **Allow list:** an answer that names each of its fields. The tests read the keys of each answer.
- **Audit entry:** one row of the audit log, which nobody can change or delete.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Planted mistake:** a small wrong change to the code, made on purpose, to see that a test notices it.

## The API (`make ci-api`)

`AdminAccountsTest`, `AdminCommandTest`, and the tests that cover every address: `WhoMayCallWhatTest` and `ApiDescriptionTest`.
Each test of identity begins without accounts, and reads every log line afterwards for the email addresses and passwords it used.

### Finding an account

| Id | Case | Expected |
|---|---|---|
| T1.1 | "SHARMA", "priya.sharma@", "  Verma  " | Priya, Priya, Rahul: a part of the address or the name, in any letters, without the spaces at the ends |
| T1.2 | One account found | Exactly the keys `id`, `email`, `name`, `role`, `status`, `joinedAt`, with their values |
| T1.3 | The list and the page of each account, after Priya signed in and an admin set up an app | 200, and none holds the password hash, "argon2", Google's number, the app's key (also in base64), or a key with "hash", "subject", "appKey", "secret" or "token" |
| T1.4 | The page of one account | Exactly the nine keys of the design, and the email address |
| T1.5 | A password only, Google only, an admin whose app was used once, an admin whose app was never used | "password, no Google, no app", "Google only", "app set up", "no app yet" |
| T1.6 | The moment they joined | The same as in the database, to the microsecond; a missing name is `null` |
| T1.7 | 6 shoppers on 5 days, two of them at one moment, pages of 2 | 3 pages, 6 accounts, each once, the newest first, and of the two the later one first |
| T1.8 | No filter | The admin, who joined last, first |
| T1.9 | Role, status, both, with a text, and a filter that leaves nothing | Each filter goes with the others; nothing found has 0 pages |
| T1.10 | `%`, `_`, `' OR '1'='1`, `\`, `priya%`, `.*` | Nothing found |
| T1.11 | "%" and "l_v", where a name is "100% Rahul_V" | That account only |
| T1.12 | Role `OWNER`, status `DELETED`, page 0 or 10001, size 0 or 101 | 400 |
| T1.13 | A text of 200 letters that holds an address, and of 201 | 200, then 400, and the address is in no log line |
| T1.14 | An account that does not exist, read and changed | 404 `account_not_found` both times, no entry |

### Disabling and enabling

| Id | Case | Expected |
|---|---|---|
| T1.15 | Priya, signed in on two devices, is disabled | 204; both devices get 401 at once; no session of hers is left; her password gets `invalid_credentials`; the list shows her as disabled; one entry `ADMIN <admin> USER_DISABLED USER_STATUS ACTIVE->DISABLED`; Rahul stays active |
| T1.16 | Then enabled | 204; the old device stays signed out; the password works; a second entry `USER_ENABLED`, `DISABLED->ACTIVE` |
| T1.17 | Rahul (Google) and Priya (password) disabled | Google does not sign him in, and a link for a new password is not sent to her. Once enabled, both work (the passing partner) |
| T1.18 | Enabling an active account, disabling a disabled one | 204, her device stays signed in, and no entry for what changed nothing |
| T1.19 | Two admins send the same change at the same moment, three rounds | Both 204 each time, the status that both asked for, and one entry per round |
| T1.20 | An admin disables another admin, and themselves | 409 `account_is_admin`, both stay active and signed in, no entry |
| T1.21 | No status, `DELETED`, `null` | 400, and nothing changes |
| T1.22 | A shopper and a stranger at the list, the page and the change | 403 and 401, and nothing changes |
| T1.23 | Every new address | Refused to everybody but an admin with a code (`WhoMayCallWhatTest`) |

### The server command `remove-admin`

| Id | Case | Expected |
|---|---|---|
| T1.24 | Priya, an admin with an app and two devices, while Rahul is an admin too | "Done", then "Nothing has changed, because they are no admin."; she is a shopper with her password; Rahul stays an admin; no session and no app is left; one entry `OPERATOR USER_ADMIN_REMOVED` with `USER_ROLE` from `ADMIN` to `CUSTOMER` |
| T1.25 | A disabled admin | Becomes a shopper and stays disabled |
| T1.26 | An address without an account | "No account has this address.", and nothing about creating one |
| T1.27 | Every class that calls `makeAdmin`, `removeAdmin` or `makeShopper` | Only `AdminCommand` and `Admins` (architecture test) |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | A disabled shopper with a name, an admin without one | Two rows: the link to each page, "Disabled" for her and "Admin" for him only, "Priya Sharma · Joined 20 December 2026" (the next day in India), "No name given · Joined 13 September 2026"; one call |
| T2.1a | One account found | "One account, the newest first", not "1 accounts" |
| T2.2 | Text, role, status, page 2 and an advert's mark in the address | Asked with the four, not the mark; the fields show them; "51 accounts"; the link to page 1 keeps the filters |
| T2.3 | Three filters that leave nothing | "Nothing matches your filters", each filter in words with an address without it, and "Clear filters" to `/admin/users` |
| T2.4 | No account at all | "No account yet", and no search form |
| T2.5 | The API fails | "Try again" and the reference, no list |
| T2.6 | While the list loads | A busy status, "Loading the accounts" |
| T2.7 | A shopper's page | The address as heading, five terms in plain words, "Disable this account" |
| T2.7a | The button on the page of a shopper, confirmed | It changes the account of that page: `PUT /api/v1/admin/users/priya/status` |
| T2.8 | Password only, Google only, neither, and no name | "A password", "Google", "Neither a password nor Google yet", "No name given" |
| T2.9 | A disabled shopper | "Disabled", and "Enable this account" in place of the other button |
| T2.10 | An admin, with and without an app | "Admin", "Set up" or "Not set up yet", no button, the sentence about the command |
| T2.11 | An account that does not exist | Not found |
| T2.12 | The API fails on the page | "Try again" and the reference |
| T2.13 | Disable, the question, confirmed | The question names the address; nothing is sent before; then one `PUT` with `DISABLED`, the status line, and the page is built again |
| T2.14 | "Go back" in the question | Nothing sent, nothing built again |
| T2.15 | Enable | No question, one `PUT` with `ACTIVE`, the status line |
| T2.16 | `account_is_admin` and `account_not_found` | Their sentences, an empty status line, the page not built again |
| T2.17 | Each new error code | A sentence without code, digit or technical word (`explain.test.ts`) |
| T2.18 | The days on a server elsewhere | 20:35 UTC is the next day in India, 18:29:59 UTC is not |
| T2.19 | Both pages on the built website, an unknown account and an address that is no id | Headings "Accounts" and the address; 404 for the other two; titles "Accounts" and "An account", each description its own |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T3.1 | A shopper signed in on a second device; an admin opens "Accounts" from the admin area | The list |
| T3.2 | The admin searches a part of the shopper's address in capitals | "One account", and its link |
| T3.3 | The page of the account, "Disable this account", the question | The question names the address |
| T3.4 | Confirmed | "Disabled. They are signed out everywhere.", "Enable this account" |
| T3.5 | The shopper's device loads its page again | It is at the sign-in page |
| T3.6 | Enabled | "Enabled. They can sign in again.", and the shopper signs in on a new device |
| T3.7 | The admin's own page, found with the filter "Admins" | The sentence about the command, and no button in the page |
| T3.8 | A filter that leaves nothing, then "Clear filters" | The state with no matches, then the whole list |

## Not covered

- More accounts than a family shop will have. The search reads the whole table, and the design says when an index is due.
- The commands on a real server. `AdminCommandTest` runs the program as the server does, on a database of its own.

The pages were also looked at by eye on a phone of 412 pixels and on a laptop: the list, a shopper, the question, a disabled account, no matches and an admin.
The box with the button had an empty gap below it, from the status line that waits for news. That line takes no room now until it says something.
Its heading said "Disable this account", like the button below it. It says "If the account is misused" now, and "This account is disabled".

## Seen failing

83 mistakes planted one after another, 45 in the API and 38 in the website.

None found a mistake in the code.
Two showed a gap in the tests, and each has a test now:

- A count that said "1 accounts" (T2.1a). Only the browser test had looked at one account.
- A page that gave its button another account than its own (T2.7a). The tests of the button gave it the account themselves.

One changed nothing that anybody could see: ending the sessions also when an account is enabled.
A disabled account has no session left, so no test can tell the two apart.
