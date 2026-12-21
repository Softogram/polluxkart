# Test plan: E11-01 The guest cart

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #125 (E11-01).
Design: [../low-level/issue-125-guest-cart.md](../low-level/issue-125-guest-cart.md)

## Words used below

- **Guest:** a shopper who has not signed in.
- **Line:** one version in the cart, with how many of it.
- **Token:** the random value in the cookie `__Host-pk_cart` that says which cart is this browser's.
- **CSRF token:** the second value that every change must repeat, which other websites cannot read.
- **IDOR (insecure direct object reference):** reaching somebody else's data by changing an id in a request.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Axe:** a program that looks for mistakes that keep people with a disability out.

## The API (`make ci-api`)

`CartTest`, `CartRulesTest`, `GuestCartCleanupTest` and `CatalogVersionsTest` in `api/app`, through the whole program and a real PostgreSQL.
Every request goes through every filter, as a browser sends it, with `Browser`.
The tests that cover every address, `WhoMayCallWhatTest`, `ApiDescriptionTest`, `ServiceContractsTest` and `ServiceDependenciesTest`, see the new addresses and interfaces by themselves.

### Adding

| Id | Case | Expected |
|---|---|---|
| T1.1 | A stranger adds 2 of a version in stock | 200 with the line, its price, MRP, discount, picture, name, brand and choices, `amountPaise` twice the price, `units` 2, the subtotal. One cart row and one line in the database |
| T1.2 | The cookie of that first add | `__Host-pk_cart` with `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/`, no domain, 30 days. The database holds its SHA-256 hash, never the token |
| T1.3 | The same version again, 3 more | One line with 5, not two lines. The cookie is sent again with 30 days |
| T1.4 | Two adds of 1 at the same moment, in one cart | One line with 2, in several rounds |
| T1.5 | 8 in the cart, an add of 3 | 409 `quantity_limit`, still 8 |
| T1.6 | Quantities 0, 11, -1, 1.5, "2", `true`, ten thousand million, none, and no version or one that is no id | 400 `validation_failed` naming the field, or 400 `malformed_body`, and no cart, line or cookie |
| T1.6b | A receipt of stock of 1.5, 2.0 or "2" units | 400 `malformed_body`, and no stock (`StockTest`) |
| T1.7 | A version of a draft, of an archived product, a switched-off version, and an id that no version has | 409 `not_on_sale` for each, with the same answer, and nothing written. A first add sets no cookie |
| T1.8 | A version that was never received, and one whose units are all held | 409 `out_of_stock`, nothing written |
| T1.9 | 50 lines, then a 51st version | 409 `cart_full`. One more of a version already there passes |
| T1.10 | A stranger who has no cart makes 100 carts in an hour from one internet connection | The 101st is 429 `rate_limited`. An add to a cart that exists is not counted |

### Reading, changing, removing

| Id | Case | Expected |
|---|---|---|
| T2.1 | `GET` with no cookie | An empty cart, no cookie set, nothing written |
| T2.2 | `GET` with a token that no cart has | An empty cart |
| T2.3 | Three versions added one after another | The newest first |
| T2.4 | `PATCH` to 7, and to 10 | 7, then 10, and the amounts and subtotal from the server |
| T2.5 | `PATCH` to 0, 11, 1.5 | 400 `validation_failed`, the line unchanged |
| T2.6 | `PATCH` of a version that is not in the cart, and with no cart at all | 404 `not_in_cart` |
| T2.7 | `DELETE` of a line, and the same `DELETE` again | The cart without it, both times 200 |
| T2.8 | An admin archives a product that is in a cart | The line says `onSale` false, no prices, and the subtotal and `units` leave it out. `DELETE` still takes it out |
| T2.9 | An admin changes the price of a version in a cart | The next read shows the new price and amount |
| T2.10 | A cart with 1 line and with 30 lines | The same number of queries for the read, in each service |
| T2.11 | The headers of every answer | `Cache-Control` with `no-store` |

### Whose cart

| Id | Case | Expected |
|---|---|---|
| T3.1 | Browser B changes, removes and reads the version that is in A's cart | B's `PATCH` is 404 `not_in_cart`, B's `DELETE` and `GET` show B's own empty cart, and A's line is unchanged in the database |
| T3.2 | A browser sends a token that it made up | No cart. Its add makes a new cart with a new token, not the one it sent |
| T3.3 | `POST`, `PATCH` and `DELETE` without the CSRF token | 403 `csrf_invalid`, nothing changes |
| T3.4 | Who may call the four addresses | Everybody (`WhoMayCallWhatTest`) |

### How long a cart is kept

| Id | Case | Expected |
|---|---|---|
| T4.1 | A cart changed 30 days and 1 second ago | `GET` shows no cart, and an add makes a new cart with a new cookie |
| T4.2 | The job, with carts of 29 and 31 days | It deletes the one of 31 days with its lines, and says 1. The other stays |
| T4.3 | A change on day 29 | The cart lasts 30 days from that change |
| T4.4 | The job, with a signed-in cart that nobody changed for 400 days | The signed-in cart stays |
| T4.5 | The database itself: 0, 11 and -1 of one, a cart with no owner, and a hash of 31 bytes | Each is refused by its constraint, and 1 and 10 go in |

### The interfaces between services

