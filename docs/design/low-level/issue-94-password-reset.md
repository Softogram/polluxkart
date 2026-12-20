# E07-04 A new password by email

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/`, `api/notification/` and `web/src/app/(shop)/(auth)/`. Waiting for review.**
Ticket: #94 (E07-04), part of epic #17.
Test plan: [../test/issue-94-password-reset.md](../test/issue-94-password-reset.md)

## Words used below

- **Hash:** a fingerprint of a text. From the fingerprint, nobody can compute the text.
- **Token:** the secret part of a link, 32 random bytes.
- **Session:** the time during which somebody is signed in, in one browser. See [#92](issue-92-sign-in-sessions.md).
- **Event:** a note in the database that something happened. Other work follows from it, also after a restart. See [#68](issue-68-durable-events.md).

## What was already decided

- In the first version, anybody could change anybody's password ([audit](../../legacy/audit-2026-09.md), section 1.1).
- The answer never tells whether an address has an account ([security.md](../../platform/security.md)).
- A secret in a link stands after the `#`, which a browser sends nowhere, and we keep only its hash (#91).

## The change

1. On `/login`, "Forgot your password?" leads to `/forgot-password`, which asks for the email address.
2. The page says "If this address has an account, we sent an email to it."
3. The link in the email opens `/reset-password#...`, which asks for the new password.
4. The password is changed, every session of the account ends, and the owner gets an email about it.
5. They sign in with the new password.

| Address | Does | Answers |
|---|---|---|
| `POST /api/v1/auth/password-reset/request` | Takes an `email` | 204, always |
| `POST /api/v1/auth/password-reset/confirm` | Takes `token` and `password` | 204, or `link_expired`, or `password_too_common` |

### Why the answer takes as long for an unknown address

Writing an email takes a few milliseconds. If the caller had to wait for it, the time would tell that there is an account.
So the request only writes an event, `PasswordResetAsked`, in both cases. `PasswordEmails` makes the link and writes the email after the answer is sent.

Measured on the shop in containers, with 150 addresses of each kind: 9.0 ms with an account and 8.6 ms without, while single answers differ by 3 to 4 ms.

### Why nobody is signed in by the link

Signing in stays in one place. For an admin, the password is only the first of two steps (#97), and a link must not skip the second.

### Two links at the same moment

`PasswordChanges.changeWithLink` changes the password first, which makes a second request for the same account wait. Then it deletes the link, and gives up when the link is gone. So exactly one of two requests wins, whether they use one link or two.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The link is older than 30 minutes, used or changed | `link_expired`, and nothing changes. The page leads to another one |
| Several links were asked for | Each works, until one of them is used |
| The new password is too easy | It says so, and the link goes on working |
| The account is disabled | As for an unknown address |
| Somebody registered, and never confirmed the address | As for an unknown address. They can register again |
| The server stops before the email is written | The event is delivered again within minutes. In rare cases two emails arrive, and both links work |
| More than 3 requests an hour for one address | `rate_limited`, also for an address without an account |

## Known gap

Somebody who knows the old password and signs in during the same few hundredths of a second in which it is changed keeps that session.
With 10 tries in 15 minutes, that is less than one chance in a thousand. The owner sees the device on the page "Security" and can end it there.

## Also changed

- The image of the website downloads its libraries once. Until now it did so twice at the same time, and on a slow line the build took more than 15 minutes.
- `LoggingTest` looks for the passwords themselves. It looked for the word "password", and failed in a folder with that word in its name, such as the one of this ticket.

## What later tickets must do

- **#95 (changing the password while signed in):** publishes `PasswordChanged` too, and the email follows by itself.
- **#96 (Google):** somebody with a Google account only can get a password this way. Nothing here needs to change.
- ~~**#97 (admins):** the first admin gets their password with this link.~~ They create their account as every shopper does (#98).
- **#103 (email templates, done):** the layout of the two new emails.
- **#104 (audit log):** a record for `PasswordChanged`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How somebody gets a new password". The owner can change them.

1. **How long does a link work?** 30 minutes.
2. **An account with Google only?** The link gives it a password.
3. **An account whose address was never confirmed?** There is none. An account begins with a confirmed address (#91).
4. **Signed in after the reset?** No, they go to the sign-in page.
5. **An email that the password was changed?** Yes.
6. **An address without an account?** Gets nothing. The page says "if".
