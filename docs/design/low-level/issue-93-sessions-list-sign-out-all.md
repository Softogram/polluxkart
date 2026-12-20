# E07-03 Where somebody is signed in

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/identity/` and `web/src/app/(shop)/(account)/account/security/`. Waiting for review.**
Ticket: #93 (E07-03), part of epic #17.
Test plan: [../test/issue-93-sessions-list-sign-out-all.md](../test/issue-93-sessions-list-sign-out-all.md)

## Words used below

- **Session:** the time during which somebody is signed in, in one browser. See [#92](issue-92-sign-in-sessions.md).
- **Device:** the same thing in words that a shopper uses. Two browsers on one laptop are two devices here.
- **User agent:** the text in which a browser says what it is, with every request.
- **IP address:** the number of the internet connection that somebody uses.

## What was already decided

- Sessions work as built in #92: 30 days without a visit, 180 days at most, kept in our database, and over as soon as their row is gone.
- Asking for something that belongs to somebody else gets the same answer as asking for something that does not exist (security checklist).

## The change

Somebody lost their phone, or forgot to sign out on a computer that others use. They open "My account", then "Security", and end it from there.

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/me/sessions` | Lists where the caller is signed in. The device that asks comes first | `items`, each with `id`, `browser`, `signedInAt`, `lastUsedAt`, `current` |
| `DELETE /api/v1/me/sessions/{id}` | Ends one of them | 204. Or `session_not_found`, also when it is somebody else's |
| `POST /api/v1/auth/logout-others` | Ends all but the one that asks | 204 |

A session that ended is refused with the next request, because #92 asks the database every time.

### What we keep about a device

Only a name that its owner recognises, such as "Chrome on Android". `BrowserName` finds it in the user agent when somebody signs in. The text itself is not kept, and neither is the IP address.
The name is deleted with the session.

The plan was to keep the IP address and the whole text. Both are personal data, and neither helps a shopper: a mobile network gives the same phone another address every day.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A browser that `BrowserName` does not know | The system alone, such as "Linux". Without either, the page says "Unknown browser" |
| An iPad | Says that it is a Mac, because its browser does |
| Somebody ends the session that asks, through the API | It ends like any other. The page offers no button for it, because "Sign out" is on "My account" |
| The device was signed out already | The page says so and loads the list again |
| The caller was signed out meanwhile, from another device | The page leads to sign-in and back |
| Signed in before this change | "Unknown browser", until they sign in again |

## Also changed

- The tests of identity share one start of the program (`IdentityIntegrationTest`). Each of the coming tickets would otherwise have started its own.
- `RetryButton` had a line that TypeScript could read in two ways, depending on which file it read first. Lint refused it once a new file changed that order.

## What later tickets must do

- **#95 (password):** its form joins the page "Security", and calls `endOtherDevices`.
- **#104 (audit log):** a record when all other devices are signed out. Until then it is in the log, as `other_devices_signed_out`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What we show and keep about a device". The owner can change them.

1. **What does the list show?** The browser and system, when it signed in and when it was last used. No place and no IP address.
2. **How long are these details kept?** As long as the session, and no longer.
3. **Does "Sign out everywhere else" end this device too?** No.
4. **An email about it?** No.
