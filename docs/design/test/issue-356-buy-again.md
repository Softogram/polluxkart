# Test plan: E12-09 Buy again from a past order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #356.**
Ticket: #356 (E12-09).
Design: [../low-level/issue-356-buy-again.md](../low-level/issue-356-buy-again.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **IDOR (insecure direct object reference):** reaching somebody else's data by sending its number.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/cart/src/test/java/com/polluxkart/cart/internal/PutInRuleTest.java` | `./mvnw -B test -pl cart -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/BuyAgainTest.java`, one more test in `cart/CartWithoutInventoryTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` in `api/` |
| Component | `web/src/lib/buy-again.test.ts`, `BuyAgain.test.tsx` and `OrderDetail.test.tsx` beside the order's page | `pnpm test` in `web/` |
| Browser | `web/e2e/buy-again.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

The integration tests place every order through `POST /api/v1/orders`, as the checkout page does, because "Buy again" reads the lines that placing saved, with their versions and prices.
Placing takes the ordered lines out of the cart, so each test begins with the shopper's cart as placing left it, and counts only the rows of its own shopper.
Each test has its own shopper and pincodes from 410000, ten for each test.

## The rule of the cart (`PutInRuleTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | Three lines on sale with stock, an empty cart | Each `PUT_IN` as a new line at its quantity, with the price seen asked, in the order asked |
| R2 | A version that catalog does not know, and one that is not on sale | `NOT_ON_SALE`, and nothing to write |
| R3 | On sale with 0 units that can be bought, also when the cart holds it | `OUT_OF_STOCK`, and nothing to write |
| R4 | The cart holds 5, the line asks for 2; holds 2, asks for 2 | `ALREADY_IN_CART` for both, nothing to write |
| R5 | The cart holds 1 at a price seen of ₹31,999, the line asks for 2 at ₹29,999; and the other way round; and a cart line without a price seen | `PUT_IN`, raised to 2, with ₹29,999 as the price seen both times; the order's price for the line without one |
| R6 | The cart holds 49 versions, three new lines and one it holds already | The first new line `PUT_IN`, the other two `CART_FULL`, the held one as R4 says |
| R7 | Units that can be bought: 3 for a line of 3, 2 for a line of 3, and 2 for a held line of 3 that asks for 1 | `fewerInStock` false, true, true |
| R8 | A line of 11, two lines of one version, 51 lines | `IllegalArgumentException` for each, before anything is decided |

## `POST /api/v1/orders/{number}/buy-again` (`BuyAgainTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | An order of three lines, two black phones, one blue and three covers, placed in cash; then "Buy again" | 200; `lines` in the order of the order with `name`, `brand`, `choices`, `quantity`, `outcome` `PUT_IN` and `fewerInStock` false, and no other field; `inCart` 3, `leftOut` 0; the cart holds exactly those three versions at those quantities, the first line of the order at the top, each with the order's price as its price seen and no notice of a price |
| A2 | After the order, an admin raises the black phone's price | It goes in at today's price: the cart's line has the new price, the order's price as its price seen, and `priceChange` `UP`; the subtotal is today's prices times the quantities |
| A3 | Shopper B presses with shopper A's number; B has a line in their cart | 404 `order_not_found`, the body of a number that no order has (but the request id); B's cart exactly as before, A's cart without a line |
| A4 | A number that no order has | 404 `order_not_found` |
| A5 | After the order, the blue phone is switched off and the covers' product archived | The black phones `PUT_IN`, the others `NOT_ON_SALE`; `inCart` 1, `leftOut` 2; the cart holds only the black phones |
| A6 | After the order, every unit of the blue phone is written off | The blue one `OUT_OF_STOCK`, the others `PUT_IN` |
| A7 | After the order of three covers, only one more unit can be bought | The covers `PUT_IN` with `fewerInStock` true; the cart holds 3 of them, and says `SHORT_OF_STOCK` |
| A8 | The shopper's cart holds five covers and one black phone | Covers `ALREADY_IN_CART` and still 5; the black phones `PUT_IN` and now 2 |
| A9 | Two presses, one after the other | The second answer says `ALREADY_IN_CART` for each line; the cart's lines and its time of change are as the first press left them |
| A10 | Ten presses at the same moment | Every answer 200; the cart holds each line once at the order's quantity; exactly one answer says `PUT_IN` for each line, and the other nine `ALREADY_IN_CART` |
| A11 | The shopper's cart holds 49 other versions | The first line of the order `PUT_IN`, the next two `CART_FULL`; the cart holds 50 lines |
| A12 | The shopper has no cart, because the test deleted it | It is made, with the three lines |
| A13 | Every line of the order is off sale, and the shopper has no cart | Each `NOT_ON_SALE`, `inCart` 0, and still no cart |
| A14 | An order of three lines, and one of ten | One question to catalog and one to inventory for each, one query in the schema `orders`, and no other service asked |
| A15 | After "Buy again" | The order, its lines and its history unchanged, and no stock held by it (`stockOf` as before) |
| A16 | Signed out | 401 `unauthenticated` |
| A17 | A cancelled online order | Its lines go in as any order's |

## When a part fails (`CartWithoutInventoryTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | Inventory does not answer while a shopper presses "Buy again" | 503 `service_unavailable`, and the shopper's cart exactly as before |

## The access sweep (`WhoMayCallWhatTest`)

| Id | Case | Expected |
|---|---|---|
| W1 | `POST /api/v1/orders/{number}/buy-again` | In the list for whoever is signed in: 401 for a stranger, 403 `totp_required` for an admin without the code, never 403 or 500 for a shopper |

## The words (`buy-again.test.ts`)

| Id | Case | Expected |
|---|---|---|
| T1 | `summaryOf` with everything in, two of three in, one of three in, and nothing in | The sentences of the design, with the counts of the answer and "is" for one |
| T2 | `noteOf` for each outcome, with and without `fewerInStock` | The item of the design, with the brand, the name and the choices; none for a line `PUT_IN` with enough in stock; a product without choices has no comma after its name |
| T3 | No sentence holds a code such as `NOT_ON_SALE` | None |
| T4 | `buyAgain` | One `POST` to the order's address, then one read of the cart, whose answer the count shows; a failure of that read still gives the answer |

## The button (`BuyAgain.test.tsx`, `OrderDetail.test.tsx`)

| Id | Case | Expected |
|---|---|---|
| P1 | The order's page | A button "Buy again" right under the section with the payment sentence, and an empty status region |
| P2 | A press with everything in | One request for the order's number; the summary in the status region, no list, and the link "Go to your cart" to `/cart` |
| P3 | A press with one line off sale and one with fewer in stock | The summary "2 of 3 ...", and the list with both items in the order of the order |
| P4 | A press with nothing in | "Nothing from this order could go into your cart.", the list, and no link to the cart |
| P5 | A second press while the first is worked on | No second request; the button is busy and `aria-disabled`, and keeps the focus |
| P6 | The API answers 404, 401 and 503 | "We could not find this order.", "Please sign in to go on." and the shop's sentence for a failure; no link to the cart; a second press asks again |

## In a real browser (`buy-again.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper places a cash order of two products, then an admin stops selling one | The order's page with "Buy again", and nothing wrong on it (`look()`) |
| B2 | They press "Buy again" | "1 of 2 products from this order is in your cart, at today's prices.", the item of the product off sale, the count of the cart in the header, and nothing wrong on the page |
| B3 | "Go to your cart" | The cart with the one line at its quantity and today's price, and nothing wrong on it |
| B4 | Back on the order's page, a second press | The line "it was in your cart already", and the cart's quantity as before |

## What a failure of each part gives

| Part | Fails | What the shopper gets |
|---|---|---|
| The order's database | No answer | The shop's sentence for a failure, nothing in the cart |
| Catalog or inventory | No answer | The same (F1 for inventory) |
| The cart's database | No answer, or a refusal | The same, and the cart's transaction rolls back whole |
| The read of the cart after the press | No answer | The page shows what went in; the count follows at the next page (T4) |

## Reachability of each new write

| Write | The request that makes it | Read back by |
|---|---|---|
| A new line of `cart.cart_items` | `POST /api/v1/orders/{number}/buy-again` | A1 reads the cart's rows and `GET /api/v1/cart` |
| A raised quantity and its price seen | The same | A8 |
| A new row of `cart.carts` | The same, for a shopper without a cart | A12 |
| The cart's time of change | The same, only when a line was written | A9 |

## Not covered, and why

- **The merge of a guest cart after "Buy again":** it is #126's merge, unchanged, at the browser's next read of the cart.
- **A version deleted from catalog:** only a version that was never on sale can be deleted, and an order never holds one; R2 checks the rule for a version that catalog does not know.
- **A line of more than 10:** the database refuses it in an order (`order_items_quantity_range`); R8 checks the cart's own refusal.

## Seen failing

Forty-one mistakes were put into the code, one at a time, after a run without one passed: 23 in the API and 18 in the website.
Every one made at least one test fail. Among them:

- the order of another shopper goes into the cart, or a number that no order has answers as an empty order;
- a line off sale or out of stock goes in, or a full cart takes a 51st line;
- the cart's quantity and the order's add up, or a larger quantity in the cart is lowered;
- the higher of the two prices seen wins, or a raised line keeps no price seen at all;
- ten presses at once meet no held cart;
- a cart is made, or its time of change moves, when nothing went in;
- the lines go to the top of the cart in another order, or each outcome is told of another line;
- the page says "Everything" when a line is left out, writes "are" for one product, or names a product without its brand;
- a second press sends a second request, or the button is disabled while busy and drops the focus;
- the status region is missing until something happens, or the link to the cart shows when nothing went in.

Two were missed at first, and the tests are stronger now:

- **New lines all at one moment** passed, because the versions were made in the order of the order's lines, so the cart's second sort, by id, gave the same order. A1 places the order the other way round now.
- **A raised line keeps no price seen** passed, because the cart had seen the order's own price. A8 lets the cart see a higher price first, and expects the order's lower one.
