# E09-13 Sitemap of products, categories and brands

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `web/src/app/sitemap.ts` and `api/catalog/`.**
Ticket: #117 (E09-13), part of epic #19.
Test plan: [../test/issue-117-catalog-sitemap.md](../test/issue-117-catalog-sitemap.md)

## Words used below

- **Sitemap:** the file `/sitemap.xml`, a list of our pages made for search engines.
- **Slug:** the last part of a web address, such as `samsung-galaxy-a56` in `/p/samsung-galaxy-a56`.
- **Kept answer:** what the API said once, and the website uses for everybody until it changes (#72).
- **Cursor:** a mark that says where the next part of a long list begins.

## Why

A search engine finds a page by following links.
A product on the fourth page of a large category is found late, or never.
The sitemap names every page at once, and the owner will give it to Google at launch (#187).

Until now it had two entries, the front page and "About us".

## The change

### What stands in the list

| Entries | Where they come from |
|---|---|
| `/` and `/about` | A list in `sitemap.ts`. Every new page for everybody joins it |
| `/c/<category>`, also those inside another one | The kept answer of the menu. It has only categories with something on sale |
| `/brands/<brand>` | The kept answer of the page of a brand. It has only brands with something on sale |
| `/p/<product>` | The new address of the API, below |

Each page stands there once.
A version of a product, a filter, the second page of a list, the search, a comparison, the cart, the account and the admin area never do.

Each entry is only an address.
There is no time of the last change, because the database does not know one for products, and search engines stop believing a wrong one.
There are no pictures, because each page names its own (#116).

### The API

`GET /api/v1/product-addresses` gives the slugs of all products on sale, from A to Z, and is open to everybody.

```
{ "items": ["boat-airdopes-141", "samsung-galaxy-a56"], "nextCursor": "samsung-galaxy-a56" }
```

One answer has at most 1000. `?cursor=samsung-galaxy-a56` gives the next part, and `nextCursor` is `null` at the end.

**The next part begins behind an address, and not behind a number of products.**
When somebody adds or removes a product between two parts, a number would leave one out or name one twice.

The lists of the shop (`GET /api/v1/products`) could have been used too.
But each of their answers also counts all filters and finds prices and pictures, for nothing, and has at most 100 products.

### How often the database is asked

The website asks for one part after another, never for two at once.
All answers are kept under the tag `home`, which the API reports after every change in the shop.
So whoever opens the list a thousand times asks the database nothing, and a product that is not sold any more leaves it at once.

### One file

Search engines take 50,000 addresses in one file.
From 40,000 on, an error in our log says that the list must be split, and what does it.
Nothing breaks before that, and the file never has more than 50,000.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A product, a category or a brand with nothing on sale any more | It leaves the list, because its page answers "not found" |
| An empty shop | The two pages of our own |
| The API does not answer | Status 500, and no list. Search engines come again. Half a list would say that the other products are gone |
| The website is built while no API is there | It works, because the list is made when somebody asks for it |
| Staging, or a developer's machine | The list names that copy, and `robots.txt` forbids search engines everything there (#74) |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "The list for search engines". The owner can change them.

1. **Does a product that is not sold any more stay for a while?** No. Its page answers "not found".
2. **Are photos in the list?** No. The pages name them.

## What later tickets must do

- **#170 (legal pages):** every page for everybody joins `PAGES` in `sitemap.ts`.
- **#187 (Search Console):** give Google `https://polluxkart.com/sitemap.xml`.
