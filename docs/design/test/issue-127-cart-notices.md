# Test plan: E11-03 Notices of a changed price and of stock in the cart

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22). Every row passed.**
Ticket: #127 (E11-03).
Design: [../low-level/issue-127-cart-notices.md](../low-level/issue-127-cart-notices.md)

## Words used below

- **Price seen:** the price of one that the shopper last chose a line at, kept in `cart.cart_items.price_seen_paise`.
- **Notice:** a sentence on a line, or above the lines, that says what changed since the shopper chose something.
- **"OK":** the button beside a notice of a new price, which sends `PUT /api/v1/cart/items/{sku}/price-seen`.
- **Stand-in:** a pretend part in a test. Here a stand-in for inventory that fails on purpose, and the stand-in API of the website's tests.
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes.
- **Axe:** a program that looks for mistakes that keep people with a disability out.

## The API (`make ci-api`)

`CartNoticesTest` and `CartWithoutInventoryTest` in `api/app`, and new rows in `CartRulesTest`, through the whole program and a real PostgreSQL.
Every request goes through every filter, as a browser sends it, with `Browser`.
`WhoMayCallWhatTest` holds the new address.

### The price seen, and the notice of a new price

| Id | Case | Expected |
|---|---|---|
| T1.1 | A line added at ₹29,999, then the price goes up to ₹31,999 | The line says `priceChange` `UP` and `priceSeenPaise` 2999900, and its amount and the subtotal follow ₹31,999 |
| T1.2 | The same, with the price going down | `DOWN`, with the higher price seen |
| T1.3 | The price goes up, then back to the price seen | No notice: `priceChange` and `priceSeenPaise` are null |
| T1.4 | An add without `priceSeenPaise` | The price seen is today's price, and no notice |
| T1.5 | An add from a page that showed ₹27,999, when the price is ₹29,999 already | The answer of the add says it went up from ₹27,999 |
| T1.6 | A notice, then three reads | It stays: no read moves the price seen |
| T1.7 | A notice, then plus and minus | It stays, and the quantity changes |
| T1.8 | "OK" with the price that the line shows | 200 with the whole cart. The notice goes, the quantity and the place of the line stay, its neighbour keeps its own price seen, the guest cookie is kept 30 days more. Sent again, the same answer |
| T1.9 | "OK" from a page that showed ₹31,999, when the price is ₹33,999 already | The answer says it went up from ₹31,999 |
| T1.10 | Adding more of a version with a notice: without a shown price, with today's, and from an old page that showed ₹30,999 when today's is ₹31,999 | Without, the notice stays. With today's, it goes, and the quantity adds up. From the old page, the price seen is ₹30,999, and the notice says so |
| T1.11 | "OK" without a cart, and "OK" on a version that only another browser's cart holds | 404 `not_in_cart` both times. No cart is made, and the other browser's line keeps its price seen |
| T1.12 | "OK" with 0, -1, 1,000,000,001, nothing, null; with 31999.5 and with "3199900" in quotes | 400 `validation_failed` for the first five, 400 `malformed_body` for the last two. The price seen stays |
| T1.13 | "OK" with 1 and with 1,000,000,000 | Both taken, as the limits of a price in catalog |
| T1.14 | An add with a shown price of 0, 1,000,000,001, 29999.5, or "2999900" in quotes | 400 `validation_failed` for the first two, `malformed_body` for the others, and no cart is made |
| T1.15 | A line of a product that is not sold any more | `priceChange`, `priceSeenPaise` and `stock` are null |
| T1.16 | A line without a price seen, as from before this ticket, whose price then goes up | No notice. Adding more gives it a price seen |
| T1.17 | A signed-in shopper with a notice, "OK" on a second device | The notice is gone on the first device too |
| T1.18 | "OK" after a merge that left lines out | `leftOut` is 0 in the answer and in the next read, as after every change |
| T1.19 | "OK" and an add without the CSRF token | 403 `csrf_invalid`, and the price seen stays (in `CartRulesTest`) |
| T1.20 | The database itself: a price seen of 0, -1 and 1,000,000,001; and of 1 and 1,000,000,000 | The first three refused by `cart_items_price_seen_range`, the last two taken (in `CartRulesTest`) |

### The merge (#126)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Both carts hold black and blue, the guest chose black lower and the account chose blue lower | Each keeps the lower price seen |
| T2.2 | A version that only the guest held, and one that only the account held | Each keeps its own price seen |
| T2.3 | A version with a price seen on one side only, once on each side | The one that is there |

### Stock

| Id | Case | Expected |
|---|---|---|
| T3.1 | 2 of a version with 2 available, 3 of one with 2, 1 of one with 0 | `IN_STOCK`, `SHORT_OF_STOCK`, `OUT_OF_STOCK`. Units and subtotal count all three, and no quantity is lowered |
| T3.2 | A line short of stock, then minus to what is available | The answer says `IN_STOCK` |
| T3.3 | Every unit of a version held for an order | `OUT_OF_STOCK` |
| T3.4 | The fields of a line short of stock | Exactly the 17 known fields, none with a number of units |
| T3.5 | A cart of 1 line and one of 30 lines | One statement in inventory's schema for each read |
| T3.6 | A cart whose lines are all not sold any more, and an empty cart | Inventory is not asked. The empty cart asks catalog nothing either |

