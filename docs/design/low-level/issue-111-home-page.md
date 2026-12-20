# E09-07 Front page

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/app/(shop)/(store)/page.tsx` and `api/catalog/`.**
Ticket: #111 (E09-07), part of epic #19.
Test plan: [../test/issue-111-home-page.md](../test/issue-111-home-page.md)

## Words used below

- **Front page:** the page at `/`, the first one that most people see.
- **Card:** one product as it stands in a list, with its picture, name and price.
- **Kept answer:** what the API said once, and the website shows to everybody until it changes (#72).

## Why

The front page of the first version showed products from a file in its code. They did not exist in the shop, and shoppers took them for real ([audit](../../legacy/audit-2026-09.md), section 4). It also counted "50K+ customers" that nobody had counted.

So the new one has one rule: **everything on it comes from the shop itself, or is true for every product.**

## The change

From the top to the bottom:

| Part | What it shows | Where it comes from |
|---|---|---|
| The header | The menu, the search and the account | #118 |
| What this is | "Electronics online in India", and that a family business runs it | Fixed words |
| Shop by category | Every category with something on sale, with the names of those inside it | `GET /api/v1/categories` |
| New in the shop | The 12 newest products | `GET /api/v1/products?size=12` |
| What you can count on | Three promises | Fixed words |

**Nobody has to look after this page.** A product that goes on sale stands there a moment later, and one that is taken off the shop is gone.

### The newest products

The API had lists of one category, of one brand and of a search, but none of the whole shop. `GET /api/v1/products` is that list. It has the same cards, filters, orders and pages as the others (#109), because it is the same code with one more scope. The newest is the product that was published last.

Twelve fill rows of two, three and four, so no row stays half empty once there are enough.

### The promises

Each must be true for every product and every order, also tomorrow:

| Promise | Why it is true |
|---|---|
| A GST invoice with every order | Every order gets one when it is sent ([compliance.md](../../product/compliance.md)) |
| Prices with all taxes, never above the MRP | Prices are entered with their tax, and the database refuses one above the MRP |
| The country of origin on every product | A product cannot go on sale without it |

Not there, because they are not true or not decided yet: how long somebody can send a product back (E14-06), cash on delivery, the time of delivery, a warranty for everything, and any number about the shop.

### How fast it is

- **Two questions to the API, for all visitors together,** with 2 categories and with 20. The header needs the categories too, and shares the answer.
- The picture of the first product is loaded first, because it is the largest thing that somebody sees on a laptop. All others wait until somebody is about to see them.
- No large banner. It would be the largest picture of the whole shop, somebody would have to make a new one every few weeks, and most people scroll past it.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Nothing is on sale | "Our first products are coming", and the promises. No made-up products |
| One product | One card |
| A price changes, or a product is taken off the shop | The next visitor sees it (#72) |
| The API is gone | The page goes on showing what was kept |
| The API is gone right after a change | The error page with a reference for our support, status 500, and no old price |
| A category or a product with a very long name | Goes on in the next line, and ends after two lines on a card |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Front page". The owner can change them.

1. **What does it show, and in which order?** What the shop is, the categories, the newest products, the promises.
2. **Who chooses the products?** Nobody. The newest need no work, and cannot be out of date.
3. **A large banner?** No.
4. **What without products?** It says that they are coming.
5. **Which promises?** The three above.
6. **Facts about the shop, such as its years in business?** None. The owner has given none.

## Found on the way: the browser tests for iPhones became slow

The full check failed once, because a test for admins did not end within its 90 seconds on the iPhone. Alone it takes 10.
Playwright, the program that runs the tests, recorded a film of each one. That makes WebKit, the engine of Safari, slower with every test, and after forty of them a press took two seconds. It was so since #108 at the latest, and each ticket made it worse.
The film is off now (`web/playwright.config.ts`). A failed test still leaves each step with the page as it was. All tests for iPhones together take 2.7 minutes in place of 5.2. The shop itself was never slow.

## What later tickets must do

- **#112 (pages of categories):** the tiles lead there by themselves, through `CategoryLink`.
- **#113 (the page of a product):** the name on a card becomes the link.
- **#119 (stock):** a product that is sold out must not stand here as if it could be bought.
- **E14-06 (returns):** may add its promise once the rule is decided.
