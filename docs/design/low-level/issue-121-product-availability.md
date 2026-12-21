# E10-03 Whether a version is in stock, on the page of a product

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/` (the address for everybody), `api/catalog/` (the id of each version) and `web/src/app/(shop)/(store)/p/[slug]/` with `web/src/lib/availability.ts` and `web/src/lib/api/live.ts`.**
Ticket: #121 (E10-03), part of epic #20.
Test plan: [../test/issue-121-product-availability.md](../test/issue-121-product-availability.md)

## Words used below

- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB. Catalog keeps it.
- **Available:** units in the shop minus those held for orders (#119). What shoppers can still buy.
- **In stock:** at least one unit is available.
- **Chip:** the small button-like link for each choice on the page of a product, such as "Black" or "256 GB" (#113).
- **Kept answer:** what the API said once, and the website shows to everybody until a change is reported (#72).
- **Live answer:** an answer that the website asks for anew for every visit, and keeps nowhere.
- **Structured data:** a block in the page that nobody sees, which tells search engines in fixed words what the page shows (#116).
- **Rate limit:** the most requests that one internet connection may send in a minute. The API refuses more.

## Why

A shopper who sees a phone should know at once whether the shop can sell it.
The first version said nothing, and sold phones it did not have (`docs/legacy/audit-2026-09.md`).

The page is the same for everybody, and the website keeps the API's answers about the catalog.
Stock is different: it changes with every receipt, and later with every order.
A kept answer about stock would one day say "In stock" about a phone that was sold an hour ago.
The law calls false urgency a dark pattern ([compliance.md](../../product/compliance.md), section 4), and a false "In stock" is a promise the shop cannot keep.

## The change

### What a shopper sees

| The API says | Under the price | On each chip |
|---|---|---|
| In stock | "In stock", with a green dot | Nothing more |
| Not in stock | "Out of stock", in red, with a red dot | "Out of stock" below the choice |
| Nothing, or no answer for this version | "We could not check the stock just now. Open the page again in a moment to see it." | Nothing more |

- **Never a number.** No "Only 2 left": it would have to be true at the moment somebody reads it.
- **Never "In stock" when nobody could say.** A version that the answer leaves out counts as unknown, not as in stock.
- **An out-of-stock chip stays a link,** and can be chosen like any other. It says why, so nothing is grey and silent. There is no cart yet (#125), so there is no button to replace.
- **The colour is never the only sign.** The word says it, and the dot is beside the word, because white on the shop's green is hard to read.
- **A screen reader says it again** when somebody chooses another version, because the line is a status region beside the price.
- **Only on the page of a product.** Cards in lists say nothing about stock: a list would need the stock of every product on it.

### The address for everybody

`GET /api/v1/availability?sku=<id>&sku=<id>`, open to everybody, without a cookie.

```
{ "items": [ { "sku": "0b1ac0de-...", "inStock": true }, { "sku": "06ee0000-...", "inStock": false } ] }
```

- Up to 100 versions, each once, in the order asked, with **one query** however many are asked.
- A version that never had a movement has no stock row, and is out of stock. That is true for every new product until an admin receives units.
- An id that no version has is out of stock too. That is true, and tells a stranger nothing.
- It never says a number, so no page can show one by mistake.
- The answer says `Cache-Control: no-store`, as every answer of the API that does not say otherwise, so no proxy and no browser keeps it.
- No id, more than 100, or one that is not a UUID: 400 `validation_failed`.

The logic is `Availability.of` in inventory, which uses the same rule as the admin pages: `Stock.ofEach` gives a version without a row its zeros.
Inventory still knows nothing of catalog, as Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md) wants.

### The id of each version

The page needs to name the versions, so `GET /api/v1/products/{slug}` now gives each version its `id`, the UUID of `catalog.skus`.
The cart (#125) will need the same id.
The code of a version and its tax stay out of the answer.

### Asked anew for every visit

The page of a product is built for every visit already (#72), and only the catalog's answers are kept.
The page now makes two calls to the API:

1. The product, kept under `product:<slug>` and `products`, as before.
2. The stock of all its versions, with a new client `liveApi` (`web/src/lib/api/live.ts`), asked anew each time and kept nowhere.

So a receipt, an adjustment, and later every reservation, show on the very next visit, without a report of any kind.

**Why not keep it under a tag of its own.**
Inventory would have to report each version that goes in or out of stock to the website.
Inventory may use only audit (Rule 7), so it cannot use catalog's `WebsiteNews`, and would need a second way to tell the website.
Every later writer of stock, such as reservations (#123), would have to remember it, and one that forgets would leave pages that lie.
The live answer is one query by the primary key of `inventory.stock`, so the simpler way is also cheap.

`liveApi`:

- **never sends a cookie,** so the answer cannot belong to one visitor, and the page stays a page for everybody;
- **passes on the visitor's address** in `X-Forwarded-For`, so the API's rate limit counts a flood of pages like a flood of anything else, and the request id, so both logs speak of the same visit;
- **gives up after 3 seconds,** because nothing else on the page waits for it. Other calls wait 10.

A product with more than 100 versions is asked in parts of 100, all at the same time.
A shop of electronics has a handful of versions for each product, so that is one call.

### When the API cannot say

Any failure of the API, also a refusal for too many requests, leaves the page whole: the price, the pictures and the choices stand there, and the line under the price says that the stock could not be checked.
A part that fails makes the whole answer unknown, never half of it "In stock".
An error that is not about the API, such as one that Next.js throws to steer how a page is built, is passed on.

### What search engines read

`dataOf` (#116) adds `availability` to the `Offer`, from the same answer as the page: `https://schema.org/InStock` or `https://schema.org/OutOfStock`.
When nobody could say, it says nothing about stock, as the page does.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A version that was never received | "Out of stock" |
| 2 in the shop, both held for orders | "Out of stock" |
| 2 in the shop, 1 held | "In stock" |
| An admin receives units | "In stock" on the next visit |
| The last unit is sold, lost or taken away | "Out of stock" on the next visit |
| The answer leaves out the version of the page | The sentence that the stock could not be checked, and nothing on its chip |
| The API does not answer within 3 seconds, fails, or refuses too many requests | The same sentence. The page opens |
| A version was added since the product was kept | The page shows it once the catalog reports the change, as before. Its stock is asked with the others |
| A product with 150 versions | Two calls of 100 and 50, at the same time |
| Somebody sends 101 ids, none, or one that is not a UUID | 400 `validation_failed` |
| A stranger asks for ids of their own making | Out of stock for each, which is true, and one query |
| JavaScript is off | The same words, because the page is built on the server |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "In stock on the page of a product". The owner can change them.

