# E09-08 Page of a category

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/app/(shop)/(store)/c/[slug]/` and `web/src/components/product/`.**
Ticket: #112 (E09-08), part of epic #19.
Test plan: [../test/issue-112-category-listing-page.md](../test/issue-112-category-listing-page.md)

## Words used below

- **Slug:** the last part of a web address, such as `phones` in `/c/phones`.
- **Filter:** a choice that leaves only some products, such as "Samsung".
- **Kept answer:** what the API said once, and the website shows to everybody until it changes (#72).
- **Canonical address:** the one address that a page names as its own, when several show the same.
- **Panel:** a part of the page that slides in from the side and covers the rest.

## Why

The menu and the front page led to a search for the name of a category, because there was no page for it. A search cannot be filtered by the size of a screen, and search engines may not list it.

The first version had filters, but they were gone after a reload, and nobody could send a filtered page to a friend.

The law also needs this page: whoever sells imported goods must let shoppers filter and sort by country of origin ([compliance.md](../../product/compliance.md), section 3).

## The change

### The address says everything

```
/c/phones?brand=nothing&brand=samsung&country=IN&spec=storage:256 GB&maxPrice=30000&sort=price_asc&page=2
```

| In the address | Meaning |
|---|---|
| `brand`, `country`, `spec` | Can stand there several times. Two of one kind mean "one or the other" |
| `minPrice`, `maxPrice` | In rupees, as people type them. The API gets paise |
| `sort` | `price_asc`, `price_desc` or `country`. Without it, the newest come first |
| `page` | Without it, the first one |

So a reload, the back button and a friend all see the same products. What the page does not know, such as `utm_source` from an advert, it leaves out.

### One list for the search, for categories, and for brands later

`ProductList` shows any list of products with its filters. `/search` uses it too, in place of the filters that it had.
`src/lib/api/product-list.ts` knows the rest: which filters a list has, how its address looks, and how to ask the API. It knows a list by its `Place`: `{ category: 'phones' }` or `{ search: 'galaxy' }`.

### The filters

| Filter | On a category page | In the search |
|---|---|---|
| Two prices, typed | Yes | Yes |
| Brand | Yes | Yes |
| Category | No. Links at the top lead to the ones inside it | Yes |
| Country of origin | Yes | Yes |
| Specifications, such as the size of the screen | Yes, those that an admin marked as filters | No, because different categories have none in common |

Each choice has the number of products behind it, from the API. A list of choices is folded, except the first one and those with something chosen.

- **On a laptop** the filters stand beside the products.
- **On a phone** they are in a panel behind the button "Filter and sort". It is the same part of the page. A `<dialog>` that nobody opened can stand in the page like anything else, so there are no two forms that could differ.

**Nothing changes before somebody presses the button.** It says how many products there will be: "Show 12 results". The number comes from the API, a third of a second after the last tick. When there is no number, the button says "Show results" and works all the same.

**What is chosen stands above the products,** such as "Samsung" or "Waterproof: Yes". A press takes it away. "Clear filters" takes away all, and keeps the order.

None of these makes a new step for the back button, so one press leads back to where the shopper came from.

### Without JavaScript

The filters are a form that the browser can send by itself, the panel opens with the browser's own commands, and everything else is a link.

### Who is asked, and what is kept

| Address | The answer about the products | Why |
|---|---|---|
| `/c/phones` | Is kept for everybody | Most visits, and every search engine |
| With a filter, an order or a page | Is asked every time, for this visitor | There is no end to such addresses. Kept, they would push out what everybody needs. And the API can limit who asks too much |

The categories are kept too. So an address of a category that does not exist is refused without asking the API anything.

**A new name of a brand now also reports the categories with products of that brand** (`WebsiteNews.aboutBrand`). Their kept pages show the name on cards and in the filter. One report may hold 1000 tags now, and not 100, because a large brand can stand in many categories.

### What search engines see

| Address | Listed | Canonical address | Title |
|---|---|---|---|
| `/c/phones` | Yes | Itself | Phones |
| `/c/phones?page=2` | Yes | Itself, because it shows other products | Phones, page 2 |
| With any filter or order | No, but they follow its links | `/c/phones` | Phones |

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A category that does not exist, or has nothing on sale | "We could not find this page", status 404. The menu does not lead there either |
| The filters leave nothing | "Nothing matches your filters", with each of them to take away, and "Clear filters" |
| A page behind the last one, such as page 9 of 3 | Leads to the first page with the same filters. The link is from a time when there were more products |
| A filter that makes no sense, such as `sort=popular` | Status 404 |
| A brand or a country that nobody offers | Stands above the products as it is written, so that somebody can take it away |
| An amount that nobody can read | The browser points at the field, and nothing is sent |
| The API is gone | `/c/phones` goes on showing what was kept. With filters: the error with a reference for our support |
| The API is gone right after a change | Status 500, and no old price |
| Somebody ticks faster than the API answers | Only the newest answer counts |
| A reload after ticking something | Shows what the address says. The browser does not put the ticks back |
| Very long names of brands, values and categories | Go on in the next line |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Pages of categories". The owner can change them.

1. **Which specifications stand on a card?** None yet. The API does not send them, and nobody has chosen them. This stays open.
2. **How does the price filter work?** Two typed amounts. A slider is hard to use by thumb and by keyboard.
3. **Numbered pages or "Load more"?** Pages, with "Previous page" and "Next page". Each has its own address.
4. **Links to the categories inside?** Yes, at the top.
5. **A description or a banner?** No. Nobody has written one, and it would push the products down.
6. **What does a category without products say?** It has no page until something is on sale.

## What later tickets must do

- **#113 (the page of a product):** the name on a card becomes the link.
- **#114 (the page of a brand):** one more `Place`, with a filter by category.
- **#117 (the sitemap):** lists every category once, without pages and filters.
- **#125 (the cart):** "Add to cart" stands on the card all the time, never only under a mouse.
- **Specifications on a card:** need a choice for each category, and one more field in the answer of the API.
