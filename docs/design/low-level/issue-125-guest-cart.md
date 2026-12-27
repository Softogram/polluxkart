# E11-01 The guest cart

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/cart/` (the cart), `api/catalog/` (`CatalogApi`, and the one version of a card), `api/inventory/` (`InventoryApi.available`), and `web/src/app/(shop)/(store)/cart/` with `web/src/components/cart/`.**
Ticket: #125 (E11-01), part of epic #21.
Test plan: [../test/issue-125-guest-cart.md](../test/issue-125-guest-cart.md)

## Words used below

- **Guest:** a shopper who has not signed in.
- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB (#107).
- **Line:** one version in the cart, with how many of it.
- **Cookie:** a small value that the browser keeps for our website and sends with every request to it.
- **Token:** a long random value in a cookie, which says which cart is this browser's. Whoever has it has the cart.
- **Hash:** a fingerprint of a value that cannot be turned back into the value. The database keeps only the hash of a token.
- **CSRF (cross-site request forgery):** a trick in which another website makes the shopper's browser send us a change. Every change must repeat a second token that other websites cannot read (#64).
- **Subtotal:** the sum of the lines at today's prices, before delivery and before anything that checkout adds.
- **Island:** a small part of a page that runs in the browser, inside a page that the server built.

## Why

A shopper puts what they want into a cart before they pay, often over several visits, and often before they have an account.
The first version's cart, checkout and server each worked out their own totals, and they did not agree (`docs/legacy/audit-2026-09.md`, sections 3.4 and 4).
So here the cart keeps only what was chosen and how many, and every amount on the page comes from the server, worked out from today's prices.

## What the shopper sees

- **"Add to cart"** below the price on the page of a product, for the chosen version. It is always visible, also on a phone, and it is a real button of 44 pixels.
  After a press the shopper stays on the page, and a message beside the button says "Added to your cart." with a link "Go to your cart".
  A version that is out of stock has no button. In its place a sentence says that it cannot go into the cart while it is out of stock.
  When the stock could not be checked, the button stands there, and the server decides.
- **On a card in a list,** "Add to cart" when exactly one version of the product fits the list, and "Choose a version" when several do.
  "Choose a version" leads to the page of the product, because a card cannot know which of them the shopper wants.
- **A link "Cart" in the header,** on every page. The number of things in it comes with the cart drawer (#128).
- **The page `/cart`:** one line for each version, the newest first, with its picture, its name and choices ("Black, 128 GB") as a link to its page, the price of one, how many, and the amount of the line.
  Beside how many stand a minus and a plus button of 44 pixels, and "Remove".
  Below the lines: "Subtotal (3 items)", the amount, "Inclusive of all taxes.", and "Delivery is worked out at checkout."
- **An empty cart** says "Your cart is empty" and leads to the front page.
- **A line whose product is not sold any more** shows its name, "No longer sold", no price, and "Remove". It counts neither in the subtotal nor in the items. Notices about prices and stock come with #127.
- **Every refusal** says in plain words what happened, beside the button that was pressed, and the cart stays as it was.

## The cart in the database

Schema `cart`, owned by the cart service ([data-model.md](../high-level/data-model.md)).

```sql
CREATE TABLE cart.carts (
    id          uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id     uuid        CONSTRAINT carts_user_uq UNIQUE,       -- for #126
    token_hash  bytea       CONSTRAINT carts_token_uq UNIQUE
                            CONSTRAINT carts_token_hash_length CHECK (octet_length(token_hash) = 32),
    created_at  timestamptz NOT NULL,
    changed_at  timestamptz NOT NULL,
    CONSTRAINT carts_have_an_owner CHECK (user_id IS NOT NULL OR token_hash IS NOT NULL)
);

