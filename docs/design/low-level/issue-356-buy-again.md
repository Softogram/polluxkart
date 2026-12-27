# E12-09 Buy again from a past order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23), in `api/cart/`, `api/order/` and `web/src/app/(shop)/(account)/account/orders/[number]/`.**
Ticket: #356 (E12-09), part of epic #22.
Test plan: [../test/issue-356-buy-again.md](../test/issue-356-buy-again.md)

## Words used below

- **Buy again:** a button on the page of a past order that puts the lines of that order back into the shopper's cart, so that they can order them once more.
  The first version called it "Re-order".
- **The order's page:** `/account/orders/<number>`, the page of one order of the shopper (#136).
- **Line:** one version of a product with its quantity, in an order or in a cart.
- **Version (SKU):** one thing that can be bought, such as the black phone with 128 GB.
- **On sale:** a version that is published, switched on, and of a product that is not archived (#107).
- **Price seen:** the price of one that the cart remembers for each line, only to say later that today's price differs (#127).
  It is never charged.
- **Interface of a service:** the methods that other services may call, here `CartApi` in `api/cart/src/main/java/com/polluxkart/cart/api/`.
  The order service never writes the cart's tables itself ([service boundaries](../high-level/service-boundaries.md), rule 3).
- **Idempotent:** safe to repeat; doing it twice has the same effect as doing it once.
- **IDOR (insecure direct object reference):** reaching somebody else's data by sending its number.
  Order numbers follow each other, so anybody can guess the next one.

## What was already decided before this document

- **A shopper sees and acts only on their own orders**, and "not yours" answers exactly like "does not exist" ([order](../../services/order/README.md), "Ownership"; built in #135 and #136).
- **Every amount comes from the API, and the website adds nothing up** ([polluxkart-commerce](../../../.claude/skills/polluxkart-commerce/SKILL.md)).
- **The cart never stores a price it will charge.** Each line shows today's price, and says when it went up or down since the price seen (#127).
- **A cart holds at most 10 of one version and at most 50 versions** (`Carts.MOST_OF_ONE`, `Carts.MOST_LINES`, #125).
- **Stock is told in words, never as a number of units** (#121, #127).
- **The parity checklist needs "Re-order from a past order" rebuilt**, unless the owner drops it in writing ([parity checklist](../../legacy/parity-checklist.md); decisions.md, "The history of orders and the page of one order (2026-12-22)").
- **Out of scope by the ticket:** buying again from the list of orders, and from an email.

## Why

A shop of electronics sells many things that people buy again: cables, chargers, batteries, covers.
The first version had a button for it, and its code put each line into the cart at the old price and called it in stock without asking (`legacy/frontend/src/pages/OrdersPage.jsx`, `handleReorder`).
So a shopper could see a price that no longer held and a product that could not be bought.

The rebuild does it on the server: the order service reads the lines of the shopper's own order, and the cart service decides, under its own rules, which of them go in.
Every line that cannot go in is named on the page with its reason.

## Questions on the ticket, and how they were settled

The ticket asked one question, and building it raised six more.
None of them touches money, the law or the owner's accounts, or changes what the shop is, so all are delegated choices ([decisions.md](../../platform/decisions.md), "Buying again from a past order (2026-12-23)").

1. **Is "Buy again" wanted at launch?** Yes.
   The parity checklist needs it, and only the owner may drop a line of it in writing.
   Also possible: leave it out until the owner says.
2. **A line that the cart holds already keeps the larger of the two quantities, never their sum.**
   The order of 2 cables meets a cart with 1 cable: the cart holds 2.
   The order of 2 cables meets a cart with 3: the cart keeps 3.
   So a second press, a press in another tab, or two presses at the same moment change nothing more, without any key to remember.
   Also possible: adding the quantities, with an `Idempotency-Key` so that one press counts once; but a press from a second tab carries a new key, and would add again.
3. **A line goes in when at least one unit can be bought now, in its old quantity.**
   When fewer can be bought than that, it goes in all the same, and the page says so in words, as the cart does for every line (`SHORT_OF_STOCK`, #127).
   Also possible: lowering the quantity to what is in stock, which would tell the shopper how many units the shop has.
4. **The price seen of a line that goes in is the order's price of one,** so the cart says "The price went up from ₹X to ₹Y" when today's price differs.
   A line that the cart held already keeps the lower of its own price seen and the order's, as the merge of a guest cart does (#126), so that a rise above either shows.
5. **When the cart is full, lines go in in the order of the order until it holds 50 versions,** and each one after is named: "Your cart is full."
   Also possible: refusing the whole press, which would put in nothing that fits.
6. **A line that is not on sale, or out of stock, changes nothing in the cart,** also when the cart holds it already: the cart shows such a line as it is (#127).
7. **The shopper stays on the order's page,** which says what went in and names every line that did not, with a link to the cart.
   The count of the cart in the header follows at once.
   Also possible: opening the cart page, which would have to carry the list of lines left out through its address.
8. **"Buy again" stands on the page of every order,** whatever its status, also an online order that was never paid and is cancelled.
9. **The lines of the order stand at the top of the cart, in the order of the order.**

## What the shopper sees

On the order's page, under the payment sentence, a button "Buy again".
While the press is worked on, the button shows a spinner and takes no second press.
Then, in a status region that a screen reader announces:

| What happened | The sentence |
|---|---|
| Every line is in the cart | "Everything from this order is in your cart, at today's prices." |
| Some lines are in it | "2 of 3 products from this order are in your cart, at today's prices.", or "1 of 3 products from this order is in your cart, at today's prices." |
| None is in it | "Nothing from this order could go into your cart." |

Below it, a list with one item for each line that needs a word, in the order of the order:

| The line | Its item |
|---|---|
| Not on sale | "Samsung Galaxy A56, Blue: no longer on sale." |
| Out of stock | "Samsung Galaxy A56, Blue: out of stock just now." |
| The cart is full | "Samsung Galaxy A56, Blue: your cart is full. It holds at most 50 different products." |
| In the cart, with fewer in stock than its quantity | "Samsung Galaxy A56, Blue: in your cart, but we do not have that many in stock just now." |
| In the cart already, with at least as many | "Samsung Galaxy A56, Blue: it was in your cart already.", and with fewer in stock than the cart holds, "Samsung Galaxy A56, Blue: it was in your cart already, but we do not have that many in stock just now." |

A line that went in at its quantity, with enough in stock, needs no item.
A product with one version is named without a comma, such as "Spigen Clear Case: no longer on sale.".
Then a link "Go to your cart", when anything of the order is in it.

When the press fails, the sentence says why with the shop's usual words (`explain` of `web/src/lib/api/explain.ts`): "Please sign in to go on." for a session that ended, "We could not find this order." for an order that is not the shopper's, and the shop's general sentence for a failure of the shop, after which a second press tries again.
Nothing went into the cart then.

## How it is built

### The cart: `CartApi.putIn`

```java
List<PutLine> putIn(UserId account, List<WantedLine> lines);
```

- `WantedLine(SkuId sku, int quantity, Money priceSeen)`: a version, how many (1 to 10), and the price of one that the shopper saw it at.
  Each version at most once, and at most 50 lines, or `IllegalArgumentException`.
- `PutLine(SkuId sku, Outcome outcome, boolean fewerInStock)`, one for each line asked, in the same order.
  `Outcome` is `PUT_IN`, `ALREADY_IN_CART`, `NOT_ON_SALE`, `OUT_OF_STOCK` or `CART_FULL`.
  `fewerInStock` is true only for a line in the cart whose quantity is above what can be bought now.

The steps, in `CartForOthers.putIn`:

1. One question to catalog, `CatalogApi.versions`, for all lines, and one to inventory, `InventoryApi.available`, for those on sale.
   Both before a transaction opens, as every change of the cart does (`ServiceCallGuard`).
2. When no line is on sale with a unit to buy, the answer is ready, and the cart is not touched, nor made.
3. Otherwise one transaction: the account's cart is held (`holdOrMakeOfAccount`, which makes it when there is none), its lines are read, and the pure rule `PutInRule.decide` says what becomes of each line.
4. Each line that goes in is written: a new line with `addLine`, or a line the cart holds with fewer with `setQuantity` and `seePrice`.
   When anything was written, the cart is touched, which ends the note of an earlier merge.
   When nothing was written, nothing changes, also not the cart's time of change.

The rule, for each line in the order asked:

1. Catalog does not know it, or it is not on sale: `NOT_ON_SALE`.
2. Inventory says that no unit can be bought now: `OUT_OF_STOCK`.
3. The cart holds it with at least that many: `ALREADY_IN_CART`.
4. The cart holds it with fewer: `PUT_IN`, raised to the quantity asked, with the lower of the two prices seen.
5. The cart holds 50 versions: `CART_FULL`.
6. Otherwise: `PUT_IN`, a new line at the quantity asked, with the price seen asked.

`fewerInStock` compares the units that can be bought with what the cart then holds of the line.
A new line is added a microsecond before the one above it, so the lines stand at the top of the cart in the order asked (the cart shows the newest first).

Two presses at the same moment meet at the cart's row: the second waits for the first, then reads what the first wrote, and every line is `ALREADY_IN_CART`.
Two presses of a shopper with no cart yet meet at the one row that `holdOrMakeOfAccount` makes.

### The order: `POST /api/v1/orders/{number}/buy-again`

`OrderController.buyOrderAgain`, for a signed-in shopper, no body, no `Idempotency-Key` (the rule above makes the call idempotent).
It calls `BuyingAgain.buyAgain(shopper, number)` in `order.internal`:

1. `OrderBook.toBuyAgain(shopper, number)` reads the order's lines with one query, which names the number and the shopper together, so another shopper's order gives no line, exactly as a number that no order has.
   Then 404 `order_not_found`, and the cart service is not asked.
2. `CartApi.putIn(shopper, lines)`, each line with its quantity and its price of one as it was sold.
3. One log line, `order_bought_again`, with how many lines the order has and how many are in the cart now; never the number or the products.

The answer, `BoughtAgainView`, 200:

```json
{
  "lines": [
    { "name": "Galaxy A56", "brand": "Samsung", "choices": "Black", "quantity": 2,
      "outcome": "PUT_IN", "fewerInStock": false },
    { "name": "Clear Case", "brand": "Samsung", "choices": "", "quantity": 1,
      "outcome": "NOT_ON_SALE", "fewerInStock": false }
  ],
  "inCart": 1,
  "leftOut": 1
}
```

Each line is named as it was sold, because its product may be renamed or gone.
`inCart` counts the lines that are `PUT_IN` or `ALREADY_IN_CART`, and `leftOut` the others, so the page counts nothing itself.
The answer holds no price: the cart's own answer has today's prices and its notices.

When catalog, inventory or the database does not answer, the answer is the shop's usual failure (503 `service_unavailable` or 500), and nothing changed in the cart.

### On the website

- `web/src/lib/buy-again.ts`: `buyAgain(number)` sends the request through the browser's API client, then asks for the cart with `askForCart()` so the count and the drawer show the new cart; a failure of that second read changes nothing on the page.
  `summaryOf(answer)` and `noteOf(line)` give the sentences above.
- `web/src/app/(shop)/(account)/account/orders/[number]/BuyAgain.tsx`: the button, its status region (there before anything happens, so a screen reader announces what comes), the list, and the link.
  While a press is worked on, the button is `aria-disabled` and busy, and a second press does nothing; it is not `disabled`, which would take the focus away from it, as "Place order" does (#133).
  Without JavaScript it is `aria-disabled`, and a line says that buying again needs JavaScript.
- `OrderDetail` shows it right under the section with the status and the payment sentence.
  The order's page stays a page built on the server; only the button is a client island.

## Edge cases

| Case | What happens |
|---|---|
| Another shopper's order number, or a number that no order has | 404 `order_not_found` with the same body, and no cart is asked or changed |
| Signed out | 401 `unauthenticated`; the page says "Please sign in to go on." |
| An admin who has not entered the code | 403 `totp_required`, as on every address of an account |
| The shopper's cart holds more of a line than the order | `ALREADY_IN_CART`; the cart keeps its quantity |
| The shopper's cart holds fewer | `PUT_IN`, raised to the order's quantity |
| The shopper has no cart yet | It is made, with the lines that go in |
| No line can go in | Nothing written, no cart made, "Nothing from this order could go into your cart." |
| Two presses at once, or one after another | The cart holds each line once at the order's quantity; the second answer says `ALREADY_IN_CART` for each |
| A guest cart of this browser waits to join the account's | It joins at the browser's next read of the cart, as #126 merges: both quantities added, at most 10 |
| A product renamed since the order | Named on the page as it was sold; the cart shows today's name |
| Today's price differs from the order's | The line goes in at today's price, and the cart's notice says the price went up or down from the order's |
| A version deleted from catalog | Cannot happen, because only a version that was never on sale can be deleted; it would count as `NOT_ON_SALE` |
| Catalog, inventory or the database does not answer | The usual failure, and the cart is as it was |

## What later tickets must do

- **#137, #141, #149, #151, #156:** their buttons and links join the order's page beside "Buy again", in the same row.
- **#167, deleting an account:** BUILT (2026-12-27). Nothing here keeps data of its own; the cart's lines go with the cart.
- **A wish for later:** "Buy again" on the list of orders, and from the email of a delivered order (out of the ticket's scope).

## What is cut

- Buying again from the list of orders, and from an email.
- Choosing which lines of the order to buy again: the cart's own buttons change or remove a line afterwards.
- Telling a changed price on the order's page: the cart tells it, line by line.