| Id | Case | Expected |
|---|---|---|
| T5.1 | `CatalogApi.versions` for versions on sale, of a draft, archived, switched off, and unknown | Each known one once, in the order asked, with `onSale` right, and the unknown one left out. Three choices stand in the order of their fields, which is neither that of their values nor its reverse |
| T5.2 | The picture of a version | The first picture that shows its colour, or else the first picture of the product |
| T5.3 | 1 and 100 versions | Two queries in catalog, and one call to media, each time |
| T5.4 | `InventoryApi.available` | The units that can be bought now, 0 for a version that was never received, each once in the order asked, one query |
| T5.5 | Both, through JSON and back | Equal (`ServiceContractsTest`) |
| T5.6 | A card of a product with one version, with two, and with two of which a filter keeps one | `onlyVersion` is the id, null, and the id of the one that fits. The number of queries of a list does not change |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T6.1 | `AddToCart` pressed | One `POST` with the version and 1, then "Added to your cart." and a link to `/cart`, in a status region |
| T6.2 | `AddToCart` refused with each new code, and when nobody answers | The sentence of `explain` beside the button, never a code or a number |
| T6.3 | `AddToCart` pressed twice quickly | The button is off from the press until the answer, and one request |
| T6.4 | The lines of a cart | Name and choices as a link to the version's page, the price of one, the quantity, the amount, the subtotal and "(3 items)", all as the answer says, with no arithmetic |
| T6.5 | Plus and minus | One `PATCH` each with one more or one fewer, then the cart of the answer. Minus at 1 and plus at 10 cannot be pressed |
| T6.6 | Remove | One `DELETE`, then the cart of the answer. The last one leads to "Your cart is empty" |
| T6.7 | A change refused | The sentence beside the line, and the cart as it was |
| T6.8 | A line that is not sold any more | "No longer sold", no price, and "Remove" |
| T6.9 | The page `/cart` with lines, empty, and failing | The lines; "Your cart is empty" with a link to the front page; `PageFailed` with its reference |
| T6.10 | The page `/cart` | One call to the API, with the visitor's cookie. `noindex`, and its title in `addresses.test.ts` |
| T6.11 | The page of a product, in stock, out of stock, and unknown | The button; the sentence in its place; the button |
| T6.12 | A card with `onlyVersion`, and without | "Add to cart" for that version; "Choose a version" to the page of the product |
| T6.13 | Every sentence of the new codes | Plain words, no code, no digits (`explain.test.ts`) |
| T6.14 | The colours of the new parts | Pass the contrast test |

## The whole shop (`make ci-e2e`)

`cart.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page.
Two products of its own: one with one version, received, and one in two colours, of which one is received.

| Id | Case | Expected |
|---|---|---|
| T7.1 | A guest opens `/cart` | "Your cart is empty", and the link leads to the front page |
| T7.2 | The guest adds the first product from its card in a list, and the second from its page in the colour in stock | "Added to your cart." each time |
| T7.3 | The guest opens the cart from the link in the header | Both lines, the newest first, with the prices of the products and the subtotal of both |
| T7.4 | Plus on one line, minus, then remove | The quantity, the amount and the subtotal change each time, from the server |
| T7.5 | The guest opens the page again | The cart is still there |
| T7.6 | The page of the colour out of stock | No button, and the sentence that it cannot go into the cart |
| T7.7 | Only with the keyboard: add, open the cart, plus, remove | Each works, and the focus stays on the line |

## Not covered

- Two tabs that make the first cart at the same moment. The design says what happens, and no test can make a browser keep two cookies.
- A cart with 50 lines in a real browser. The API tests cover the limit.
- The cart after sign-in. That is #126.

## Seen failing

73 mistakes were planted in the code one after another, 42 in the API and 31 in the website, and the tests ran against each.
In the API: 11 of one version, an add past 10 cut to 10, adding again that sets the quantity, 49 and 51 versions, a draft, an archived product or a switched-off version on sale, no look at stock, units on hand in place of units that can be bought, a token that a browser sent taken as the cart's, the token itself kept in place of its hash, each part of the cookie, 31 days, an old cart still read or changed, a change that does not keep the cart longer, no lock, every add counted against the limit or none, 200 carts an hour, each sum, the oldest line first, the MRP as the price, the wrong picture, one query for each version, 101 versions at once, a wrong code, a change that adds a missing line, a card that always names a version, and 1.5 and "2" taken as whole numbers.
In the website: two in place of one, a refusal that says it was added or shows its code, no status, no link to the cart, no name for a screen reader, a button for a version out of stock or none when the stock is unknown, the wrong version, a card that adds with several versions or never, each step and its edges, a page that shows its own sums, "1 items", a second change while the first runs, a refusal beside every line or none, no "No longer sold", the focus left on a removed line, a link without the version, a busy button that loses the focus, the empty cart leading elsewhere, a failure that shows nothing, and a sentence with a number.

70 were noticed at once.
Three showed a gap that is now closed:

- **A database that takes 11 of one version went unnoticed,** because the API refuses 11 before the database sees it. T4.5 now writes into the database itself: 0, 11 and -1 of one, a cart without an owner, and a hash that is no SHA-256 are all refused there.
- **A job that also deletes signed-in carts went unnoticed,** because there are none before #126. T4.4 now puts one there, unchanged for 400 days, and the job leaves it.
- **Choices in the order of their values went unnoticed,** because the reverse order of "Black" and "128 GB" happens to be the right one. T5.1 now has three choices, whose order is neither.

One mistake showed code that could never run: "Add to cart" kept its own note of a press on its way, but the button is off from the press until the answer, so a second press never arrives. The note is gone. T6.3 shows that the button is off, and a button that stays on while busy is noticed.
