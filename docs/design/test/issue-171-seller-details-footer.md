# Test plan: E17-03 Seller details in the footer

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29), every row passed.**
Ticket: #171 (E17-03).
Design: [../low-level/issue-171-seller-details-footer.md](../low-level/issue-171-seller-details-footer.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API that counts what it is asked (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Kept answer:** an answer of the API that the website keeps for everybody under a tag, until our API names that tag after a change.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, address, GSTIN, email address and phone number in the tests is made up.**
The real values stand only in the owner's private operations reference, and no test, log or photo holds them.
The settings and the contact are one row each that every test shares, so each test that changes them puts them back as a new shop has them, also when it fails.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `SavedSettingsTest` in `api/invoice/` | `./mvnw -B test -pl invoice -am` in `api/` |
| Integration | `invoice/SellerDetailsTest`, `invoice/internal/SellerNewsTest`, `catalog/WebsiteNewsTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `./mvnw -B test -pl app -am`, on GitHub |
| Component | `ShopFrame.test.tsx`, `web/src/app/admin/tax-settings/`, `web/src/lib/tax-settings.test.ts`, `web/src/lib/api/catalog.test.ts`, the history's `words.test.ts`, the front page's `page.test.tsx` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/seller.spec.ts`, and the links of `web/e2e/frame.spec.ts` | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| Every page for shoppers shows the legal name, the registered address, the GSTIN, customer care and the grievance officer | W1, W2, W9, E2, E3 |
| Admins type the values in, and none stands in the code | I4, I6, W7, E1 |
| A shop without the values shows nothing half and tells its admin what is missing (in place of "stops the build or the start", see the design) | U1, I1, I2, W4, W8 |
| Kept pages read no cookie, and a change reaches them at once | N1, N2, W9, W11, E4 |
| The number of calls of a page does not grow with the shop | I15, W6, W9 |
| No page of admin shows the footer details | E1 |
| Nobody else changes them | I14, the sweep |

## Unit test

| Id | What | Expected |
|---|---|---|
| U1 | What an invoice needs and what a page shows, of one moment of the settings | A page shows the seller only with the details and the contact, and needs no signature. An invoice needs the details and the signature, and no contact |

## Integration tests

`SellerDetailsTest` holds I1 to I17, `SellerNewsTest` holds N2, and `WebsiteNewsTest` holds N1.

| Id | What | Expected |
|---|---|---|
| I1 | A new shop | `GET /api/v1/seller` answers `{"seller": null}` with 200. The admin's page has a contact of nulls, and `shownOnPages` is false |
| I2 | The details alone, then the contact alone, then both | No seller, no seller, then all of it, also without a signature. `complete` stays false until the signature comes |
| I3 | What everybody reads | Exactly the legal name, the GSTIN, the address with its state, customer care and the grievance officer. Never the prefix, a version, the signature or `complete` |
| I4 | An admin saves the contact | Read back from the table, from the page and in one history entry `SELLER_CONTACT_CHANGED` with all four fields, from nothing |
| I5 | A second save with another phone | One more entry, with only the phone |
| I6 | `+91 98765 43210`, `+919876543210`, `09876543210`, `98765-43210`, spaces at the ends and between words | Kept as `9876543210`, and the email and the name without the spaces |
| I7 | A save that changes nothing, also typed in another way | No new version and no history entry |
| I8 | Two admins save with one version at once | One 204 and one 409 `concurrent_update`, one new version, and no entry for the refused one |
| I9 | An old version, and no version | 409 and nothing changes; 400 |
| I10 | The details and the contact saved one after the other, each with the version that its form showed | Each is taken: neither version moves when the other form is saved, and the details' form never empties the contact |
| I11 | Each field left out, or only spaces | 400 `validation_failed` naming exactly that field with `required` |
| I12 | An email without an at sign, without a dot after it, with a space or without a name; a phone that begins with 5, has 9 or 11 digits, is a landline, is toll-free, or has a letter | 400 naming that field with `invalid_format`, and nothing changes |
| I13 | 100 letters of a name and of a designation, and an email of 254 signs; one sign more | Taken; refused with `invalid_length` |
| I14 | A stranger, a shopper, an admin without a code, and an admin | All four read the same seller. The first three cannot change the contact: 401 `unauthenticated`, 403 `forbidden`, 403 `totp_required` |
| I15 | `GET /api/v1/seller` of a new shop and of a full one | One query of the invoice schema each |
| I16 | The table itself | One row. The shop may read and change it, and never add a row or delete it. The database refuses a second row, a wrong email, an email of 255 signs, a phone with `+91` or beginning with 5, an empty name, a designation of 101 letters, and half a contact |
| I17 | A save of the contact, once an invoice could be issued | The details, the signature and `complete` are as they were, and the signature's version still takes a new picture |
| N1 | The details saved, the contact saved, another city; then a new signature and saves without a change | The website hears the tag `seller` once for each of the first three, and nothing for the rest. Each news is stored with its change |
| N2 | A new invoice prefix and a new signature, in a year without invoices; then another address and state | No news for the first two, one for the last |

## Component and build tests

| Id | What | Expected |
|---|---|---|
| W1 | The frame with a seller | Under the links, a region "Who sells" with the groups "Who sells", "Customer care" and "Grievance officer", each a list of a label and its value in this order. The state in words, the phone as "98765 43210", four links `mailto:` and `tel:+91...` |
| W2 | A grievance officer with an email and a phone of their own | Their own links, after those of customer care |
| W3 | An address without a second line | No empty line |
| W4 | No seller | No region, no GSTIN, no word about customer care or the grievance officer, and no `mailto:` or `tel:` link |
| W5 | The API fails for the seller | The page opens, the footer keeps its five links, and the problem is written into the log |
| W6 | 2 or 20 categories, and 1 or 12 products on the front page | The same calls: the session, the cart, the categories and the seller |
| W7 | The form "Customer care and complaints" | Shows what the shop keeps, is empty in a new shop, sends all four fields with the contact's own version, asks for every field, refuses what is no email address before it sends, puts a mistake of the API at its field, keeps what was typed after a 409, and has the limits and the kinds of field of the API |
| W8 | The page `/admin/tax-settings` | Says what an invoice needs and what every page still needs, in words, also that every page shows who sells while an invoice still needs the signature. Its three parts stand in the order details, customer care, signature |
| W9 | The built website: the front page, a category, signing in and a page that does not exist, each by another visitor | Each shows the seller. The API is asked once, without a cookie, and once more only after the news `seller` |
| W10 | The history of changes | "Customer care changed" in the group Invoices, leading to the tax settings, with the phone written as on the footer |
| W11 | The tags that the website takes from the API | `seller` is one. `seller:pk` and `sellers` are refused |

## Browser tests

`seller.spec.ts` runs on a phone, an iPhone and a laptop, against the whole shop in containers.

| Id | What | Expected |
|---|---|---|
| E1 | An admin types the contact in at `/admin/tax-settings`, the phone as `+91 98765-43210` | "Saved.", the phone kept as `9876543210`, "Every page of the shop shows who sells.", and no region "Who sells" on the admin page. axe finds nothing |
| E2 | The front page, a search, signing in, the account, the cart, the page about the shop and a page that does not exist | Each says the same in its footer. axe finds nothing, no link is below 44 pixels, and no page is wider than the screen |
| E3 | The links, and a stranger on the page of a product that does not exist | Four links `mailto:` and `tel:+91...`; the stranger reads the same |
| E4 | Another designation | Every page shows it within seconds, long before the five minutes after which a kept answer is renewed. Then the made-up one comes back |
| E5 | Every link above and below a page (`frame.spec.ts`) | Leads to a page of the shop, or is an email or a phone of the seller |

## Planted mistakes

Each mistake was planted alone in a throw-away copy, and the tests above ran against it.

| Where | Mistakes | Noticed |
|---|---|---|
| The API (`m171.py`) | 28 | 28 |
| The website (`w171.py`, and `w171c.py` after the lines of the address got a key each) | 27 | 27 |
| What the website keeps (`w171b.py`) | 2 | 2 |

Each one was noticed by at least one test, and the copy without a mistake passed every test.

The website's mistakes: no seller in the frame or the footer, a problem of the API that breaks the page or is not written down, the state as a code, a second line left out or empty, a phone without `+91` or as ten digits in a row, no designation, the officer at customer care's email or phone, a region without a name, an email that opens nothing, the pages said to need no contact or to show the seller with the details alone, no form or no sentence on the admin page, the version of nothing sent, any email sent, no new page after a save, no longest name, the history with ten digits in a row or without its link or in another group, the news `seller` refused, and the town without its pincode.
What the website keeps: the answer kept under another tag, and asked anew for each visit.

The API's mistakes: half a seller shown, a page that needs the signature, an invoice that needs the contact, another state, the officer at another phone, the admin page saying that it is shown, the contact not read, the phone read as the email, a save that keeps its version, no lock, an old version taken, a save without a change that leaves a trace, no history or no phone in it, the website never told of the contact or of the details, told of a new prefix, told nothing by the program, told another tag, `+91` not put right, any phone or email taken, a longer name, a name of spaces, the seller for signed-in people only, a second row allowed, half a contact or `+91` in the table.

## Seen failing on GitHub, and what changed

The first run of the heavy checks failed in two tests of this ticket, and in nothing else.

- **N1 counted one news too many.** It counted the news since the test began, by their date. The library that stores the news dates them by the shop's clock, and the tests of identity move theirs an hour and more ahead. On GitHub, their data export saved the settings before N1 began, and its news bore a later moment. N1 now counts what the test itself added.
- **E1 failed on the iPhone and the laptop, and on the phone at its end.** The phone's run had left the same contact behind, so the save changed nothing, and the form kept what was typed (`+91 98765-43210`) instead of what the shop keeps. E1 now stores another contact first, through the API. On the phone, the page that does not exist answered 404, which a test has to declare.
- **Run again in the shop on the laptop, E1 found two more waits it lacked.** axe looked at the cart while it still said that it loads, which has no level-one heading, so each page now waits for its heading. And Safari broke off the page that the test ended on while it still refreshed after the last save ("TypeError: Load failed"), so each save now waits for the new form that the refresh draws.

## Tried by hand in the running shop

The whole shop ran in its containers on the laptop, with the made-up seller of the tests, and photos were taken on a phone and a laptop:

- The admin page before and after the contact was typed in, with "Every page of the shop shows who sells." and the new form between the details and the signature.
- The footer of the front page, of signing in and of a page that does not exist: three groups under the links, side by side on the laptop and one under the other on the phone.
- The longest email that the shop takes, on a phone 320 pixels wide: it breaks over several lines, and the page stays 320 pixels wide.

The API's log held no error, and none of the made-up values of the contact.

## What is not tested here, and why

- **The real values.** They stand only in the owner's private reference, and the launch (#186) checks the real footer by eye.
- **Whether the law is met.** That is a question for the owner's lawyer, asked on #171.
- **The pages about the law and their links.** They come with #169 and #170.