1. **What do shoppers see?** Only "In stock" and "Out of stock". No "Only 2 left", because it must be true at the moment somebody reads it, and the law calls false urgency a dark pattern.
2. **Below how many units a low-stock message?** None, because there is no such message.
3. **Cards in lists too?** No, only the page of a product. A card would need stock for every product of a list.
4. **The button of an out-of-stock version?** There is no button before the cart (#125). The chip stays selectable and says "Out of stock".
5. **When the stock cannot be read?** "We could not check the stock just now. Open the page again in a moment to see it." Never "In stock".

Three more, from building it:

6. **The stock is asked anew for each visit, and kept nowhere,** rather than kept under a tag that inventory reports.
7. **The address for everybody says in stock or not, never the numbers.**
8. **The website passes on the visitor's address with this call,** so the rate limit covers it.

## What later tickets must do

- **#123, #124 (reservations):** nothing for this page. A reservation changes what is available, and the next visit shows it.
- **#125 (the cart):** take the id of a version from the product's answer. The button of an out-of-stock version says why it cannot be used, as the chip does. The cart checks stock again when somebody adds and at checkout, because a page can be minutes old.
- **`InventoryApi.availability(skuIds)`** for other services, planned in [the inventory README](../../services/inventory/README.md), comes with the first service that needs it, such as the cart. `Availability.of` is the logic it can use.
- **E20-06 (back in stock alerts):** the chip of an out-of-stock version is where a "Tell me" link can stand.
