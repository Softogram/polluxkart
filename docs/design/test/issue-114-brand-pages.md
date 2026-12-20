# Test plan: E09-10 Page of a brand

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #114 (E09-10).
Design: [../low-level/issue-114-brand-pages.md](../low-level/issue-114-brand-pages.md)

What the page has in common with the page of a category is tested there ([issue-112](issue-112-category-listing-page.md)), because it is the same code.

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | A category gets another name | The website hears of every brand with a product in it on sale |
| T1.2 | Another brand has only a draft there, and a third one sells something else | They are not reported |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | `/brands/samsung` | Its products, with filters by category and country, and none by brand |
| T2.2 | Every filter, the order and the page in the address | Reach the API. A brand, a specification and what an advert added do not |
| T2.3 | 1 and 24 products, 2 and 25 brands | Two questions to the API |
| T2.4 | A brand that nobody sells, and one that went away a moment ago | 404. The first one without a question about products |
| T2.5 | Four addresses as search engines see them | Title, canonical address and whether to list them |
| T2.6 | The filters of a category, a brand and a search | Each has its own, and the first one is open |
| T2.7 | Two visitors on the built website, and then news about the brand | One question for both, and one more after the news |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T3.1 | A shopper opens a brand with products in two categories, and filters by category and country | The button says the number before, and the page shows the right product |
| T3.2 | One of its categories gets another name | The kept page of the brand shows it |
| T3.3 | Google's measurement as a phone on a slow connection | At least 90 for speed and 100 for search engines, the largest part within 2.5 seconds, and nothing jumps |

## Not covered

- A shop with thousands of brands. The list of them is read as a whole.

## Seen failing

23 mistakes planted one after another, 3 in the API and 20 in the website.
Two were not noticed at first, and have a test now: the standard order in the address counted as a filter, which hides the page from search engines, and the category filter of the search stood open from the start.
