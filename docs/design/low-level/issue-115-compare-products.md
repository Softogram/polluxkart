# E09-11 Compare products side by side

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `web/src/app/(shop)/(store)/compare/`, `web/src/components/product/` and `api/catalog/`.**
Ticket: #115 (E09-11), part of epic #19.
Test plan: [../test/issue-115-compare-products.md](../test/issue-115-compare-products.md)

## Words used below

- **Slug:** the last part of a web address, such as `samsung-galaxy-a56` in `/p/samsung-galaxy-a56`.
- **Version:** one thing that somebody can buy, such as the black phone with 256 GB.
- **Specification:** one fact about a product, such as the size of its screen. An admin says for each category which ones it has, and which of them can be compared.
- **Tab:** one open page of a browser, with everything that somebody visits in it.
- **Card:** a product as it stands in a list, with its picture, name and price.

## Why

Whoever buys a phone looks at several, and goes back and forth between their pages to find out what is different.
The first version had nothing for that.

## The change

### Choosing

Each card and each page of a product has a box to tick, "Compare".
As soon as one is ticked, a bar stands at the bottom of the screen.
It says how many are chosen, and has "Clear".
From the second one on it has "Compare" too, which leads to the comparison.

| Question | Answer |
|---|---|
| Where does the bar stand? | On pages with products: the front page, categories, brands, products and the search. Anywhere else it would be in the way |
| Does it cover something? | It is a part of the page that stays at the bottom of the screen until the footer comes. So it never covers the footer. What somebody reaches with the keyboard stays above it |
| How long is a choice remembered? | As long as the tab is open, also after a reload. It is kept in the browser (`sessionStorage`), and our server never hears of it |
| What does a fifth one do? | Nothing changes, and the bar says why: "No more than 4 products fit side by side. Untick another one to add Galaxy A17." |
| And one of another category? | The same: "Only products of one category can be compared, and you chose from Phones. Clear your choice to begin with USB-C cable." |

The bar's text is a live region, so a screen reader says each change aloud.

`src/lib/chosen-to-compare.ts` holds the choice. Every box and the bar read it from there.
The server cannot know what is ticked, so the boxes become visible when our script has arrived.
Their place is there from the beginning, so nothing on the page jumps.

### The comparison

```
/compare?product=samsung-galaxy-a56&product=oneplus-nord-5
```

The address says everything, so a friend who gets it sees the same.
The page is a table, with one column for each product and one row for each thing to compare.

- **At the top:** "Remove", the picture, the brand, and the name, which leads to the page of the product.
- **Price and country of origin,** exactly as on the cards. The price is that of the cheapest version, with "From" when others cost more.
- **Every specification that an admin marked for comparing,** under the headings of the category.
- **A row in which the products differ** has another ground and the word "Different". Not everybody sees the colour.
- **What nobody told us** says "Not specified", and does not count as a difference. We do not know whether it is one.
- **What makes versions,** such as the storage, says everything that somebody can buy.

On a phone the table moves to the side, and the names of the rows stay.

**What stands side by side is what is ticked on all other pages.**
So somebody who takes one away there finds its box empty, and a friend who got the address can go on choosing.
Taking one away makes no new step for the back button.

### The API

`GET /api/v1/compare?product=...&product=...` takes one to four slugs and is open to everybody.

| Field | What it is |
|---|---|
| `products` | The same cards as in the lists, in the order of the address |
| `specifications` | One row for each, with `group`, `label`, `kind` and `unit`. Its `values` have one list for each product, in the same order. The list is empty when nobody has said it, and has several entries for what versions differ in |

- **One question of the website for all products,** and the same few queries of the database for two and for four.
- A product that is not on sale is left out. That is no error, because an address can be a month old.
- Products of two categories are refused with 409 `products_not_comparable`.
- The answer is not kept, because there is no end to such addresses. It is the same rule as for the filters of a list.

A card in any list now also has its `category`, because a box to tick must know it.

### Without JavaScript

The boxes are not there, because nothing would happen.
The address of a comparison works, and so does "Remove".

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| `/compare` without any product | "Nothing to compare yet", and how to begin |
| One product | "One more is needed", with a link to its category |
| A product that is not sold any more | The others are shown, and the page says that one is left out |
| None of them is sold any more | "Not on sale any more" |
| Products of two categories in one address | "These products cannot be compared", and why |
| More than four in one address | The first four, and the page says so |
| The same product twice | It stands there once |
| A slug that no product can have | It counts as gone, and the API is not asked about it |
| A category without any specification to compare | Price and country, and a sentence that we have nothing else yet |
| A browser that keeps nothing | The choice lasts until the next reload |
| The back button brings back an old copy of a page | The boxes show the newest choice |
| Two tabs | Each has its own choice |
| The API does not answer | The error with a reference for our support |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Comparing products". The owner can change them.

1. **Is four the right number?** Yes. More do not fit on a laptop.
2. **Only one category?** Yes. Others have no specifications in common.
3. **Whole products or versions?** Whole products.
4. **Is the choice remembered?** In the tab, and in the address of the comparison.
5. **"Show only differences"?** No. A row that differs says so, and few rows need no button.
6. **Where does the bar stand, and also on a phone?** At the bottom, also on a phone, in one line.

## What later tickets must do

- **#121 (stock) and #160 (reviews):** whether it can be delivered and its stars may get a row each, when they exist.
- **#125 (the cart):** a button "Add to cart" in the comparison, and a place for the bar of the cart on the page of a product. Two bars at the bottom of a phone are one too many.
