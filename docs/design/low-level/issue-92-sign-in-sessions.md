# E07-02 Signing in, staying signed in, and signing out

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/`, `api/app/` and `web/src/app/`. Waiting for review.**
Ticket: #92 (E07-02), part of epic #17.
Test plan: [../test/issue-92-sign-in-sessions.md](../test/issue-92-sign-in-sessions.md)

## Words used below

- **Cookie:** a small text that a browser keeps for a website, and sends along with every request to it.
- **Session:** the time during which somebody is signed in, in one browser.
- **Token:** the long random text in the cookie, which nobody can guess. Whoever has it is signed in.
- **Hash:** a value computed from another one, which cannot be turned back.
- **Filter:** code that every request passes before it reaches its address.
- **CSRF:** another website making a visitor's browser send something to ours.

## What was already decided

- Email and password, and Google, at launch (owner decision, 2026-09-13).
- The first version signed shoppers out after one day. Nobody had chosen that, and shoppers complained (owner decision, 2026-09-13: the concern lives in this ticket).
- 10 tries in 15 minutes for one email address, 100 from one internet connection, and an account is never locked (delegated choice, 2026-12-19).

## The change

### How long somebody stays signed in

| Limit | Length | What it means |
|---|---|---|
| Without a visit | 30 days | Whoever comes once a month never notices it |
| In any case | 180 days | Twice a year, everybody enters their password again |

The table keeps when a session began and when it was last used, and the program knows the two limits. So a shorter limit also counts for sessions that exist already, and #97 can give admins their own.
The last use is written down once a minute at most, because one page asks several times at once.

### What happens

| Address | Takes | Does | Answers |
|---|---|---|---|
| `POST /api/v1/auth/login` | `email`, `password` | Ends the session that this browser had, starts a new one, sets the cookie | 204. Or `invalid_credentials`, `validation_failed`, `rate_limited` |
| `POST /api/v1/auth/logout` | nothing | Deletes the session and the cookie | 204, also when nobody was signed in |
| `POST /api/v1/auth/verify-email` | as before | Signs in too, because the password was entered just now | as before |
| `GET /api/v1/me` | nothing | Nothing | `email` and `role`. Or `unauthenticated` |

The cookie is called `__Host-pk_session`. It holds 32 random bytes. The browser sends it only over HTTPS, shows it to no script, and accepts it from no subdomain.
The database holds only its hash, so a stolen copy of the database signs nobody in.

### Who is asking

`SessionFilter` in `api/app` asks `IdentityApi.whoIs(token)` for every request that brings the cookie. One query reads the session, the role and whether the account is disabled.
So a disabled account, or a role that was taken away, counts from the next request on. In the first version it took up to 24 hours.

- A controller gets the answer with `@AuthenticationPrincipal UserId user`.
- The filter refuses nobody. A cookie that is worth nothing makes a stranger of its owner, and the rules in `SecurityConfiguration` say what a stranger may do.
- It stands before the CSRF check. So the log also says who was refused there, in the field `caller`.

### What a stranger can find out

A wrong password, an unknown address, an address that was never confirmed and a disabled account get the same answer, after the same slow work. Only our log has the reason, without the address.
The page adds for everybody: "If your account is new, open the link in our email first."

### The website

- `/login` goes back to the page that asked for it (`/login?next=/account`), and only to pages of ours.
- `/account` shows who is signed in, and a button to sign out. Orders, addresses and invoices join it with their tickets.
- After signing in or out, `openAnew` loads the next page from the beginning. Next.js keeps pages in the browser's memory, and those were made for the visitor before. The browser's back button does not bring them back either.

## Two faults found on the way

1. **Spring Security took every request with a session for a new sign-in,** and deleted the CSRF cookie with each answer. The website would have fetched a new one before every change. `SecurityConfiguration` turns that off.
2. **The check of `next` let one form of address through** (`/.//other.site`). The browser shortens it to `//other.site`, which is another website. A link to our real sign-in page could have ended on a copy of the shop. Nothing used that check before this ticket.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Phone and laptop | Two sessions. Signing out on one leaves the other alone |
| Somebody signs in twice in one browser | The first session ends |
| A stranger put a cookie into the browser before | Signing in always makes a new token, so the stranger's is worth nothing |
| An old cookie is sent again after signing out | `unauthenticated` |
| Signing out fails, for example without a connection | The page says "You are still signed in", because the computer may be one that others use |
| The database is gone | `service_unavailable`, and not "sign in first" |
| Somebody keeps trying one address | Its owner cannot sign in with the password for that time. The link to reset the password (#94) and Google (#96) still work |

## What later tickets must do

- **#93 (all devices):** the list of sessions, and whether it names the browser. Until then we keep neither the browser nor the internet address.
- **#94 and #95 (passwords):** end the other sessions when the password changes, and a link "Forgot your password?" on `/login`.
- **#96 (Google):** accounts without a password. `Accounts.signIn` must do the slow work for them too.
- **#97 (admins):** 30 minutes without use and 12 hours at most, the second step, and the rule for `/api/v1/admin/**`, which stays closed to everybody until then.
- **#104 (audit log):** a record when somebody keeps failing.
- **#118 (header):** shows whether somebody is signed in.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How long somebody stays signed in". The owner can change them.

1. **How long without a visit?** 30 days.
2. **How long at most?** 180 days.
3. **A box "Keep me signed in"?** No. Everybody stays signed in, and the button to sign out is there for a shared computer.
4. **Lock an account after many tries?** No, only slow the tries down.
5. **An email about a sign-in on a new device?** Not at launch.
6. **Where to after signing in?** Back to the page that asked for it, otherwise the front page.
