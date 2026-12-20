# E07-06 Sign in with Google and account linking

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/` and `web/src/app/(auth)/`. Waiting for review. Never tried with the real Google, which needs the registration of E06-08 (#90).**
Ticket: #96 (E07-06), part of epic #17.
Test plan: [../test/issue-96-google-sign-in.md](../test/issue-96-google-sign-in.md)

## Words used below

- **OAuth and OpenID Connect:** the standards behind "Sign in with Google". A shop sends a visitor's browser to Google. Google asks who they are and sends the browser back with a short-lived **code**. The shop's server exchanges the code at Google for a signed statement about the visitor.
- **Signed statement (id token):** says who signed in, for which shop, and until when it is valid. Google publishes keys with which everybody can check the signature.
- **Subject (`sub`):** Google's own number for a person. It stays the same when they change their email address.
- **Linking:** connecting an account that we have already with a person at Google, so that both ways lead into it.
- **Stand-in:** a small program that plays Google on our own computers and in the tests.

## What was already decided

- Email and password, and Sign in with Google, at launch (owner decision, 2026-09-13). Without Firebase (owner decision, see [decisions.md](../../platform/decisions.md)).
- Google must have confirmed the address, and an account belongs to the subject and not to the address (security checklist, 2026-09-13).
- Every account here has an address that its owner confirmed ([#91](issue-91-registration-email-verification.md)), so nobody can wait in one with a password of their own.

## The way

The pages "Sign in" and "Create your account" have a link "Continue with Google".

1. `GET /api/v1/auth/google/start?next=/account` makes three secrets, puts them into a cookie for 10 minutes, and sends the browser to Google.
2. The shopper chooses an account there.
3. Google sends the browser to `GET /api/v1/auth/google/callback` with a code.
4. The API compares the secrets, exchanges the code, checks Google's statement, finds or creates the account, and signs the browser in as after a password (#92).
5. The browser goes on to the page in `next`.

The browser itself opens both addresses, so every answer leads to a page. When something went wrong, that is `/login?problem=<code>`, which says what happened.

| Secret | What it prevents |
|---|---|
| `state` | A stranger sends somebody a link that signs them in to the stranger's account |
| `nonce` | An older statement of Google is used a second time |
| PKCE verifier | Somebody who sees the code uses it before us |

Spring Security makes the secrets and checks the statement: signature, sender, for which shop, time and `nonce`. We use its parts inside our own controller, and not its ready-made `oauth2Login`. That one keeps its state in a server session, which we do not have, and answers mistakes with pages of its own.
Spring Security skips the check of the `nonce` when the kept one is missing. So a cookie that is not complete is refused before that.

We ask Google for the address only, not for the name or a picture. And Google always lets people choose the account. Otherwise, whoever signs out on a shared computer would be signed in again with one click.

## Whose account is it?

In this order, in one transaction:

| Who comes from Google | What happens |
|---|---|
| A new subject, with an address that has no account | They get an account at once, without a password |
| A subject that we know | Their account, whatever their address at Google is today |
| A new subject, whose address has an account, and Google handles the emails of that address | The account is linked. Its password stays as it was |
| The same, but Google does not handle the emails of that address | Refused with `google_not_linked`. They sign in with the password, or get a link by email |

### Why the last row is stricter than planned

The plan said to link whenever Google has confirmed the address. [Google's own documentation](https://developers.google.com/identity/gsi/web/guides/verify-google-id-token) warns against that. For an address at another company, such as Yahoo, somebody showed Google once that it was theirs. Since then it may have gone to somebody else.
Google can vouch for an address only when it handles its emails: at `@gmail.com`, or for an organisation that uses Google's mail, which Google tells us in the field `hd`.

So an old owner of an address cannot walk into the account of the new one.

The other way round can happen too: an old owner signs in first and gets an account with an address that is no longer theirs. The new owner gets it back with "Forgot your password?". A password that is chosen with a link by email therefore also removes the link to Google, and all sessions end. With an address that Google handles, the next click on "Continue with Google" links it again.

## Accounts without a password

- `GET /api/v1/me` says `hasPassword`. Without one, the page "Security" offers the link by email and no form.
- Signing in with a password takes as long as ever and fails with `invalid_credentials`, so nobody learns that there is no password.

## Data

`users.password_hash` may be empty, and `users.google_subject` is new and unique. The data model had planned a table `user_identities` for several companies. We have one, and a person has one account there. Signing in by SMS is planned with the column `phone`, so that table would have had one kind of row for ever.

## Settings

| Setting | On a server |
|---|---|
| `POLLUXKART_GOOGLE_CLIENT_ID`, `POLLUXKART_GOOGLE_CLIENT_SECRET` | From the shop's registration at Google (#90). Without them the API does not start |
| `POLLUXKART_GOOGLE_SIGN_IN_PAGE`, `_TOKEN_ADDRESS`, `_KEY_ADDRESS`, `_ISSUER` | **Left out.** Google's real addresses are in `application.yml`. Only a stand-in has others |

A stand-in believes whoever somebody says they are. So only `https://` is accepted, except for `localhost` and the container's name `google`.

## The stand-in

`make up` starts `mock-oauth2-server`, a program by Norway's labour and welfare administration. It checks what Google checks, such as that a code works once and fits the PKCE verifier. Its page asks for an email address and whether Google has confirmed it. The Java tests use the same program.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| They press "Cancel" at Google | Back on the sign-in page, without a message |
| They stay longer than 10 minutes at Google, or open two tabs | `google_failed`, and a new try works. The newer tab wins |
| Google cannot be reached, or is slow | After 2 seconds without a connection, or 5 without an answer, `google_failed`. Email and password still work. Nothing is tried twice, because a code works once |
| Google has not confirmed the address | `google_email_unconfirmed` |
| The account is disabled, or belongs to an admin | `google_failed`, and nothing is linked. The log says why |
| Somebody registered with the form and has not opened the link yet | Google's word is enough, they get the account, and the link is worth nothing any more |
| Two first visits at the same moment | One account, and both are signed in |
| `next` leads to another website | The front page |
| Very many tries from one internet connection | After 100 in 15 minutes `rate_limited` |

## Also changed

- The local front door (Caddy) tells the API which port the browser used, because the API needs it for the address to which Google sends people back.

## What later tickets must do

- **#87 (E06-05, the servers):** the same line in the server's Caddy file, the first two settings, and never the other four.
- **#90 (E06-08, owner):** register the address `https://<name>/api/v1/auth/google/callback`, and ask for `openid` and `email` only. Staging and production do not start without the result.
- **#97 (admins):** they sign in with email and password only.
- **#104 (audit log):** a record when an account is linked. Until then the log has `google_linked`.
- **E17 (legal):** the terms and the privacy notice have to be linked next to the button too, and name Google.
- **E18-03 (alarms):** many `google_sign_in_refused` with `google_failed` mean that Google or our registration has a problem.

## Not settled

Google's [rules for the button](https://developers.google.com/identity/branding-guidelines) ask for the font Roboto. Ours has the shop's own font, because the theme must not change. The picture, the words and the white background follow the rules. Google looks at this only if it reviews the shop's registration. If it objects, the owner decides.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How somebody signs in with Google". The owner can change them.

1. **Link automatically, or ask for the password first?** Automatically where Google handles the emails of the address. Otherwise we ask for the password.
2. **What if the existing account never confirmed its address?** There is no such account.
3. **Can somebody disconnect Google later?** Not at launch. Choosing a password with the link by email does it.
4. **Create the account at once, or show the terms first?** At once. The terms are linked next to the button once they exist (E17).
5. **May admins use Google?** No.
