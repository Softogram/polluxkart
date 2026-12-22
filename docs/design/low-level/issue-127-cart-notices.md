# E11-03 Notices of a changed price and of stock in the cart

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/cart/` and `web/src/components/cart/`.**
Ticket: #127 (E11-03), part of epic #21.
Test plan: [../test/issue-127-cart-notices.md](../test/issue-127-cart-notices.md)
Builds on: [the guest cart (#125)](issue-125-guest-cart.md), [the signed-in cart and the merge (#126)](issue-126-signed-in-cart-merge.md) and [stock on the page of a product (#121)](issue-121-product-availability.md).

## Words used below

- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB.
- **Line:** one version in a cart, with how many of it.
- **Notice:** a short sentence on a line, or above the lines, that says what changed since the shopper chose something.
- **Price seen:** the price of one that the shopper last chose a line at: when they added it, or when they pressed "OK" on a notice of a new price.
- **Available:** how many units of a version can be bought now: in the shop, and not held for an order (#119, #123).
- **Short of stock:** the line wants more units than are available, and at least one is.
- **Drip pricing:** showing a higher price only at the last step. The consumer rules of India call it a dark pattern ([compliance.md](../../product/compliance.md), section 4).
- **Bait-and-switch:** showing one price and charging another.
- **Status region:** a part of a page that a screen reader reads out by itself when its text changes (`role="status"`).

## Why

A shopper puts a phone in the cart at ₹29,999 and comes back a week later.
If the price is ₹31,999 by then, the cart already shows the new price (#125), but nothing says that it changed.
A shopper who only looks at the subtotal can miss it, and meet it again at checkout or not at all.
The same holds for stock: a version that sold out after it went in still stands in the cart as if it could be ordered.
So each line says, in plain words, when its price changed since the shopper chose it, and when it cannot be ordered as it is.
The amount that a shopper pays still comes only from checkout's quote (#131), from today's prices.

## What the shopper sees

On `/cart`, each line can carry these notices, under its price, in this order:

| When | The line says |
|---|---|
| The price is higher than the price seen | "The price went up from ₹29,999 to ₹31,999 since you chose it." and a button "OK" |
| The price is lower than the price seen | "The price went down from ₹31,999 to ₹29,999 since you chose it." and a button "OK" |
| Nothing of the version can be bought now | "Out of stock just now. It cannot be ordered until it is back." |
| The line wants more than can be bought now | "We do not have 3 of this in stock just now. Choose fewer, or remove it." |
| The product is not sold any more | "No longer sold", without a price, as in #125 |
| A merge added two quantities | The sentence of #126 |

- **Both prices come from the API.** The page shows them with `formatPaise` and does no arithmetic on them.
- **"OK" keeps the line at the new price.** It tells the cart that the shopper has seen the price on the page, and the notice goes.
  The line keeps its quantity and its place.
- **The number of units that can be bought is never shown.** "Short of stock" says only that the quantity is more than can be bought now (decisions.md, "In stock on the page of a product").
  A shopper who wants to know lowers the quantity: every answer of the cart says again whether the line can be ordered as it is.
- **Above the lines, one sentence counts the lines that changed:** "1 thing in your cart has changed since you chose it. Its line says how." or "3 things in your cart have changed since you chose them. Their lines say how."
  A line counts when it has a new price, is out of stock or short of stock, or is not sold any more.
  So a shopper with a long cart learns about a line at the bottom before they reach the subtotal.
- **When inventory does not answer,** the lines and the subtotal show as always, no line says anything about stock, and above the lines: "We could not check the stock just now, so your cart does not say what is out of stock. Open it again in a moment."
  It never says "in stock", because nobody could check.
- **A line that is fine says nothing about stock.** The cart is quiet when all is well.
- **The subtotal counts every line on sale, also one that is out of stock,** as in #125.
  The subtotal follows the prices, not the stock, so it does not jump when the stock moves, and it can be worked out when inventory does not answer.
  The line says that it cannot be ordered, and placing an order checks the stock again (#133).

### Screen readers

- Every notice is a sentence on the page, never a colour alone.
- The page is read from the top: the heading, the sentence that counts the changed lines, then each line with its notices.
- **After a press, the status region says what the press did, and then every notice that was not on the page before it,** with the name of its line.
  For example, a press of plus: "Galaxy A56: 3 in your cart. Galaxy A56: We do not have 3 of this in stock just now. Choose fewer, or remove it."
  A notice that was there before the press is not read out again.
- **After "OK", the keyboard stays on that line:** the focus goes to the line's price, which says the new price, because the button has gone.

## The price seen

### In the database

One new migration, `V20261222120000__price_seen.sql`.

```sql
-- The price of one that the shopper last chose this line at, only to say when it changed. Never charged.
ALTER TABLE cart.cart_items ADD COLUMN price_seen_paise bigint
    CONSTRAINT cart_items_price_seen_range CHECK (price_seen_paise BETWEEN 1 AND 1000000000);
