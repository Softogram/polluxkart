# E07-07 Admins enter a code from their phone

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/`, `api/app/` and `web/`. Waiting for review.**
Ticket: #97 (E07-07), part of epic #17.
Test plan: [../test/issue-97-admin-codes.md](../test/issue-97-admin-codes.md)

## Words used below

- **Authenticator app:** an app on a phone that shows six new digits every 30 seconds, such as Google Authenticator or Microsoft Authenticator. It needs no internet connection for that.
- **TOTP (time-based one-time password):** the standard behind these apps, RFC 6238. The app and the shop know the same key. Both mix it with the time, and so both get the same digits.
- **Session:** what keeps a browser signed in.
- **QR code:** a square picture that a phone's camera reads.

## The change

An admin signs in with the password, and then with a code from the app on their phone.
**Until the code was right, they can do nothing at all,** not even see their own account. So a stolen password opens nothing.

```
password  ->  a session that is half open  ->  code  ->  a new session, open
```

### The first time

1. They sign in with the password and come to "Set up your authenticator app".
2. They press "I have an app". The page shows a QR code, a button that opens the app on the same phone, and the key to type in.
3. They enter the digits that the app shows. That finishes it, and opens the session.

The key is shown once. No address of the API gives it out again.
Each press makes a new key. Otherwise somebody who knows the password could look at the key first, and wait until the admin sets up the app with it.
The admin gets an email, "An app for your PolluxKart codes was set up", in case it was not they who did it.

### Who may call what

| | Shopper | Admin, password only | Admin, with the code |
|---|---|---|---|
| `/api/v1/admin/**` | 403 `forbidden` | 403 `totp_required` | Yes |
| `GET` and `POST /api/v1/me/authenticator`, `POST /api/v1/auth/code` | 403 `forbidden` | Yes | Yes |
| Everything else that needs an account | Yes | 403 `totp_required` | Yes |

An admin with only the password does not have the role `ADMIN`. They have the role `NEEDS_CODE`, and only the three addresses above name it.
So an address that somebody adds later is closed to them by itself.

### The codes

| Rule | Why |
|---|---|
| The code before and the one after are taken too | A phone's clock is a little off, and typing takes a moment |
| A code works once, and after it no earlier one does | Somebody may have looked over the admin's shoulder |
| 5 tries in 15 minutes for each admin, also the right ones | A code has a million possibilities. With this, guessing for a whole day finds it with a chance of about 1 in 700 |
| A right code makes a new session, and the half-open one ends | Somebody may know the old one |

### Shorter sessions

A shopper stays signed in for 30 days without a visit, and 180 days in any case. For an admin it is **30 minutes and 12 hours**.

### What we store

`identity.authenticators` holds the key, encrypted with the setting `POLLUXKART_IDENTITY_AUTHENTICATOR_KEY`. It is tied to the account, so nobody can move it to another one.
The code that encrypts it was made for the emails that wait (#101). Both use it now, so it is in the shared kernel as `EncryptionKey`.

### A lost phone

Somebody with access to the server runs:

```
java -jar app.jar forget-authenticator priya@example.com
```

It removes the app, signs the admin out everywhere, and the next time they sign in they set up another one.
Until then, the password alone protects the account. The command says so.

## On the website

| Page | What it does |
|---|---|
| `/login/code` | Sets up the app, or asks for the code, and leads on to the page that the admin wanted |
| `/admin` | Leads to the sign-in, or to the code, or opens. A shopper reads "We could not find this page" |

A page gets this without any work: `PageFailed` leads to `/login/code` when the API answers `totp_required`.
The QR code is made in the browser with the library [qr](https://github.com/paulmillr/qr), which has no dependencies. So no other service sees the key.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two browsers send the same code at the same moment | One gets in |
| Somebody with the password tries codes | After 5 tries, 429 with the time to wait, and an entry in the audit log, at most one an hour |
| So the admin cannot enter a code either | Yes, for some minutes. Only somebody with the password can cause it, so a new password ends it |
| Somebody with the password sets up the app before the admin does | The admin gets an email, and is asked for a code that they do not have. The email says what to do |
| The admin gets a new password by email | The app stays. Whoever reads the emails still needs the phone |
| The admin changes the password | A new session, and so a code again |
| The encryption key was changed | Signing in fails with "Something went wrong on our side", and each admin needs `forget-authenticator`. So keep the key |
| The phone's clock is wrong by minutes | No code is right. The app or the phone has a setting for the right time |
| A shopper opens `/login/code` | They go on to the page that they wanted |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How admins sign in". The owner can change them.

1. **Must every admin use an app?** Yes.
2. **How long may a session last?** 30 minutes without a visit, 12 hours in any case.
3. **What about a lost phone?** A command on the server, and later another admin (E16-05). There are no backup codes, because a printed list in a drawer is one more thing to lose or to find.
4. **Are trusted devices remembered?** No. An admin signs in about once a day.
5. **Is a fresh code asked before a refund?** No, only when signing in.

## What later tickets must do

- **#100 (sweep):** every real address for admins, with each kind of visitor.
- **E16-01 (admin pages):** a frame around them. Each page calls the API and uses `PageFailed`.
- **E16-05 (users):** an admin can remove the app of another one, through `Admins`. **Revised 2026-12-21:** not on a page; the command stays the only way (#164).
- **E06-05 (#87):** the new setting on the servers.
