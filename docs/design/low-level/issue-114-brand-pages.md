# E09-10 Page of a brand

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/app/(shop)/(store)/brands/[slug]/` and `web/src/components/product/listPage.tsx`.**
Ticket: #114 (E09-10), part of epic #19.
Test plan: [../test/issue-114-brand-pages.md](../test/issue-114-brand-pages.md)

## Words used below

- **Slug:** the last part of a web address, such as `samsung` in `/brands/samsung`.
- **Filter:** a choice that leaves only some products, such as "Phones".
- **Kept answer:** what the API said once, and the website shows to everybody until it changes (#72).

## Why

Many people look for a brand first, also with a search engine: "samsung phones". A search in the shop finds the products, but search engines do not list searches.

## The change

`/brands/samsung` is the page of a category (#112) with another scope. The address, the filters, the button that says how many there will be, the pages, the panel on a phone, and what search engines see are the same, because the code is the same:

| Part | What it does |
|---|---|
| `Place` in `web/src/lib/api/product-list.ts` | Knows a third kind of list, `{ brand: 'samsung' }` |
| `listPage` and `metadataOfList` in `web/src/components/product/listPage.tsx` | The page and its title, for a category and for a brand. They came out of the page of a category |
| `ProductList` (#112) | The products with their filters |

Three things differ:

| | Category | Brand |
|---|---|---|
| Filter by brand | Yes | No, there is only one |
| Filter by category | No, links to those inside | Yes, and its list is open from the start |
| Filter by specification | Yes | No, different categories have none in common |

Both have the filter and the order by country of origin, which the law wants ([compliance.md](../../product/compliance.md), section 3).

### Which brands have a page

Every brand with something on sale. The page reads the list of them, `GET /api/v1/brands`, which is kept for everybody. So an address that somebody made up is refused without asking the API anything, and the name of the brand comes from the same list.

### A category with a new name

The page of a brand names categories beside its filter. So **a category with a new name now also reports the brands with products in it** (`WebsiteNews.aboutCategory`), as a brand reports its categories since #112.

## Edge cases and failure behaviour

Those of the page of a category hold here too ([issue-112](issue-112-category-listing-page.md)). In addition:

| Situation | What happens |
|---|---|
| A brand that does not exist, or has nothing on sale | "We could not find this page", status 404 |
| The last product of a brand is taken off the shop | The same from then on. When the first one comes back, the page does too |
| A category in the address that the brand has nothing in | "Nothing matches your filters", and the category can be taken away |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Pages of brands". The owner can change them.

1. **A page with all brands?** Not now. A search engine and the page of a product (#113) lead to a brand. It can come when there are many.
2. **What stands at the top?** The name. A brand has no logo and no text in admin.
3. **Which filters?** Category, price and country of origin.
4. **A brand with nothing on sale?** "Not found".

## What later tickets must do

- **#113 (the page of a product):** the name of the brand there leads to its page. A card in a list knows only the name of a brand and not its address, so it leads nowhere.
- **#117 (the sitemap):** lists every brand once.
