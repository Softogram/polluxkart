# Test plan: E09-07 Front page

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #111 (E09-07).
Design: [../low-level/issue-111-home-page.md](../low-level/issue-111-home-page.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | `GET /api/v1/products` with products of several categories and brands | All of them, the newest first |
| T1.2 | A draft, and a product that was taken off the shop | Are not there |
| T1.3 | Filters, orders, pages and the number of results | As in a list of a category |
| T1.4 | Nothing is on sale | An empty list, and not an error |
| T1.5 | With 4 and with 300 products | As many questions to the database |
| T1.6 | Who may call it (`WhoMayCallWhatTest`) | Everybody |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Categories, with and without others inside them | A tile for each, which leads to it, with the names of those inside |
| T2.2 | Three products | Their cards in the order of the API. Only the first picture is loaded at once |
| T2.3 | Nothing is on sale | Says so. No product, no price, no heading above nothing, and the promises |
| T2.4 | 2 and 20 categories, 1 and 12 products | As many questions to the API, also together with the header |
| T2.5 | The API has a problem | The page fails, and shows no product. On the built website: status 500, and before that the kept page |
| T2.6 | The built website without JavaScript | The product and its price stand in what the server sends |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T3.1 | An admin puts a product on sale | It stands first on the front page, with its category |
| T3.2 | They change its price | The front page shows the new one |
| T3.3 | A shopper presses the tile of its category | Finds the product |
| T3.4 | Google's measurement as a phone on a slow connection, with 12 products | At least 90 for speed and 100 for search engines, the largest part within 2.5 seconds, and nothing jumps |

We also looked at the page at 360 and at 1366 pixels, with products and without.

## Not covered

- Real photos. The pictures of these tests are painted, and as large as real ones.

## Seen failing

22 mistakes were planted into the code one after another (2026-12-20): 5 in the API and 17 in the website. Two were not noticed, and have a test now: the order that somebody chose was lost in the list of the whole shop, and a tile had an empty line when its category has nothing inside.
