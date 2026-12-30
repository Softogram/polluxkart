# Test plan: E09-21 The bar with news above the header

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-31), every row passed.**
Ticket: #438 (E09-21).
Design: [../low-level/issue-438-news-bar.md](../low-level/issue-438-news-bar.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API that counts what it is asked (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Kept answer:** an answer of the API that the website keeps for everybody under a tag, until our API names that tag after a change.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

The bar is one row that every test shares, so each test that writes a sentence takes it away again, also when it fails.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `catalog/NewsBarTest`, `catalog/WebsiteNewsTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `make ci-heavy`, on GitHub |
| Component | `ShopFrame.test.tsx`, `web/src/app/admin/news-bar/`, the history's `words.test.ts`, `web/src/lib/api/catalog.test.ts`, `web/tests/contrast.test.ts` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/news-bar.spec.ts` | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| An admin writes, changes and removes the sentence, and two admins at once get 409 | I2, I6, I7, W5, W6, E1, E5 |
| With a sentence, every page for shoppers shows it above the header | W1, W9, E2 |
| Without one there is no bar at all | I1, W2, E1, E5 |

## Integration tests

`NewsBarTest` holds I1 to I11, and `WebsiteNewsTest` holds N1.

| Id | What | Expected |
|---|---|---|
| I1 | A new shop | `GET /api/v1/news-bar` answers `{"sentence": null}` with 200, and the admin's answer has a version |
| I2 | An admin writes a sentence, changes it and takes it away | Read back from the table, by a stranger and by the admin, one new version each, and three entries in the history with before and after |
| I3 | Spaces at the ends, double spaces, a tab and a line break; then only spaces | One line with single spaces; no bar |
| I4 | A sentence that looks like a link in HTML | Kept and answered letter by letter |
| I5 | A save that changes nothing, also typed in another way, and taking away a bar that is not there | No new version and no entry |
| I6 | Two admins save with one version at once | One 204 and one 409 `concurrent_update`, one new version, and no entry for the refused one |
| I7 | An old version with a sentence and without one, and no version | 409 and nothing changes; 400 |
| I8 | 120 letters, and 121 | Taken; 400 `validation_failed` naming `sentence` with `invalid_length`, and the bar stays |
| I9 | A stranger, a shopper, an admin without a code, and an admin | All four read the same sentence. The first three can neither read the admin's answer nor change the bar: 401 `unauthenticated`, 403 `forbidden`, 403 `totp_required` |
| I10 | `GET /api/v1/news-bar` | One query of the catalog schema |
| I11 | The table itself | One row. The shop may read and change it, and never add a row or delete it. The database refuses a second row, an empty sentence and 121 letters |
| N1 | A sentence written, then taken away; then a save without a change and one with an old version | The website hears the tag `news-bar` alone, once for each of the first two, and nothing for the rest |

## Component and build tests

| Id | What | Expected |
|---|---|---|
| W1 | The frame with a sentence | A region "News" with exactly that text, right after "Skip to content" and right before the header. The drawing is hidden from screen readers, nothing can be pressed, and the bar has three elements |
| W2 | No sentence | No region, and the header comes right after "Skip to content" |
| W3 | A sentence that looks like a link in HTML, with a web address in it | Shown as letters, and no link |
| W4 | The API fails for the news | The page opens without the bar, with its categories, and the problem is written into the log |
| W5 | The form of admin | Sends what was typed with the version that it showed. An empty field, or only spaces, sends `null` and says that there is no bar now. The field shows the sentence as the shop keeps it once somebody saved, also after somebody typed into it |
| W6 | The form when the shop refuses | After a 409 it says that somebody else was faster, and what was typed stays. A mistake stands at the field. Its limit is the one of the API |
| W7 | The page `/admin/news-bar` | Shows the bar as shoppers see it, or says that there is none. When the API fails it says so with the reference |
| W8 | The history of changes | "News bar changed" in the group Catalog, leading to the page, with "no bar" for nothing |
| W9 | The built website: the front page, a category, signing in and a page that does not exist, each by another visitor | Each shows the bar before the header. The API is asked once, without a cookie, and once more only after the news `news-bar` |
| W10 | The tags that the website takes from the API | `news-bar` is one. `news` and `news-bar:1` are refused |
| W11 | 2 or 20 categories | The same calls, with one for the news |
| W12 | The colours of the bar | Listed in the contrast test, at 14.89 to 1 |

## Browser tests

`news-bar.spec.ts` runs on a phone, an iPhone and a laptop, against the whole shop in containers.
axe looks at each page, no page is wider than the screen, and nothing to press is below 44 pixels.

| Id | What | Expected |
|---|---|---|
| E1 | An admin opens "News bar" from the menu of admin, and saves a sentence with spaces around it | First "There is no bar.", then "Saved.", the bar as shoppers see it, and the field as the shop keeps it. No bar on the first page of admin |
| E2 | The front page, a search, signing in, the account, the cart, the page about the shop, a page that does not exist, and a stranger on the page of a product that does not exist | Each shows the sentence within seconds of the save, at the very top, as wide as the screen, and the header begins where the bar ends |
| E3 | Scrolling down the front page | The bar is out of sight. On a laptop the whole header stays |
| E4 | 120 letters W in one word | It breaks into lines, and the page stays as wide as the screen |
| E5 | The admin empties the field and saves | "There is no bar.", and the header of the front page begins at the very top again |

## Planted mistakes

Each mistake was planted alone in a throw-away copy, and the tests above ran against it.

| Where | Mistakes | Noticed |
|---|---|---|
| The API (`m438.py`) | 19 | 19 |
| The website (`w438.py`) | 28 | 28 |
| What the website keeps (`w438b.py`) | 2 | 2 |

The copy without a mistake passed every test.

**One was not noticed at first:** a field that keeps what was typed after a save, instead of what the shop keeps.
The test of W5 had not typed anything, and a field that nobody touched follows a new sentence by itself.
It types first now, and notices the mistake.

The API's mistakes: an old version taken, no lock, a change that keeps its version, a save without a change that leaves a trace, no history, before and after in each other's place, a subject in the history, the website never told, told another tag or told that every list is old, spaces kept, a longer sentence taken, one letter fewer, the version for everybody, the bar for signed-in people only, and in the table a second row, rows added and deleted, an empty sentence and 121 letters.
The website's mistakes: no bar in the frame, a bar without a sentence, the bar below the header, a problem of the API that breaks the page or is not written down, a region without a name, a drawing that a screen reader reads out, the sentence drawn as HTML, an alert on every page, a faint pair and one that nobody listed, one more element, the version of nothing sent, an empty sentence sent, the wrong words once the bar is gone, no new page after a save, the old field after it, no limit or another one in the hint, no mistake at the field, no word after a 409, the admin's page without the bar or without a word that there is none, no link in admin's menu, the history without its link, without "no bar" or in another group, and the news refused.
What the website keeps: the answer kept under another tag, and asked anew for each visit.

## Tried by hand in the running shop

The whole shop ran in its containers on the laptop, and photos were taken on a laptop and a phone: without a sentence, with the example of the owner's pick, with 119 letters, scrolled down, on a phone 320 pixels wide, with the link "Skip to content" in sight, and of the page of admin.

- The bar is 44 pixels high on the laptop, also with 119 letters.
On a phone 360 pixels wide it is 56 high with the example and 76 with 119 letters.
- **The first photos on the phone showed a mistake that no test had:** the megaphone stood alone at the left edge, far from a sentence of two lines.
It stands in the text now, right before the first word.

## What is not tested here, and why

- **Whether the news is true and no hurry.** An admin writes it, and the hint of the form says what the bar is for.
- **More than one sentence, links and times.** They are cut, see the design.
