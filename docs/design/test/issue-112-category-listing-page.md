# Test plan: E09-08 Page of a category

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #112 (E09-08).
Design: [../low-level/issue-112-category-listing-page.md](../low-level/issue-112-category-listing-page.md)

## The API (`make ci-api`)

The lists, filters and orders themselves are tested since #109.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A brand gets another name | The website hears of every category with a product of it on sale, also of the one around it |
| T1.2 | The same brand has a draft in another category | That category is not reported |
| T1.3 | A report about 1000 categories | The website understands it |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | `/c/phones` | Its products with every number from the API, the count, and a link to the next page |
| T2.2 | A category with others inside, and one of those | Links to them at the top, and a page of their own |
| T2.3 | Every filter, the order and the page in the address | Reach the API, prices in paise. A filter that a category does not have, and what an advert added, do not |
| T2.4 | The filters of the API | Each choice with its number and in words: "6.1 inches", "Yes", "India" |
| T2.5 | What the address says | Is ticked in the form, and its list is open |
| T2.6 | The form without our script | Goes to the right page, and keeps the words of a search |
| T2.7 | Three quick ticks | One question to the API, the number on the button, and no change on the page |
| T2.8 | An unreadable amount, no answer from the API, an old answer after a new one | Nothing is asked, the button works without a number, the newest counts |
| T2.9 | The button is pressed | An address without empty parts and without the old page number. No new step for the back button. The panel closes |
| T2.10 | What stands above the products | Each leads to the same list without itself. The order stays. "Clear filters" from two on |
| T2.11 | One is taken away there | The form follows: no tick, no amount, the right number |
| T2.12 | Nothing matches | Names what was chosen, also what nobody offers |
| T2.13 | A page that is gone | Leads to the first one, with status 307 on the built website |
| T2.14 | An unknown category, and one that went away a moment ago | 404. The first one without a question about products |
| T2.15 | The API has a problem | Status 500 without filters. With filters, the reference for our support |
| T2.16 | Eight addresses as search engines see them | Title, canonical address and whether to list them, as in the design |
| T2.17 | 1 and 24 products, 2 and 25 categories | Two questions to the API |
| T2.18 | Two visitors on the built website | One question without filters, and one for each of them with filters |
| T2.19 | The list of products for admins with filters that leave nothing | Each can be taken away there too |
| T2.20 | The size of the page | Below 180 KB of JavaScript, like every page |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with 26 products of two brands from two countries, and with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T3.1 | A shopper goes to a category inside another one, to its second page, and filters by brand and country | The button says the number before, and the page shows as many. The panel of a phone closes |
| T3.2 | They tick something, reload without pressing the button, sort by price, take a filter away, filter so that nothing is left, clear, and go back | Each shows the right products, and one press goes back to before the first filter |
| T3.3 | The same with the keyboard alone | Every field can be reached, and the button at the bottom never covers the one with the focus |
| T3.4 | The same without JavaScript | Works |
| T3.5 | A brand gets another name | The kept page of the category shows it |
| T3.6 | The menu, the tile on the front page and the list of a search that found nothing | Lead to the page of the category |
| T3.7 | Google's measurement as a phone on a slow connection, with 24 products | At least 90 for speed and 100 for search engines, the largest part within 2.5 seconds, and nothing jumps |

We also looked at the page at 360, 768, 1024 and 1366 pixels.

## Not covered

- A category with hundreds of brands. The list would be long. The API answers with all of them.
- Specifications on a card, which do not exist yet.

## Seen failing

73 mistakes were planted into the code one after another (2026-12-20): 5 in the API and 68 in the website.
Eight were not noticed, and have a test now. Examples: only the first of two countries reached the API, the form asked about an amount that nobody can read, and an old answer of the API replaced a newer one.
