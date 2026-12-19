# E07-01 How somebody gets an account

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/` and `web/src/app/(auth)/`. Waiting for review.**
Ticket: #91 (E07-01), part of epic #17.
Test plan: [../test/issue-91-registration-email-verification.md](../test/issue-91-registration-email-verification.md)

## Words used below

- **Hash:** a value computed from another one, which cannot be turned back. We keep hashes of passwords and of links, never the originals.
- **Argon2id:** a way to hash passwords that is slow and needs much memory on purpose, so trying out a stolen list takes years.
- **Token:** the long random text in a link, which nobody can guess.
- **Fragment:** the part of an address after `#`. A browser keeps it to itself and never sends it to a server.
- **citext:** a kind of column in PostgreSQL that ignores capitals.

## What was already decided

- People sign in with an email address and a password, or with Google (owner decision, 2026-09-13).
- Nothing is carried over from the first version, so everybody registers again (owner decision, 2026-09-13).
- The form answers the same whether an address has an account or not (security checklist).

## The change

| Step | What the shopper does | What happens |
|---|---|---|
| 1 | Fills in email and password at `/register` | A row in `identity.registrations` for 24 hours, and an email with a link. **No account yet** |
| 2 | Opens the link, `/verify-email#<token>` | The page asks for the password. Nothing has been sent yet |
| 3 | Enters the same password | The account begins, `UserRegistered` is published, and all waiting registrations of the address are deleted |

### Why the link and the password, and not the link alone

Suppose a stranger enters Priya's address with a password of their own. Priya gets our email and may well open the link.
If that were enough, there would be an account with Priya's address and the stranger's password. Priya would put addresses and orders into it, and the stranger could read them.

The link shows that the address is yours. The password shows that you are the one who filled in the form. Only both together make an account.
Each registration has its own link and its own password, so one by a stranger changes nothing for Priya.

### Why there is no account before that

Every account then has a confirmed address, always. No other part of the shop has to ask about it, and nobody can forget to.

### The two addresses

| Address | Takes | Answers |
|---|---|---|
| `POST /api/v1/auth/register` | `email`, `password` | 204 in any case. Or `password_too_common`, `validation_failed`, `rate_limited` |
| `POST /api/v1/auth/verify-email` | `token`, `password` | 204. Or `wrong_password`, `link_expired`, `rate_limited` |

"Send it again" on the website sends the form again, so it needs no address of its own and has the same limits.
An address that has an account gets the email "You already have a PolluxKart account".
Both cases take the same time, because the slow part, the hash, comes before the question whether there is an account.

### Passwords

- 8 to 128 characters, in any alphabet, and no rule about capitals or digits.
- Refused: about 38,000 that people use most, the email address itself, and its part before the `@`.
- Argon2id with 19 MB and 2 rounds, the numbers of OWASP, the usual guide to safe websites. At most 4 at once, because each needs its memory for a moment.

### Forms on the website

`useForm` in `web/src/components/ui/` is how every form works from now on:

1. The rules stand in the HTML of the fields (`required`, `type="email"`, `minLength`), and the browser checks them.
2. The API checks everything again.
3. The mistakes of both appear at the same field in the same words, and the first one gets the focus.

It is less than 70 lines, so shoppers do not download react-hook-form and zod, which [stack.md](../../platform/stack.md) had planned.

### HTTPS on your own computer

Our cookies may travel only over HTTPS. Chrome makes an exception for `localhost`, and Safari does not, so no form could be sent from there.
`make up` therefore opens a second address, `https://localhost:8443`. The browser tests use it. They are the first that change something from a real browser, and found this.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The link is opened after 24 hours, twice, or with a letter missing | `link_expired`. The page leads to sign-in and to the form |
| The password does not match the form | `wrong_password`, 10 tries in 15 minutes for each link |
| The form was sent twice with two passwords | Each link works with the password that went with it. The first one used wins, and the other ends |
| Two links of one address at the same moment | One account. The other gets `link_expired` |
| `Priya@Example.com` and `priya@example.com` | The same account |
| The mail program opens links by itself to check them | Nothing happens, because the password is missing |
| The email never arrives | "Send it again", three times an hour. An email that cannot be sent is in the [runbook](../../platform/runbook.md) |
| The link is opened on another device | Works, because nothing is kept in the browser |
| The button is pressed before the page's script has loaded | The browser shows the empty form again. The password is not in the address |

## What later tickets must do

- **#92 (sign-in):** `role` and `status` for accounts, and sign the shopper in right after step 3. Somebody who has not confirmed gets the same answer as an unknown address.
- **#94 (password reset):** its link has the secret after the `#` too, and the email about an existing account gets a link to it.
- **#96 (Google):** an account without a password.
- **#103 (templates):** the final wording of both emails.
- **E16-09 (consent) and E17 (legal pages):** links to the terms and the privacy policy on the form, once the pages exist.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How somebody gets an account". The owner can change them.

1. **How long does the link work?** 24 hours.
2. **What can somebody do before confirming?** Everything that needs no account, such as filling a cart. Ordering needs the account.
3. **Which password rules?** 8 characters at least, and not one of the most common.
4. **What does the form ask for?** Email and password. A name comes with the first delivery address.
5. **A checkbox for the terms?** No. The form says what the address is used for.
6. **Does the owner of an address hear about a second registration?** Yes, by email.
