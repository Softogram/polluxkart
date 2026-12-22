# cart

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13), confirmed ticket by ticket. Built in slice S4.**
The guest cart is BUILT (#125, 2026-12-21): [../../design/low-level/issue-125-guest-cart.md](../../design/low-level/issue-125-guest-cart.md).
The signed-in cart and the merge on sign-in are BUILT (#126, 2026-12-22): [../../design/low-level/issue-126-signed-in-cart-merge.md](../../design/low-level/issue-126-signed-in-cart-merge.md).
The notices of a changed price and of stock are BUILT (#127, 2026-12-22): [../../design/low-level/issue-127-cart-notices.md](../../design/low-level/issue-127-cart-notices.md).

## Owns

Guest and signed-in carts, cart items, the merge of a guest cart on sign-in, and the wishlist.
Schema: `cart`.

## Promises

- A guest cart is identified by a random token in an httpOnly cookie; only its hash is stored.
- A signed-in shopper's cart belongs to the account, so it is the same on every device.
- After sign-in, the guest cart merges into the account's cart once, on the first cart request that carries both: both quantities of a version are added, at most 10, and at most the 50 newest versions stay. The line, or the cart, says what the merge changed.
- Signing out leaves that browser with no cart, and never copies the account's cart into a guest cart.
- The cart never stores a price it will charge. It keeps the price that the shopper last chose a line at, the price that the page showed, only to say when the price changed. Only "Add to cart" and "OK" on the notice move it, never a read.
- Each cart line shows today's price, whether it went up or down since the shopper chose it, and whether it can be ordered as it is: in stock, short of stock, out of stock, or not checked when inventory did not answer. It never says how many units there are, and never lowers a quantity by itself.
- A product that is not sold any more stays in the cart, without a price, until the shopper removes it.
- Quantity per SKU is between 1 and 10, and a cart holds at most 50 SKUs.
- A guest cart is kept 30 days after its last change.
- The wishlist requires sign-in.

## Interface (planned)

`CartApi`: get a cart's lines (SKU ids and quantities) for quoting; clear the lines that became an order.

Built (#131): `CartApi.linesOf(account)`, the lines of the account's own cart, newest first, each a version and its quantity with no price, for the checkout quote. A guest cart is never in it: a read of the cart merges it first (#126).

Built (#166): `CartDataApi.cartOf(user)`, the account's cart with the names of its products, for the shopper's copy of their data. A guest cart is never in it.

## Endpoints

Built (#125): `GET /api/v1/cart`, `POST /api/v1/cart/items`, `PATCH /api/v1/cart/items/{sku}`, `DELETE /api/v1/cart/items/{sku}`.
Built (#127): `PUT /api/v1/cart/items/{sku}/price-seen`, the "OK" on a notice of a new price.
Each answers the whole cart, with every amount worked out from today's prices.

Planned: `GET/POST/DELETE /api/v1/wishlist`.

## What it asks the others

- `CatalogApi.versions`: what each version in the cart is now, with its price, and whether it is on sale.
- `InventoryApi.available`: whether a version can be bought now, before it goes in, and on every answer, once for all lines on sale. When it fails, the answer says `NOT_CHECKED` and an add is refused.
- Who is signed in: the account that `SessionFilter` found for the request, with its role from `identity.api.Role`.

## Jobs

- `guest_cart_cleanup`, every hour: deletes guest carts that nobody changed for 30 days.

## Events

None. The merge happens on the cart's own request after sign-in, because only the browser knows its guest cart (#126).
order will call cart to clear the ordered lines.

## Refuses

- Quantities outside 1 to 10, and a price seen outside 1 paisa to ₹1 crore (`validation_failed`), and a fraction or a text in place of a whole number (`malformed_body`).
- Adding an archived or unpublished product, or a switched-off version (`not_on_sale`).
- Adding a version that is out of stock (`out_of_stock`), past 10 of one version (`quantity_limit`), or a 51st version (`cart_full`).
- Changing, or pressing "OK" on, a line that the cart does not hold (`not_in_cart`).
- More than 100 new carts an hour from one internet connection (`rate_limited`).

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - where the cart becomes a quote
