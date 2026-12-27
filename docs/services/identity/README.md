# identity

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: registration (#91) and signing in and out (#92), the list of devices (#93), password reset (#94), changing the password (#95), signing in with Google (#96), the first admin (#98), the codes of the admins (#97), and the name and addresses of a shopper (#99) are BUILT (2026-12-20), and so are the names of accounts for the history of stock (#119, 2026-12-21) and the accounts for admins (#164, 2026-12-21), and the records of consent with the marketing preference (#168, 2026-12-22), and a shopper's copy of their data (#166, 2026-12-22), and the deletion of an account by its owner (#167, 2026-12-27). Everything else is PROPOSED (2026-09-13), and confirmed ticket by ticket.**

## Owns

Accounts, email verification, password reset, Sign in with Google, sessions, addresses, admin two-step sign-in codes (TOTP), consent records and data requests.
Schema: `identity`.

## Promises

- An account begins when its owner opens the link in our email and enters the password from the form. So every account has a confirmed address. Why both are needed: [the design of #91](../../design/low-level/issue-91-registration-email-verification.md).
- What somebody entered is deleted after 24 hours if they never open the link.
- Passwords are stored with Argon2id. The most common ones are refused.
- Sign-in, and confirming a new address, create a session: a random token in an httpOnly, Secure, SameSite=Lax cookie with the `__Host-` prefix. Only its SHA-256 hash is stored.
- Every request reloads the user and role, so a disabled account or removed admin role is refused on the next request.
- A session ends after 30 days without a visit, and after 180 days in any case. For an admin, it is 30 minutes and 12 hours.
- A link by email gives a new password, once and within 30 minutes. It ends every session, and the owner gets an email that the password was changed. The link is stored only as a hash.
- Changing the password takes the current one. It ends every other session, and the owner gets the same email.
- Responses to sign-up, sign-in and reset look identical whether or not an email exists, and take as long.
- Somebody who signs in with Google for the first time gets an account without a password. After that, Google's number for them counts, and not their address.
- An account that exists is linked to Google only if Google handles the emails of its address. Otherwise its password is asked. Why: [the design of #96](../../design/low-level/issue-96-google-sign-in.md).
- When Google cannot be reached, only this way is closed. Email and password work.
- Every admin enters a code from an authenticator app each time they sign in. Until then they can do nothing else. Why: [the design of #97](../../design/low-level/issue-97-admin-codes.md).
- Somebody with an account becomes an admin only by a command on the server, and stops being one only by another command there, both recorded in audit. No page changes an admin's account. Why: [the design of #164](../../design/low-level/issue-164-admin-users-list.md).
- An admin can disable a shopper's account, which signs them out everywhere at once, and enable it again. Each change is recorded in audit.
- A shopper keeps up to 20 addresses, and always exactly one is the default, as soon as there is any. Nobody reaches the address of somebody else. Why there are never two: [the design of #99](../../design/low-level/issue-99-address-book.md).
- Every account records that its owner agreed to the terms and the privacy policy, with the version and the time, by email and password or with Google.
- Offers and news by email only after the shopper asked for them, in an empty box or with a button. One press stops them, and the earlier yes stays written down with its end. Why: [the design of #168](../../design/low-level/issue-168-consents-marketing-preferences.md).
- A shopper downloads a copy of their data at most five times a day in India, and gets an email each time. Identity writes each request down, and gives the account's part; `app` puts the file together, because identity may not call cart. Why: [the design of #166](../../design/low-level/issue-166-account-data-export.md).
- A shopper deletes their own account at once, after the password or a fresh sign-in with Google, and never an admin's. The row stays with its number and nothing personal, because orders and invoices name it. Everything else of the account goes with it, by a trigger, and no new row can begin for it. Why: [the design of #167](../../design/low-level/issue-167-account-deletion.md).
- Phone sign-in is reserved in the data model for after DLT registration.

## Interface

`IdentityApi.whoIs(session)`: the user and role behind a session, or nobody.

`AdminsApi`: makes an admin, removes one, and removes the app of one who lost their phone. Only for the commands on the server.

`ShoppersApi`: a shopper's email address and name, or nothing once the account is deleted (#167), and one of their own addresses. Both are copies, so an order keeps what was true when it was placed.

`ConsentsApi.holds(user, purpose)`: whether a shopper agrees to a purpose now, such as offers and news by email.

`DataExportApi`: writes down a request for a copy of the data and refuses the sixth of a day, gives the account's part of the copy, and answers the request as made or failed. Only `app` calls it.

`AccountDeletionApi`: how a shopper shows that it is they, checks it, and deletes the account. Only `app` calls it, because it asks order in between, which identity may not ([the design of #167](../../design/low-level/issue-167-account-deletion.md)).

## Endpoints

Built: `POST /api/v1/auth/register`, `/verify-email`, `/login`, `/password-reset/request`, `/password-reset/confirm` and `/logout`, `GET /api/v1/auth/google/start` and `/google/callback`, and `GET /api/v1/auth/session`, which says whether somebody is signed in, open to everybody. All but `/logout` and `/session` have their own limits. For whoever is signed in: `GET /api/v1/me`, `GET /api/v1/me/sessions`, `DELETE /api/v1/me/sessions/{id}`, `POST /api/v1/auth/logout-others` `POST /api/v1/me/password`, `PUT /api/v1/me/name`, `/api/v1/me/addresses` to read, add, change, delete and choose one, and `GET /api/v1/me/consents` with `PUT /api/v1/me/consents/marketing-emails`. `POST /api/v1/me/data-export` gives the copy of the data, and lives in `app`, which puts it together. For admins only: `GET` and `POST /api/v1/me/authenticator`, `POST /api/v1/auth/code`, and `GET /api/v1/admin/users/names?id=` with the name, or else the email address, of up to 100 accounts at once, also of somebody who is no longer an admin, so that a history can say who did what. `GET /api/v1/admin/users` finds accounts by a part of the address or name, with filters, 50 a page; `GET /api/v1/admin/users/{id}` shows one, and how its owner signs in; `PUT /api/v1/admin/users/{id}/status` disables or enables a shopper's account.

`GET` and `POST /api/v1/me/deletion` say what stands in the way of deleting the account, and delete it (#167). They live in `app` too.

## Events

Publishes `UserRegistered` when an account begins, with a confirmed address, `PasswordChanged`, `AuthenticatorSetUp`, and `DataExported`, after which identity emails the shopper. `PasswordResetAsked` is for identity itself, so that the email is written after the answer. `AccountDeleted` says that an account is gone (#167): cart then deletes its cart and wishlist, and identity writes the last email. Nothing listens for a disabled account yet, so no event says so.

## Audit log

A changed or reset password, an account linked to Google, devices signed out, a new admin and one who is no longer an admin, a shopper's account disabled or enabled, offers and news by email asked for or stopped, an app for codes that was set up or removed, a copy of the data downloaded, an account deleted by its owner, and a sign-in or codes that were blocked because of too many tries.

## Refuses

- An account for an address that nobody has confirmed, neither with our link nor at Google.
- Signing in with Google for admins.
- A link that was used, changed or is older than 24 hours.
- A password reset without a valid, unexpired, unused token.
- More sign-in or reset attempts than the rate limits allow.
- Any admin request without a completed two-step sign-in.
- Any change of an admin's account from a page, also of the admin's own, and so its deletion.
- Returning a password hash or TOTP secret in any response.

## See also (do not follow recursively)

- [../../platform/security.md](../../platform/security.md) - the security rules in one table