### When inventory does not answer

`CartWithoutInventoryTest` puts a stand-in in front of the real inventory, which fails as a database that is down does.

| Id | Case | Expected |
|---|---|---|
| T4.1 | A read of a cart of 2 lines | 200. Both lines `NOT_CHECKED`, the prices, units and subtotal as always. One line in the log with `cart_stock_not_checked` and `lines=2` |
| T4.2 | A change of the quantity | 200, the new quantity, `NOT_CHECKED` |
| T4.3 | An add | 503 `service_unavailable`, and the cart is as it was |
| T4.4 | Inventory answers again | The next read says `IN_STOCK` |
| T4.5 | A cart with nothing on sale | 200, no line in the log |

## The website (`make ci-web`)

`web/src/lib/cart.test.ts` for the sentences, and `CartLines.test.tsx` for the page, with the stand-in API.

| Id | Case | Expected |
|---|---|---|
| T5.1 | `priceNote` of a line up and of a line down | "The price went up from ₹27,999 to ₹29,999 since you chose it." and "The price went down from ₹31,999.50 to ₹29,999 since you chose it." |
| T5.2 | `priceNote` of a line without a change, not on sale, or with `UP` but no price seen | Nothing |
| T5.3 | `stockNote` of a line out of stock, and of 3 short of stock | "Out of stock just now. It cannot be ordered until it is back." and "We do not have 3 of this in stock just now. Choose fewer, or remove it." |
| T5.4 | `stockNote` in stock, not checked, not on sale | Nothing |
| T5.5 | `changedNote` of 1 changed line, of 4 (price, short, out, not sold), of none, and of a merged line | "1 thing … Its line says how.", "4 things … Their lines say how.", nothing, nothing |
| T5.6 | `uncheckedNote` with lines not checked, and without | The sentence once, which never says "in stock"; nothing |
| T5.7 | `newNotices` of an answer with a new notice, a notice that says another thing, the unchecked sentence, and nothing new | Only what the page did not show before, each with the name of its line |
| T5.8 | The page of a line up, and of a line down | Both prices, and "OK, keep Galaxy A56 at the new price" of 44 pixels only on that line |
| T5.9 | "OK" | One `PUT …/v-black/price-seen` with the price that the line shows. The notice goes, the keyboard is on the line's price, and the status region says "Galaxy A56 stays in your cart at ₹29,999 each." |
| T5.10 | "OK" refused | The reason on its line, and the notice stays |
| T5.11 | Lines out of stock and short of stock | Their sentences, the lines in their places, and "Remove" still there |
| T5.12 | A cart where all is well | No word of stock or change, no empty paragraph, and the list right after the heading |
| T5.13 | Three changed lines | The counting sentence, above the list |
| T5.14 | Every line not checked | The unchecked sentence once, and no line speaks of stock |
| T5.15 | A line with a new price, short of stock and merged | Its price, then the notice of price, then of stock, then of the merge |
| T5.16 | Plus, whose answer brings "short of stock" | The status region: "Galaxy A56: 3 in your cart. Galaxy A56: We do not have 3 of this in stock just now. Choose fewer, or remove it." |
| T5.17 | "Add to cart" on the page of a version, on a card, and alone | Each sends the price that it shows as `priceSeenPaise` |

## The whole shop (`make ci-e2e`)

`cart-notices.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page that changes.

| Id | Case | Expected |
|---|---|---|
| T6.1 | A guest adds two products from their pages | The cart shows both, with no notice |
| T6.2 | An admin raises the price of one, and the last unit of the other is written off as lost | After a reload: the counting sentence of 2, both prices on the first line, "Out of stock just now" on the second, and a subtotal at today's prices |
| T6.3 | "OK" with the keyboard alone | The status region says what it did, the notice goes, the keyboard is on the line's price, and the counting sentence says 1 |
| T6.4 | A reload | The notice stays gone |
| T6.5 | Plus to 2 of 2, then to 3 | Nothing at 2. At 3, the sentence of short of stock on the line, and in the status region |
| T6.6 | Minus to 2 | The sentence goes |

## Seen failing

72 mistakes were planted one after another, each in a copy of the code, 40 in the API (`m127.py`) and 32 in the website (`w127.py`).
69 were noticed at once.
The other three:

- Adding more of a version from an old page that sent a price, while today's price is another, kept today's price as the price seen, and no test saw it: the test of adding more sent today's price. The new row of T1.10 sends an older one.
- With nothing to say above the lines, the page left an empty box there, which the grid gives a gap of its own. The test of a cart where all is well looked only for empty paragraphs. T5.12 now checks that the list follows the heading.
- One planted mistake in the website changed nothing, because the prop that it added stood before the real one, which wins. Planted again in the right place, it is noticed.

T1.18 was added while writing this plan, before any mistake: no test had checked that "OK" clears the note of the last merge.

## Not covered

- Inventory that does not answer, in a real browser. The shop in containers cannot stop inventory alone, and T4.1 to T4.5 cover it in the API.
- The merge of two prices seen, in a real browser. `cart-merge.spec.ts` covers the merge, and T2.1 to T2.3 the prices.
- A price seen sent by somebody who changes the request by hand. It changes only the notice on their own cart, never what anybody pays, and T1.12 to T1.14 keep it within the limits.