CREATE TABLE cart.cart_items (
    cart_id   uuid        NOT NULL REFERENCES cart.carts (id) ON DELETE CASCADE,
    sku_id    uuid        NOT NULL,                                 -- catalog's id, no foreign key
    quantity  integer     NOT NULL CONSTRAINT cart_items_quantity_range CHECK (quantity BETWEEN 1 AND 10),
    added_at  timestamptz NOT NULL,
    PRIMARY KEY (cart_id, sku_id)
);
```

- **No price is stored.** The page always shows today's price, from catalog.
  `price_seen_paise` of the data model, the price that the shopper saw last, comes with #127, which decides when it changes.
- **A version is a line once** (the primary key), so adding it again raises its quantity.
- **The database refuses a quantity outside 1 to 10** and a cart without an owner, also when the code has a mistake.
- `user_id` is in the table already, so that #126 needs no new table. Nothing writes it in #125.

## The cookie

- `__Host-pk_cart`: 32 random bytes from `SecureRandom`, written as base64url, with `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/` and no domain, like the session cookie (#92).
  `HttpOnly` means no script can read it, not even ours. The `__Host-` name makes the browser refuse it from anywhere but our own address.
- **The database keeps only its SHA-256 hash,** so a copy of the database holds no usable cart.
- **The first add sets it, and nothing else does.** A visit, the page of the cart and a refused add set no cookie, so a visitor who only looks leaves nothing in the database.
- **Every change sends it again with 30 more days,** because a cart is kept 30 days after its last change.
- **A token that is unknown, or older than 30 days, counts as no cart.** An add then makes a new cart with a new token. A token that a browser sends is never taken as a new one, so nobody can choose the token of somebody else's cart.

## The addresses

All four are open to everybody, signed in or not, and every change needs the CSRF token.
Every answer is the whole cart, so the page shows the server's numbers after each change without asking again.

| Request | What it does | Refusals |
|---|---|---|
| `GET /api/v1/cart` | The cart of this browser, or an empty one | none |
| `POST /api/v1/cart/items` `{sku, quantity}` | Adds, or raises the quantity of a line | 400 `validation_failed`, 409 `not_on_sale`, 409 `out_of_stock`, 409 `quantity_limit`, 409 `cart_full`, 429 `rate_limited` |
| `PATCH /api/v1/cart/items/{sku}` `{quantity}` | Sets how many | 400 `validation_failed`, 404 `not_in_cart` |
| `DELETE /api/v1/cart/items/{sku}` | Takes the line out. A line that is not there is fine | none |

```json
{
  "lines": [
    {
      "sku": "0193f...", "slug": "galaxy-a56", "name": "Galaxy A56", "brand": "Samsung",
      "choices": "Black, 128 GB", "options": { "colour": "Black", "storage": "128 GB" },
      "picture": { "files": [{ "address": "...", "width": 160, "height": 160 }], "alt": "..." },
      "quantity": 2, "onSale": true,
      "pricePaise": 2999900, "mrpPaise": 3499900, "discountPercent": 14, "amountPaise": 5999800
    }
  ],
  "units": 2,
  "subtotalPaise": 5999800
}
```

- `quantity` is a whole number from 1 to 10. 0, 11 and -1 are refused with 400 `validation_failed`, which names the field.
  1.5, 2.0, "2" and `true` are refused with 400 `malformed_body`, as in every request of the API (below, "Whole numbers").
- **`not_on_sale`:** a version that nobody may buy now: switched off, of a product that is a draft or not sold any more, or one that does not exist. All four get the same answer, so a stranger learns nothing about drafts.
- **`out_of_stock`:** nothing of the version can be bought now (`InventoryApi.available`, below). A quantity above what is in stock is not checked here: #127 decides what happens then, and placing the order checks again (#133).
- **`quantity_limit`:** the add would make the line more than 10. The quantity stays as it was. Setting it to 10 with `PATCH` is fine.
- **`cart_full`:** the cart has 50 lines, and this version would be the 51st.
- **`not_in_cart`:** this browser's cart has no such line. A line of another cart answers the same, because no other cart can be named.
- `pricePaise`, `mrpPaise`, `discountPercent` and `amountPaise` are null for a line that is not on sale. `amountPaise` is `pricePaise` times `quantity`, and `subtotalPaise` the sum of the lines on sale, worked out with `Money`, which refuses an overflow.
- `options` are the choices by their key, as the address of the version's page names them (`pageOfProduct`, #113).
- The answer says `Cache-Control: no-store`, like every answer of the API that does not say otherwise.

## Who may change which cart

- There is no id of a cart in any address or body. The server finds the cart from the cookie, so a browser can only ever name its own cart.
- A line is named by the id of its version inside that cart. The same id in another browser names a line of that other cart, or nothing.
- A guessed token finds no cart: it is 256 random bits.

## How the cart service asks the others

The cart may use identity, catalog and inventory (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).
It calls them only through their interfaces, and never while a transaction of its own is open (`ServiceCallGuard`).

- **`CatalogApi.versions(skus)`**, new: for up to 100 versions, each once and in the order asked, whether it is on sale, its product's address and name, its brand, its choices in words and by key, its price, MRP and discount, and its picture.
  Two queries in catalog and one call to media, however many versions are asked (Rule 4).
  A version that catalog does not know is left out, and the cart counts it as not on sale.
  Its picture is the first picture of the product that shows one of the version's choices, or else its first picture, the same rule as on a card (#112).
- **`InventoryApi.available(skus)`**, new: how many units of each version can be bought now, with one query, as `Availability.of` works it out (#121).
  The number stays between the services. Shoppers see only whether a version could be added.
- **A read** is one query in the cart's schema, then one call to catalog.
- **An add** asks catalog and inventory first. Then, in one short transaction, it locks the cart's row, checks the lines, and writes. Every change of one cart therefore waits for the one before it, so two presses at the same moment add 2 and not 1.

## Whole numbers

Building the cart found a mistake that was older than it.
The library that reads the JSON of a request, Jackson, turned 1.5 into 1 and "2" into 2 for a whole number, without a word.
So a page that sent 1.5 units, or an amount in paise with a fraction, would have changed what somebody buys or pays.
Now `JsonConfiguration` refuses a number with a point and a number in quotes, wherever the API wants a whole number, with 400 `malformed_body`.
`StockTest` and `CartTest` show it.

## A card knows its one version

`GET /api/v1/products` and the other lists (#109) give each card `onlyVersion`: the id of the version when exactly one version of the product fits the list, and null when several do.
It comes from the same query as the price of the card, so the list still asks the database as often as before.

## The rate limit

Making a new cart counts against 100 new carts an hour for each internet connection, beside the shop's 600 requests a minute ([security.md](../../platform/security.md), "How often is too often").
A browser that has a cart is not counted again, so a shopper never meets it.
Without it, one computer could fill the database with empty carts at 600 a minute.

## How long a guest cart is kept

30 days after its last change, as the cookie.
The job `guest_cart_cleanup` deletes older guest carts every hour, at most 10,000 in a run, with their lines.
The cart is gone for the shopper at 30 days even when the job has not run yet, because an older token counts as none.

## What the website does

- `/cart` is built for every request with `serverApi`, which passes on the visitor's cookie, and is `noindex`.
  Its `loading.tsx` shows the shape of the lines while it waits. A failure shows `PageFailed` with its reference.
- `CartLines` is an island: a press sends the change with `browserApi`, which adds the CSRF token, and shows the cart that the answer holds.
  While a change of a line is on its way, that line takes no second press.
- `AddToCart` is an island too, on the page of a product and on cards, so pages that everybody shares still read no cookie.
- The page does no arithmetic on money: every amount is `formatPaise` of a number from the answer.
- Every new code has a sentence in `explain.ts`.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A visitor opens `/cart` with no cookie | "Your cart is empty". Nothing is written, no cookie is set |
| Two presses of "Add to cart" at the same moment | One line with 2 |
| 8 in the cart, and an add of 3 | 409 `quantity_limit`, still 8 |
| 50 lines, and a 51st version | 409 `cart_full`, nothing changes. Another of a version already there is fine |
| An admin archives a product that is in a cart | "No longer sold" on its line, out of the subtotal |
| An admin changes a price | The new price on the next read. #127 adds a notice |
| The last unit is sold while the cart holds one | The line stays. #127 says so on the line, and the order checks again (#133) |
| The first add in two tabs at the same moment, with no cookie | Two carts, and the browser keeps the cookie of the later answer. The other cart is never seen again, and goes after 30 days. It is rare, and only the first press of a new cart can meet it |
| A token from a cart deleted after 30 days | No cart. The next add makes a new one |
| A change without the CSRF token | 403 `csrf_invalid`, nothing changes |
| JavaScript is off | `/cart` shows the lines. The buttons need JavaScript, and say so nowhere, as the rest of the shop's changes do |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "The guest cart". The owner can change them.

1. **The most of one version: 10, for every product.** A lower limit for some products can come later as a field of the product.
2. **A guest cart is kept 30 days after its last change.**
3. **The cart shows a subtotal before sign-in,** from the server, with "Inclusive of all taxes." and "Delivery is worked out at checkout." The total of an order comes only from checkout (#131).
4. **After "Add to cart" the shopper stays on the page,** with a short message and a link to the cart. The cart drawer (#128) may change this.
5. **At most 50 different versions in a cart.**
6. **An empty cart leads to the front page.**

From building it:

7. **Adding a version that is out of stock is refused,** and its page shows no button. A quantity above the stock is #127's question.
8. **An add above 10 is refused,** and the cart stays as it was, rather than lowering the quantity without asking.
9. **A card adds only when one version fits,** and otherwise leads to the page of the product.
10. **A line that is not sold any more stays, marked, without a price,** until the shopper removes it. #127 decides more.
11. **100 new carts an hour for each internet connection.**
12. **The newest line first.**

## What later tickets must do

- **#126 (signed-in cart):** a cart with `user_id` and no token. Find it by `@AuthenticationPrincipal`, merge the guest cart into it, and clear the cookie. `carts_have_an_owner` already allows it.
- **#127 (notices):** add `price_seen_paise` and the flags, from `CatalogApi.versions` and `InventoryApi.available`, which are both in place.
- **#128 (drawer):** the number in the header from `units`, and the place of the message after "Add to cart". The sticky bar with the price and "Add to cart" at the bottom of a product's page on a phone stands there too, because it must share the bottom of the screen with the bar of compare (#115).
- **#131 (checkout):** a button "Go to checkout" below the subtotal, and the quote from the same prices.
- **#133 (placing an order):** `CartApi`, to read the lines and to clear the ordered ones.
- **E16-08 (deleting an account):** BUILT (#167, 2026-12-27). It deletes the account's cart. A guest cart belongs to nobody and stays.
