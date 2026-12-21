# E09-09 Page of a product

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/src/app/(shop)/(store)/p/[slug]/`, `web/src/lib/product-page.ts` and `ProductPage` in `api/catalog`.**
Ticket: #113 (E09-09), part of epic #19.
Test plan: [../test/issue-113-product-page.md](../test/issue-113-product-page.md)

## Words used below

- **Slug:** the last part of a web address, such as `samsung-galaxy-a56` in `/p/samsung-galaxy-a56`.
- **Version:** one thing that somebody can buy, such as the blue phone with 256 GB. The database calls it a SKU.
- **Choice:** what makes versions different, such as the colour. An admin marks a specification of a category for it.
- **MRP:** the highest price that the law allows, with all taxes. It is printed on the box.
- **Kept answer:** what the API said once, and the website shows to everybody until it changes (#72).
- **Tag:** a name on a kept answer, such as `product:samsung-galaxy-a56`. The API reports tags, and the website forgets the answers that have them.

## Why

A list shows what there is. This page has to answer everything that somebody asks before paying: what it looks like, which versions there are, what each one costs, and what the law says they must be told.

## The API

`GET /api/v1/products/{slug}` is open to everybody and gives the whole product in one answer: names and addresses of the brand and the categories, the description, the warranty, what the law wants, the versions on sale, the pictures and all specifications of its category.

- **The versions come with the cheapest first,** because its price is the one that stands in the lists.
- **Choices and pictures carry the short key of a specification,** such as `colour`, as the filters of a list do (#109). So one address works for both.
- **A specification that nobody filled in is in the answer, without a value.** The page says so.
- **It takes ten queries at most, the same for 1 version and for 30.** They all see the shop at the same moment, so a version can never stand there with the price from before and the choice from after a change.
- **A product that is a draft, or not sold any more, answers 404,** like one that never existed. A stranger learns nothing about drafts.

### Pieces in the box

The law wants the number of pieces in a box to be shown ([compliance.md](../../product/compliance.md), section 3). It was the one item of that table without a place in the shop.
Each product now has `pieces`, a whole number from 1 to 1000. It is 1 when nobody says anything, which is true for nearly all electronics, and for all products that were entered before.

### What the page forgets, and when

| Change in admin | Tag | What is asked again |
|---|---|---|
| Anything about the product, its versions or its pictures | `product:<slug>` | This page only |
| A new name for a brand, a category or a specification | `products` | All pages of products |

One report holds at most a thousand tags, and a brand or a category can have more products than that. Names change rarely, so one word for all of them is simple and always right.

## The page

### The version stands in the address

`/p/samsung-galaxy-a56?spec=colour:Blue&spec=storage:256+GB` opens the blue one with 256 GB. The words are those of the filters, so a friend sees exactly what was sent, and a list can hand on what somebody looked for: whoever filters by "Blue" and presses a card gets the blue one, whose price stood on the card.

`versionFor` takes the version that has most of what was asked for, and the cheapest one when several fit equally well. So an address with a mistake, or with nothing, still opens a page. For search engines every version has the address of the product itself, because it is the same page.

The page keeps one answer of the API for all versions. Choosing another one asks the API nothing.

### Choices are links

Each choice is a link to a version that exists. So it works before our script has arrived, it can be opened in a new tab, and a keyboard can reach it.

Not every colour comes in every size. A choice that has no version with the rest of what is chosen leads to the nearest one that exists, and says what else changes: "Green, with 256 GB". Nothing is grey and silent.

Choosing takes the place of the page in the history of the browser, so one step back leads to the list.

### Pictures

On a phone the pictures stand side by side, to be swiped, and a piece of the next one shows that there are more. So the price stands on the first screen, also with twelve pictures. On a laptop the first one is large, and the others are small below it.

Pictures of the chosen version come first, then those of all versions. A picture of the blue one never stands on the page of the black one, unless there is no other. Then a sentence says so.

A press opens a picture as large as the screen, in the browser's own dialog. The keyboard stays inside, Escape closes it, and the focus goes back to where it was. Without our script, the press opens the file.

### Prices

The price, the MRP and the percentage are shown as the API says them. The page calculates nothing. The MRP is crossed out only when the price is lower, and shown in any case, because the law wants it.

### What the law wants

| What | Where on the page |
|---|---|
| MRP with all taxes | Beside the price |
| Kind of thing | "Kind of product", the name of the category |
| Pieces in the box | "In the box" |
| Country of origin, manufacturer or importer | "Product details" |
| Who sells it | The footer of every page (#171) |

### What is not there yet

There is no button to buy (#125), no delivery estimate (#122) and no stars (#160), and no empty place for them either.
Whether each version is in stock joined with #121 ([issue-121-product-availability.md](issue-121-product-availability.md)). The policy links join the page when their pages exist (#170). Until then the page makes no promise about returns or delivery.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An unknown product, a draft, or one that is not sold any more | "We could not find this page", status 404 |
| An address that no product can have, such as `/p/../admin` or one with capital letters | The same, and the API is not asked |
| The API does not answer | The page for errors with "Try again". It never says "not found" |
| A version that does not exist, or that is off sale | The nearest one that is on sale |
| A version from before its category asked for one more choice | It is offered as "Other" |
| Only one version | No links, only its name |
| HTML or a script in a name or a description | It stands there as text |
| A specification that nobody filled in | "Not specified". When nothing is known at all, the whole part is left out |
| Somebody looks at the fifth picture and chooses a version with two | The first picture |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Pages of products". The owner can change them.

1. **Which version is shown first?** The cheapest, because its price stands in the lists.
2. **What about a combination that does not exist?** The nearest one that does, and the page says what else changes.
3. **How are pictures enlarged?** A press, as large as the screen. Pinching is what the browser does anyway.
4. **Are similar products shown?** No. Nothing in the shop knows yet what is similar, and a guess would not help anybody.

## What later tickets must do

- **#116 (what search engines and WhatsApp read):** takes the version with `versionFor`, so that both say the same price as the page.
- **#121, #122, #125, #160:** stock, delivery, the cart and stars join this page. None of them belongs into the kept answer, because they change often or belong to one visitor.
- **#115 (compare):** the table of specifications says "Not specified" in the same way.
- **A new field of a product** goes into `ProductController.View`, when shoppers should see it, and into the fields of `ProductPageTest` in any case.
