# E16-05 The list of accounts for admins

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/identity/` and `web/src/app/admin/users/`.**
Ticket: #164 (E16-05), part of epic #26.
Test plan: [../test/issue-164-admin-users-list.md](../test/issue-164-admin-users-list.md)

## Words used below

- **Account:** what somebody signs in with. A shopper's account and an admin's account are the same kind of row, `identity.users`, with another role.
- **Role:** `CUSTOMER` (a shopper) or `ADMIN`. Only an admin may open the admin area.
- **Status:** `ACTIVE`, or `DISABLED` when nobody can sign in with the account.
- **Session:** one browser that is signed in. The database keeps one row for each.
- **Authenticator app:** an app on an admin's phone that shows six new digits every 30 seconds. Admins enter them after the password (#97).
- **Server command:** a command that somebody with access to the shop's server runs there, such as `make-admin`. No web address leads to it.
- **Allow list:** an answer that names each field it may hold, one by one. The opposite, taking fields away from what the database holds, is how the first version leaked every password.
- **Audit log:** the record of every admin action, which nobody can change or delete (#104).

## Why

A shopper writes: "I cannot sign in." Today an admin has no way to see whether that address has an account, whether it signs in with a password or with Google, or whether it was closed.
The first version had a list of users with a button to change the role (`docs/legacy/parity-checklist.md`).
That list sent the password hash of every user to the browser (`docs/legacy/audit-2026-09.md`, section 1.5).

Now an admin finds an account by a part of its address or name, sees how its owner signs in, and can close the account of a shopper who misuses the shop.

## The change

### What an admin sees

| Where | Fields |
|---|---|
| In the list | Email address, name (if they gave one), shopper or admin, active or disabled, the day they joined |
| On the page of one account | The same, the moment they joined, whether they sign in with a password, with Google or both, and for an admin whether their app for codes is set up |

Nothing else.
**Not shown:** phone numbers and delivery addresses, which an admin does not need to help somebody sign in; the number of orders, which comes with the orders in admin.
**Never in any answer:** the password hash, Google's number for the person, the key of an authenticator app, a session or a link.
The answers are records that name each field. A test reads the keys of each answer and fails when one is added, so a new field needs a deliberate change of the test.

### Finding an account

`GET /api/v1/admin/users?text=&role=&status=&page=&size=`:

- `text`: a part of the email address or of the name, in any letters, at most 200.
  It is a value for the database, never a part of the query, and it is compared as it is: `%` and `_` mean themselves.
- `role`: `CUSTOMER` or `ADMIN`. `status`: `ACTIVE` or `DISABLED`. All filters go together.
- Pages of 50, at most 100, the newest account first, and the id last, so that two accounts of one moment never swap places between pages.
- One query for the page and one for the count, however many accounts there are.

`GET /api/v1/admin/users/{id}` answers one account, or 404 `account_not_found`.

The search reads the whole table of accounts.
That takes milliseconds for the tens of thousands of accounts a family shop may reach. An index can come when it does not.

### Disabling a shopper's account

`PUT /api/v1/admin/users/{id}/status` with `{"status": "DISABLED"}` or `{"status": "ACTIVE"}`, 204.

- **Only for a shopper's account.** An admin's account answers 409 `account_is_admin`, also the admin's own.
- **Disabling signs them out everywhere at once:** every session of the account is deleted in the same transaction.
  Every request reads the status anew (#92), so a request that was already on its way is refused too.
- **They cannot sign in:** the password and Google are both refused, with the same sentence as a wrong password.
  A link to choose a new password is not sent to a disabled account (#94).
- **Enabling signs nobody in.** The owner signs in again, and no old session comes back.
- **Nobody is told by email.**
- **A change to what it is already** answers 204, and writes nothing.
- **Each change writes an audit entry,** `USER_DISABLED` or `USER_ENABLED`, with the admin, the account's id, and `USER_STATUS` before and after.
- **Two admins at the same moment:** the database changes the row once, so there is one entry, whoever was faster. No version number is needed, because both ask for the same end state and nothing that one of them read can be lost.
- **Nothing else changes:** the name, the addresses, and later the orders stay.

### Admins are changed on the server only

The page changes nothing of an admin's account: it cannot make an admin, remove one, disable one, or remove an admin's lost app.
Each of those changes who can open the admin area.
One stolen admin session could otherwise shut every other admin out, or let a stranger in by resetting the app of an admin whose password they know.
The server is where the shop's trust begins: whoever runs a command there could change anything anyway.

So the server commands stay the only way, and gain the one that was missing:

| Command | What it does |
|---|---|
| `make-admin <address>` | Built in #98 |
| `remove-admin <address>` | **New.** The account becomes a shopper's again. It is signed out everywhere, and its app for codes is forgotten. Also for a disabled account, because taking a right away is always safe. Audit entry `USER_ADMIN_REMOVED` by the operator, with `USER_ROLE` before and after |
| `forget-authenticator <address>` | Built in #97 |

A test fails when any class but `AdminCommand` and `Admins` calls one of the methods that change a role.

### The pages

`/admin/users`, in the menu of the admin area as "Accounts":

- A sentence that says what the page is for, and a search form: "Email address or name", "Kind of account" (all, shoppers, admins) and "State" (all, active, disabled). Everything stands in the address.
- "N accounts, the newest first", then one row for each account: the address as a link, a badge "Admin" or "Disabled" with its word, and below it the name or "No name given" and "Joined 21 December 2026", in Indian time.
- Pages of 50.
- **Loading:** boxes as large as the list, with "Loading the accounts" for screen readers. The loading state stands in a route group `(list)` beside the page of one account, so it never stands above a page that can be missing.
- **Empty:** "No account yet". It can only show before the first admin exists, so it is mostly there for completeness.
- **No matches:** "Nothing matches your filters", with each filter in words and a link without it, and "Clear filters".
- **Error:** the sentence of the error and its reference.

`/admin/users/<id>`:

- The address as the heading, then the fields above as a list of terms.
- For a shopper's active account: what disabling does, and "Disable this account". A question names the address and says that it signs them out everywhere at once and that we send no email. After it, a status line "Disabled. They are signed out everywhere." and the page shows what holds now.
- For a disabled one: "Enable this account", without a question, because it takes nothing away.
- For an admin: a sentence that admins are added and removed with a command on the shop's computer, so that nobody who gets into one admin's account can shut the others out. No button.
- An account that does not exist, or an address that is no id: "We could not find this page".

## Personal data

- An admin sees names and email addresses. That is what they need to find somebody, and what the first version showed too.
- Looking at an account writes no audit entry. Only changes do, as everywhere in the admin area.
- The search words travel in the address of the page, and so in the request to the API. No part of the shop writes addresses of requests into its logs today. A log of requests added later must leave out the part after the `?` of `/admin/users` and of `/api/v1/admin/users`.
- No log line names a person. A test reads every log line of these tests for the address that was searched.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An account that does not exist | 404 `account_not_found`, on reading and on a change |
| An id that is no UUID | 400; the page says "We could not find this page" |
| A text of more than 200 letters, an unknown role or status, a page of 0 or a size of 101 | 400 |
| `%`, `_`, a quote or a backslash typed | Found only where they stand in an address or a name |
| A change of an admin's account, also the own | 409 `account_is_admin`, nothing changes, no entry |
| Disabling a disabled account, or enabling an active one | 204, nothing written |
| Two admins disable one account at once | Both 204, one entry |
| A shopper or a stranger at any of these addresses | 403 and 401 |
| A disabled account at sign-in, with the password or with Google | Refused, with the sentence of a wrong password |
| A disabled admin made an admin by the command | Refused: the command looks for an active account only (#98) |
| The API does not answer | The page says so, with the reference |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Accounts in admin". The owner can change them.
Where a question changes who can be an admin, or how much personal data an admin sees, the narrower option was taken.

1. **Which details?** Email, name, shopper or admin, active or disabled, when they joined, how they sign in, and for admins whether the app is set up. No phone, no addresses, no orders yet. Also possible: the phone numbers of the addresses, which shows more personal data for no task that needs it.
2. **Disable from this page, and tell the shopper?** Disable and enable, for shoppers only, and no email. Also possible: an email that the account was closed, or a sentence at sign-in for whoever knows the password.
3. **Make admins here?** No. Admins are made and removed on the server only, and `remove-admin` is new. Also possible: another admin makes and removes admins here, which the plan of #97 and #98 had named as "later".
4. **Search by email or phone?** By a part of the email address or the name. The account has no phone number of its own.
5. **Stop an admin from disabling themselves or the last admin?** No admin account can be disabled here at all, which answers both.
6. **Record views in the audit log?** No, only changes, as in the rest of the admin area.

## What later tickets must do

- **E14 (orders in admin):** the number of orders can join the page of an account, and an order can link to its account.
- **#165 (the audit log viewer):** the page of an account can link to its history.
  Revised 2026-12-21: it does, "Everything done to this account".
- **#86, #175 (servers):** any log of requests leaves out the part after the `?` of the addresses above.
- **#166, #167 (export and deletion), both BUILT:** a deleted account leaves the list; its audit entries keep only its id.
- **E20-11 (staff roles):** a role that may look but not disable needs its own rule, both here and in `WhoMayCallWhatTest`.
