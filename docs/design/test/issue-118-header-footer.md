# Test plan: E09-14 Header and footer

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #118 (E09-14).
Design: [../low-level/issue-118-header-footer.md](../low-level/issue-118-header-footer.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | `GET /api/v1/auth/session` as a stranger, a shopper without and with a name, and after signing out | 200 each time. Signed in or not, and the name |
| T1.2 | An admin before and after the code of their app | A stranger, then signed in |
| T1.3 | Who may call it (`WhoMayCallWhatTest`) | Everybody |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | **Every page for shoppers on the built website, also one that somebody adds later,** and one that does not exist | One header, one footer and the menu |
| T2.2 | The admin area | Its own header, and no menu |
| T2.3 | The menu with categories inside a category; with none | Every one is a link at its place; no button at all |
| T2.4 | 2 and 20 categories | As many questions to the API |
| T2.5 | Two visitors, then a change by an admin | The API is asked once for both, without their cookies, and once more after the change |
| T2.6 | The API has a problem, or is gone | The page comes without the menu, and the problem is in the log |
| T2.7 | The logo above and below the page | Each has colours of its own |
| T2.8 | The panel: its buttons, a link in it, the dark area, something else in it | Opens, closes, closes, closes, stays. The buttons also tell the browser itself what to do |
| T2.9 | The account: nobody knows yet, a stranger on three pages, a shopper with and without a name, the API has a problem, the back button | What the table in the design says, with the way back |
| T2.10 | Signing in from a page about signing in | Plain `/login` |
| T2.11 | An account was confirmed; a name was changed | The header asks again |
| T2.12 | The search on `/search` and elsewhere; 100 letters; an emoji at the place where it is cut | Holds the search there only, and never half a letter |
| T2.13 | JavaScript of each page | At most 180 KB |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T3.1 | By thumb: open the menu and choose a category | Its products, the panel is closed, and the search holds its name |
| T3.2 | By keyboard alone: open, close with Escape, open, go round with Tab, choose | The focus goes back to the button, never leaves the panel, and the category opens |
| T3.3 | Without JavaScript: the menu, the search and the account | All three work |
| T3.4 | A press beside the panel, and scrolling behind it | It closes. The page behind it does not move |
| T3.5 | Every link above and below a page | Answers 200 on our own address, and none is `#` |
| T3.6 | Tab and Enter at the beginning of a page | Past the header, into the page |
| T3.7 | Scroll to the end | The header is in sight on a laptop, and gone on a phone |
| T3.8 | Search, sign in from the header, change the name, sign out | Back at the same search, then the name, the new name, and "Sign in" |
| T3.9 | Every kind of page, an address that does not exist, and a page that finds nothing itself | Have one header with the search, and one footer |

We also looked at the pages at 360 and at 1366 pixels, with a category whose name is very long.

## Not covered

- The seller's details and the links about the law. They come with #171 and #170, with their tests.
- Browsers from before 2026, in which our script opens the panel. T2.8 tests the script, and no such browser runs here.

## Seen failing

53 mistakes were planted into the code one after another (2026-12-20): 4 in the API and 49 in the website. One was not noticed: a heading "Or look at what we sell" above nothing. It has a test now.

Also found while building, and repaired:

- A page that finds nothing itself showed the header and the footer twice, one inside the other (T3.9).
- A category with a long name made the page for missing addresses wider than a phone. It was there since #110.
- The links "Audio" in the footer were 38 pixels wide, too narrow for a thumb.
- Grey behind the footer made the "Kart" of the logo harder to read than it is anywhere else, so the footer is white.
- The test of the closed port of our API skipped itself on a computer without Wi-Fi. It fails now and says why (`HealthTest`).