```

- **It is only for the notice.** No sum and no order ever reads it: the subtotal and checkout's quote always take today's price from catalog ([data-model.md](../high-level/data-model.md)).
- **Its limits are those of a price in catalog,** from 1 paisa to ₹1 crore (`ProductAdminController`).
- **It may be empty** for a line that was added before this ticket, because the cart cannot know what such a shopper saw. Such a line shows no notice of its price until the shopper adds more of it or presses "OK".
  The shop has not opened yet, so only the local shops of developers hold such lines.

### When it moves

The price seen moves only to a price that the page said it showed, so a notice can never hide a rise.

| What the shopper does | The price seen becomes |
|---|---|
| "Add to cart" of a new line | The price that the page showed beside the button. Without one, today's price |
| "Add to cart" of a version that is already a line | The price that the page showed. Without one, it stays |
| "OK" on a notice of a new price | The price that the page showed on the line |
| Plus, minus, or any other change of the quantity | It stays |
| Reading the cart, on any page | It stays |
| A merge, for a version that only one cart held | That cart's price seen |
| A merge, for a version that both carts held | The lower of the two |

Why each of these:

- **The price that the page showed, not today's price.** A tab can stay open for a day.
  If "Add to cart" took today's price, a shopper who saw ₹29,999 yesterday and pressed today would find ₹31,999 in the cart, and no notice.
  With the shown price, the cart says at once that the price went up.
- **A read never moves it.** The count in the header of #128 will read the cart on every page.
  A notice that a read ended would end on a page where nobody saw it.
- **A change of the quantity does not move it.** The page that the press came from may be old, and a press of plus is no answer to a notice.
  Only "OK" says that the shopper has seen the price.
- **The lower of two at a merge.** Of the two prices that the shopper chose the line at, the notice compares today's price with the lower one, so a rise above either of them shows (#126, rule 3: a merge keeps what both carts say).
  PostgreSQL's `least` leaves an empty one out.
- **The browser says what it showed, and the cart believes it.** A shopper who sends a wrong price changes only the notice on their own cart, never what anybody pays.
  The CSRF token (#64) keeps other websites from sending it.

### The direction

The answer says `priceChange` `UP` when today's price is higher than the price seen, `DOWN` when it is lower, and nothing when they are the same, when the line is not on sale, or when the price seen is empty.
It gives `priceSeenPaise` only together with `priceChange`, so the page compares no amounts.

## Stock

### One question to inventory for the whole cart

A read of the cart asks catalog once for every line (#125), and now inventory once for every line on sale: `InventoryApi.available(skus)`, one query in inventory.
That is two calls to other services, however many lines the cart holds (Rule 4 of [service-boundaries.md](../high-level/service-boundaries.md)).
A cart holds at most 50 lines, and inventory answers for up to 100 versions at once.
A cart without a line on sale asks inventory nothing.
Both calls happen after the cart's own query, with no transaction open (`ServiceCallGuard`).

### What each line says

| Available | `stock` |
|---|---|
| At least the quantity of the line | `IN_STOCK` |
| At least 1, but fewer than the quantity | `SHORT_OF_STOCK` |
| 0 | `OUT_OF_STOCK` |
| Inventory did not answer | `NOT_CHECKED` |
| The line is not on sale | nothing |

- Units held for an order are not available, as on the page of a product (#121).
- The number of units stays between the services. The answer holds only one of these four words.

### When inventory does not answer

The read catches any failure of the call, writes one line to the log with the event `cart_stock_not_checked`, and answers the cart with `NOT_CHECKED` on every line on sale.
The lines, their prices and the subtotal are there as always, because they come from catalog.
"Add to cart" still asks inventory first, and is refused when inventory does not answer (503 `service_unavailable` for a database that is down), because #125 lets nothing into a cart that is out of stock.

### Nothing is lowered by itself

The cart never lowers a quantity or takes a line out because of stock.

- A number of units is old a minute later: a reservation that runs out gives units back (#124), and a receipt adds some.
- Lowering a quantity changes what the shopper chose, without asking, on a read.
- Placing an order holds the stock and refuses what is not there (#123, #133), so the cart's notice is a warning, not the last check.

## The addresses

The four of #125 and #126 answer as before, with three new fields on each line:

```json
{
  "lines": [
    {
      "sku": "0193f...", "quantity": 3, "onSale": true, "pricePaise": 3199900, "amountPaise": 9599700,
      "priceChange": "UP", "priceSeenPaise": 2999900, "stock": "SHORT_OF_STOCK",
      "...": "as in #125 and #126"
    }
  ]
}
```

- `priceChange`: `UP`, `DOWN`, or null.
- `priceSeenPaise`: the price of one that the shopper last chose the line at, only when `priceChange` is not null.
- `stock`: `IN_STOCK`, `SHORT_OF_STOCK`, `OUT_OF_STOCK` or `NOT_CHECKED`, and null for a line that is not on sale.

**"Add to cart" takes the price that the page showed:** `POST /api/v1/cart/items` `{sku, quantity, priceSeenPaise}`.
`priceSeenPaise` may be left out. It must be a whole number from 1 to 1,000,000,000, or the request is refused with 400 `validation_failed` (a number with a point or in quotes: 400 `malformed_body`, as every whole number).

**"OK" is a new address:** `PUT /api/v1/cart/items/{sku}/price-seen` `{priceSeenPaise}`.

| Answer | When |
|---|---|
| 200 with the whole cart | The line's price seen is now the one sent. Sent again, it changes nothing more |
| 400 `validation_failed` | `priceSeenPaise` missing, below 1 or above 1,000,000,000 |
| 400 `malformed_body` | A number with a point, or in quotes |
| 404 `not_in_cart` | This browser's cart has no such line |
| 403 `csrf_invalid` | Without the CSRF token |

- It is open to everybody, signed in or not, as the other four. It finds the cart from the session or the cookie, so it can reach only the cart of whoever sends it (#125, #126).
- It counts as a change of the cart: a guest cart is kept 30 days more, and the note of the last merge's left-out lines goes, as with every change (#126).
- A signed-in request with a guest cookie merges first, as every cart request does.

## How it is built

- `Carts.shown` gives each line its `PriceChange` and its `Stock`, from catalog's answer, inventory's answer and the line's `price_seen_paise`.
  `ShownCart.Line` holds them, and `CartController` only copies them into the answer.
- `CartBook.addLine` and `setQuantity` stay as they were. `addTo` writes the price seen for a new line, and for an existing line when the page sent one.
  `seePrice` sets it for "OK".
- `CartBook.moveLines` carries `price_seen_paise` into the account's cart, with `least` for a version that both carts held.
- The website: `AddToCart` takes the price that its page shows (`priceSeenPaise`), the page of a product passes the chosen version's price, and a card its one version's.
  `CartLines` shows the notices with `priceNote`, `stockNote`, `changedNote` and `uncheckedNote` from `web/src/lib/cart.ts`, and "OK" with `seePrice`.
  `newNotices` finds what an answer brings that the page did not show, for the status region.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An admin raises the price of a version in a cart | The next read shows the new price, the notice with both prices, and "OK" |
| The price goes up, then back to the price seen | No notice |
| The price goes up twice before the shopper looks | One notice, from the price seen to today's |
| "OK" from a page that showed ₹31,999, while the price is ₹33,999 already | The price seen is ₹31,999, so the answer says it went up from ₹31,999 to ₹33,999 |
| "OK" pressed twice | The second changes nothing |
| "Add to cart" in a tab from yesterday that showed ₹29,999, and the price is ₹31,999 now | The line is added, and says that the price went up from ₹29,999 |
| A guest chose a version at ₹29,999, the account at ₹31,999, today ₹30,999, then a sign-in | One line, its price seen ₹29,999, and the notice says it went up |
| 3 in the cart, 2 available | "We do not have 3 of this in stock just now." The quantity stays 3 |
| Minus to 2 | The answer says nothing about stock any more |
| The last unit is held for somebody's order | The line says out of stock |
| A product in the cart is archived | "No longer sold", no notice of price or stock, and inventory is not asked about it |
| Inventory's database does not answer | The cart shows, with "We could not check the stock just now", and no line claims anything about stock |
| A line from before this ticket, without a price seen | No notice of price, until the shopper adds more or presses "OK" |
| A cart of 50 lines | Still one call to catalog and one to inventory |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-22), in [decisions.md](../../platform/decisions.md), "Notices in the cart". The owner can change them.

1. **When a price goes down, the cart says so too,** as when it goes up. Also possible: only rises. One rule for both is honest and easy to trust, and a drop is good news that a shopper may act on.
2. **A notice of a new price stays until the shopper presses "OK" on it, or adds more of the version from a page that shows the new price.** Also possible: it goes after the first read that shows it, or when the shopper leaves the cart. A read cannot know whether a person saw it, because the count of #128 reads the cart on every page.
3. **When the cart holds more of a version than can be bought now, it keeps the quantity and says so on the line,** and placing the order refuses what is not there (#133). Also possible: lower the quantity by itself, which changes what the shopper chose, on a read, from a number that is old a minute later.
4. **A line that is out of stock or not sold any more stays where it was, marked,** and the sentence above the lines counts it. Also possible: a section "No longer available" of its own, which moves lines while the shopper looks at them.

From building it:

5. **The price seen is the price that the page showed,** sent by the browser with "Add to cart" and "OK", and never today's price when the page sent one. Also possible: today's price at each press, which hides a rise from a shopper whose tab is old.
6. **A change of the quantity does not end a notice of price.**
7. **At a merge, a version that both carts held keeps the lower of the two prices seen.** Also possible: the higher, which can hide a rise above the lower one.
8. **The subtotal counts what is out of stock too.** Also possible: leave such lines out, which makes the subtotal jump with the stock, and leaves it unknown when inventory does not answer.
9. **When inventory does not answer, the cart shows without any word about stock,** and says once that it could not check.
10. **No notice says how many units are left,** as on the page of a product.

## What later tickets must do

- **#128 (drawer):** the drawer shows the same notices, with the same functions of `web/src/lib/cart.ts`. Its count reads the cart and so must never end a notice, which it cannot: no read moves the price seen.
- **#131 (checkout):** the quote takes today's prices, and can show the same notices before the shopper pays, from the cart's answer.
- **#133 (placing an order):** refuses what is out of stock with the reservation (#123), and `price_changed` when the quote moved (polluxkart-commerce, section 5). The price seen is not read there.
- **E20-06 (alerts of a lower price or of stock that is back):** may read `price_seen_paise`, with the shopper's consent.
