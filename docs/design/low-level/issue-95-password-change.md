# E07-05 Changing the password

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/` and `web/src/app/(shop)/(account)/account/security/`. Waiting for review.**
Ticket: #95 (E07-05), part of epic #17.
Test plan: [../test/issue-95-password-change.md](../test/issue-95-password-change.md)

## Words used below

- **Session:** the time during which somebody is signed in, in one browser. See [#92](issue-92-sign-in-sessions.md).
- **Hash:** a fingerprint of a text. From the fingerprint, nobody can compute the text. We keep only that of a password.

## What was already decided

- Passwords are kept and checked as built in #91, and an easy one is refused.
- After a new password by email, every session ends and the owner gets an email ([#94](issue-94-password-reset.md)).

## The change

The page "Security" has a form with the current and the new password.

`POST /api/v1/me/password` takes `currentPassword` and `password`. It answers 204, or `wrong_current_password`, or `password_too_common`.

When it is done:

- every session of the account ends, and this device gets a new one at once, so it stays signed in;
- links to a new password that were asked for before no longer work;
- the owner gets an email about it.

`PasswordChanges` now holds both ways to another password, this one and the link by email. So what must happen after a change is written once.

### Two changes at the same moment

Think of an owner who locks out a thief, while the thief changes the password too. Both know the old password.
The database changes it only if it is still the one that was checked. So whoever comes second is refused with `wrong_current_password`.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The current password is wrong | It says so at that field, and nothing changes |
| Somebody guesses at a computer that was left open | After 10 tries in 15 minutes `rate_limited`, for this account on all devices |
| The server stops right after the change | The password is changed, and this device has to sign in again |
| The new password is the old one | It is accepted. All other devices are signed out |
| They do not know the current password | A link leads to "Forgot your password?" |

## Also changed

- A browser test first says what the browser complained about, and then what is wrong with the page. Often the first is the reason for the second.

## What later tickets must do

- **#96 (Google):** somebody without a password has no current one. The form must lead them to the link by email.
- **#97 (admins):** decide whether a change of the password asks for the code as well.
- **#104 (audit log):** a record for `PasswordChanged`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What happens when somebody changes their password". The owner can change them.

1. **Are the other devices signed out?** Yes, and this one stays signed in with a new session.
2. **An email about it?** Yes, the same as after a reset.
3. **Can somebody with Google only add a password here?** No, with the link by email.
4. **Are wrong tries limited?** Yes, 10 in 15 minutes.
