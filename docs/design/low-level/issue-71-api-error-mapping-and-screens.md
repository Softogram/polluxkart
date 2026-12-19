# E04-03 What a shopper reads when something fails

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #71 (E04-03), part of epic #14.
Test plan: [../test/issue-71-api-error-mapping-and-screens.md](../test/issue-71-api-error-mapping-and-screens.md)

## Words used below

- **API:** the part of the shop that answers the website's questions about products, carts and orders.
- **Error code:** a fixed word that the API sends with every failure, such as `rate_limited` (#61).
- **Request id:** a code that one request carries through the website and the API, so that its log lines can be found (#62).

## What was already decided

- Colours, fonts and theme stay as they are (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Shoppers see a reference with every error, and nothing tries again by itself (delegated choice, 2026-12-20, "When there is nothing to show").

## The sentences

| When | What the shopper reads |
|---|---|
| Our mistake, or a code that the website does not know | Something went wrong on our side. Please try again in a moment. |
| The shop is down, or our website cannot reach it | PolluxKart is not available for a moment. Please try again soon. |
| The shopper's browser gets no answer | We could not reach PolluxKart. Check your connection and try again. |
| Too many tries | That was a lot in a short time. Please wait a minute and try again. |
| A mistake in a form | Please check what you entered. |
| Too large to send | This is too large to send. Please shorten it, or choose a smaller file. |
| Two people changed the same thing | Somebody changed this at the same time. Please load the page again and repeat your change. |
| The page was open for too long | This page was open for too long. Please load it again and repeat your last step. |
| Not signed in | Please sign in to go on. |
| Not allowed | Your account is not allowed to do this. |
| Not found | We could not find what you were looking for. |

Beside a field of a form:

| Mistake | What the shopper reads |
|---|---|
| Empty | Please fill this in. |
| Wrong length | This is too short or too long. |
| Wrong format | This does not look right. Please check it. |
| Too small or too large a number | This is too small or too large. |
| Anything else | Please check this. |

They are in `web/src/lib/api/explain.ts`. Each feature ticket adds the sentences for its own codes.

## The change

| Part | What it does |
|---|---|
| `explain` | Finds the sentence for an error. A new code without a sentence fails the type check |
| `mistakesIn` | Sorts the API's mistakes onto the fields of a form. What belongs to no field shows above the form |
| `PageFailed` | What a visitor's page shows when its data did not come |
| `error.tsx`, `global-error.tsx` | The last resort, when a page or the frame around it broke |
| `not-found.tsx` | The page for an address that does not exist |
| `signInAddress`, `pageAfterSignIn` | The way to the sign-in page and back |

### The way back after signing in

The address to return to stands in the link. Anybody can write such a link.
Without a check, our real sign-in page could send a shopper on to a copy of the shop.
So `pageAfterSignIn` reads the address the way a browser does, and refuses every other website.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A page for everyone (a product) cannot be renewed | It lets the error through, and Next.js goes on showing the last good copy |
| Next.js steers by throwing (redirect, not found) | `PageFailed` passes on everything that is not an error of the API |
| Our website cannot reach the API | The shopper's connection is not blamed. The website's log has the error and the request id |
| A page breaks by a mistake in our code | The browser gets no detail, only a number that the website's log has too |

A visitor's page that shows `PageFailed` answers with status 200, because it is a complete page.
Outages are seen through the health checks (#63) and the log, and not through the status of these pages.

A loading screen above a page starts the answer with status 200, before anybody knows that a product is missing.
Search engines would then keep the address. So product pages get no loading screen above them.

## What later tickets must do

- **E07-02 (#92):** use `pageAfterSignIn` after signing in.
- **E09:** put the search box and the main categories on the not-found page.
- **Each feature ticket:** sentences for its own codes, such as `price_changed`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md). The owner can change them.

1. **A reference for support?** Yes, called "Reference".
2. **Who approves the words?** They are listed above. Any of them can change at any time.
3. **What does "page not found" offer?** The way to the shop, later also search and categories.
4. **Which language?** English, as decided for the whole website for now.
