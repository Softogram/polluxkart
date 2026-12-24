# E12-02 Checkout quote and checkout page

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/` and `web/src/app/(shop)/(store)/checkout/`.**
Ticket: #131 (E12-02), part of epic #22.
Test plan: [../test/issue-131-checkout-quote-and-page.md](../test/issue-131-checkout-quote-and-page.md)

## Words used below

- **Quote:** the server's calculation of every amount of a checkout, from today's data: each line's price and tax, the delivery fee, the total, and what stops the order.
  It saves nothing.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **GST (Goods and Services Tax):** India's tax on sales.
  Inside the shop's own state it is CGST (the central half) and SGST (the state half), and to another state it is one IGST (integrated GST).
- **Place of supply:** the state that a sale is taxed in.
  For goods that the shop delivers, the state where the parcel goes.
- **Taxable value:** the value of the goods without GST.
- **HSN code:** the government's number for a kind of product, which a GST invoice prints.
- **Pincode:** India's six-digit postal code.
- **Directory:** the India Post list of pincodes with their districts and states, which admins bring into the shop (#122).
- **Delivery area:** a part of India for which admins say how many days delivery takes, that it is not delivered, or that it is not decided yet, and whether cash on delivery is offered (#327).
- **COD (cash on delivery):** the shopper pays the courier in cash when the parcel comes.
- **Contract:** the Java interface and records that one service offers the others, in its `api` package.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending another id.
- **CSRF (cross-site request forgery):** another website making a shopper's browser send a change to the shop.
  Every change from the browser repeats a token that other websites cannot read.
- **URL state:** a choice kept in the address of the page, such as `?address=...`, so a reload or a shared link keeps it.
- **Lint rule:** a check that reads the code without running it and refuses a pattern.

## What was already decided before this document

- **The quote is the one source of every amount, and the website only shows it** (proposed, 2026-09-13, [order service](../../services/order/README.md), "One source of totals").
- **Every amount comes from the tax engine** (#130), which is pure and private to the order service.
  Its rules are delegated choices until the owner and a chartered accountant confirm ([decisions.md](../../platform/decisions.md), "The GST engine (2026-12-21)").
- **The shop is registered in Uttar Pradesh**, so delivery inside Uttar Pradesh is CGST and SGST, and elsewhere IGST (owner decision, 2026-09-17).
- **A cart's remembered price is only for its notice,** and money always comes from today's price (#127).
- **The state of a saved address is checked against the directory,** because the tax depends on it (#99, #122).
- **Admins switch cash on delivery on area by area** (owner decision, 2026-12-21, "Delivery areas", #327).
  Whether one order may be paid in cash (its total, the shopper's open orders) is #134's.
- **Finished work is merged without the owner** once `make ci` passes, and smaller questions are settled as delegated choices (owner decisions, 2026-12-19 and 2026-12-20).
  The ticket's line that nothing is built before the owner applies a label is replaced by those decisions.

## Why

The first version worked out tax and delivery in three places, the cart page, the checkout page and the server, each in its own way, and its checkout offered made-up addresses ([legacy audit](../../legacy/audit-2026-09.md), sections 3.4 and 4).
Two pages that disagree by one paisa show two different totals, and a GST invoice must add up line by line.

So the server works out every amount once, from today's prices and the tax engine, and the page shows it as it came.
The order (#133) places exactly what a fresh quote says, and the invoice prints what the order stored.

## The change

### The address and what it asks

`POST /api/v1/checkout/quote`, for a signed-in shopper only, with the CSRF token like every change from the browser.
It is a `POST` because its question has a body, and it changes nothing.

```json
{ "addressId": "0b6f...", "paymentMethod": "ONLINE" }
```

- `addressId` is an id of the shopper's own address book.
  The address is never sent as text, so the browser cannot invent one.
- `paymentMethod` is `ONLINE` or `CASH_ON_DELIVERY`.
- The cart is not in the question: it is the account's own, read by the cart service.
- Both are required, or the answer is 400 `validation_failed`, and an unknown method or an id that is no id is 400 `malformed_body`.

### What it answers

Every amount is a whole number of paise, in a field that ends in `Paise`.

| Part | Fields |
|---|---|
| Each line, newest first as in the cart | the version and its product (`sku`, `slug`, `name`, `brand`, `choices`, `options`, `picture`), `quantity`, `stock`, and for a version on sale `unitPricePaise`, `mrpPaise`, `amountPaise`, `discountPaise`, `taxablePaise`, `gstRateBps`, `hsnCode`, `cgstPaise`, `sgstPaise`, `igstPaise` |
| `delivery` | `feePaise` with its `taxablePaise`, `cgstPaise`, `sgstPaise`, `igstPaise`; the `outcome` of the delivery estimate, the `district`, the `state`, `fewestDays` and `mostDays` |
| The order | `units`, `goodsPaise`, `discountPaise`, `totalPaise`, `taxablePaise`, `cgstPaise`, `sgstPaise`, `igstPaise`, `placeOfSupply`, `supply` (`WITHIN_STATE` or `BETWEEN_STATES`) |
| The choice | `paymentMethod` as asked, and `cashOnDelivery`: whether the delivery area offers cash |
| `problems` | what stops the order, in a fixed order; empty when it can be placed |

- **The total is the lines' amounts less the discount, plus the fee.**
  The order's taxable value, CGST, SGST and IGST are the lines' plus the fee's, so taxable value plus tax is the total, to the paisa.
- **A line that is not on sale has no price and counts in no sum,** and its amount fields are null.
  Lines that are out of stock or short of stock keep their price and count, as the cart's subtotal does.
- **The discount is zero** until coupons exist (#162).
  The engine already splits one across the lines.
- **The answer is never kept**: `Cache-Control` says `no-store`, as for every answer that does not say otherwise.

### What stops an order

The quote is always answered, also when the order cannot be placed, so the page can say why.
`problems` lists, in this order:

| Problem | When |
|---|---|
| `EMPTY_CART` | No line at all |
| `LINES_TO_CHANGE` | A line is not on sale, out of stock, or there are fewer units than its quantity |
| `UNKNOWN_PINCODE` | The directory does not know the address's pincode |
| `STATE_DOES_NOT_FIT` | The directory puts the pincode in another state than the address says |
| `NOT_DELIVERED` | The delivery area of the pincode is not delivered to, or not decided yet |
| `CASH_NOT_OFFERED` | Cash on delivery was chosen, and the area does not offer it |

Placing the order (#133) refuses unless the list is empty.

### The place of supply

The directory's state of the pincode, when the directory knows the pincode, and otherwise the state that the address says.
The tax follows where the parcel goes, and the directory knows that better than what somebody typed.
When the two differ, the quote is taxed by the directory and also says `STATE_DOES_NOT_FIT`, so the shopper corrects the address before ordering.
The shop's state comes from the shop's tax settings, through `InvoiceApi` ([#154](issue-154-store-tax-settings.md), 2026-12-25). Before, it was a constant.

### Stock

The quote asks inventory how many units of each version on sale can be bought now, and says only `IN_STOCK`, `SHORT_OF_STOCK`, `OUT_OF_STOCK` or `NOT_ON_SALE`, never a number, as the cart does (#127).
Nothing is reserved: that is the order's step (#133, #123).

### The delivery fee

Its line exists, with the fee at zero, because the rule of the fee is #132's.
`Quotes.DELIVERY_FEE` is the one place that #132 replaces.
A fee is taxed like the goods it comes with: split across the lines on sale by their amounts, and each share at its line's rate (`Charge.of`, the recommendation of #130's question 4).
`Charge` refuses a fee without any line on sale, because there would be nothing to tax it like.

### How the service asks the others

`Quotes.quote` makes at most five calls, whatever the number of lines, and opens no transaction, because `ServiceCallGuard` refuses a call to another service inside one:

1. `ShoppersApi.addressOf(shopper, id)`: the address, or nothing when it is missing or somebody else's.
2. `CartApi.linesOf(shopper)`: the account's lines, newest first, without prices. **New contract.**
3. `CatalogApi.versions(skus)`: today's prices, now also each product's `hsnCode` and `gstRateBps`. **Two fields added** to `CatalogVersion`, null only for a version not on sale.
4. `InventoryApi.available(skus)`: only for the versions on sale, and not asked when there is none.
5. `InventoryApi.deliveryEstimate(pincode)`: the district, the state, the days and cash on delivery.

Since #154, one more: `InvoiceApi.taxDetails()`, for the shop's state.

A cart holds at most 50 lines, and catalog and inventory answer for up to 100 at once, so one call each is always enough.
The rules live in `Pricing.quote`, which reads nothing and is tested with plain numbers, and every amount comes from `TaxEngine`.
`TaxEngineStaysPureTest` also refuses a fraction or a clock in `Pricing`, `Quote` and `Charge`.

### Errors

| Status and code | When |
|---|---|
| 401 `unauthenticated` | No session |
| 404 `delivery_address_not_found` | The address is somebody else's, or does not exist: the same answer, byte for byte, but the request id |
| 400 `validation_failed` | A field is missing |
| 400 `malformed_body` | An unknown payment method, or an id that is no id |
| 503 or 500 | Inventory or catalog does not answer: the quote fails, and the page offers to try again |

The code is the order service's own, because every code names one service (`ErrorCodesTest`) and identity already has `address_not_found`.

### The checkout page

`/checkout`, built for every visit, never kept, and `noindex` for search engines like every page of one visitor.

- **The server reads the address book** with the visitor's cookie, in one request.
  A stranger goes to sign in and comes back to `/checkout` (`PageFailed`).
- **The browser asks for the cart first, then for the quote.**
  The cart's answer merges a cart of before sign-in (#126), so the quote sees it.
  The header asks for the cart on every page too, and the merge happens only once, so two answers of the same cart lead to one quote.
- **The quote is asked again** after every choice of address or payment, and after every change of the cart's lines in the drawer.
  An answer to an older question is dropped, and the last quote stays on the page while the next one is on its way.
- **The choices stand in the address of the page:** `?address=<id>` and `&pay=cash`.
  They change with `history.replaceState`, so the server does not read the address book again for a choice.
  An id that is not in the book, such as one deleted in another tab, gives way to the default address, the first.

What the page shows, in this order:

1. **Deliver to:** the saved addresses as radio buttons, the default one first, and "Add a new address".
2. **How you pay:** "Pay online", and "Cash on Delivery" only where the quote says the area offers it, or while it is chosen, so that a choice never vanishes unseen.
3. **What you order:** each line with its picture, name, quantity, price of one and amount, what stops it, and "Change your cart".
4. **What it costs:** the items, a discount when there is one, delivery ("Free" for zero), the total, "Inclusive of GST: CGST ... and SGST ..." or "Inclusive of GST: IGST ...", the days of delivery in the words of the page of a product, "You pay ... in cash when the parcel comes" for cash, and "Before you can order" with every problem in words and the way to put it right.

There is no button to place the order: it comes with #133.

**The four states:** boxes while the cart and the quote are on their way; "Your cart is empty" (no quote is asked); "Where shall we deliver?" for a book without an address, which leads to a new one; and "That did not work" with the reason, the reference and "Try again", for the cart and for the quote apart.

**A new or corrected address from the checkout:** `/account/addresses/new?for=checkout` and `/account/addresses/<id>?for=checkout` are the address book's own pages, and after saving they lead to `/checkout?address=<id>`.
One form for addresses, so a rule of an address stays in one place.

**The way to the checkout:** "Go to checkout" on the page of the cart and in the drawer, above "View cart".

### No sums in the website

A new lint rule refuses `+`, `-`, `*`, `/`, `%` and `**`, and their assignments and `++`, on any name that ends in `Paise` or `paise`, everywhere in `web/src/` but `src/lib/format.ts`.
A comparison such as `feePaise === 0` is allowed, because it works nothing out.
No code of the website broke the rule when it was added.

## Edge cases

- **A version in the cart that catalog no longer knows** is left out, as the cart leaves it out.
  Only a version never on sale can be deleted, and no cart takes one.
- **A line that is not on sale between lines on sale** keeps its place, and the lines after it keep their own taxes: the engine taxes the lines on sale together, and they are put back in order.
- **The cart changes in another tab** after the page loaded: the quote of the next choice, or the next answer of the drawer, shows it.
  An empty cart then shows "Your cart is empty".
- **The address is deleted in another tab:** the quote answers 404, and the page says "This address is not in your address book any more" with "Try again"; another address can be chosen.
- **The area's days or cash change while the page is open:** the next quote shows them.
- **Cash on delivery was chosen, then an address without it:** the radio stays, checked, and the problem says to pay online.
- **A saved address whose pincode the directory does not know:** taxed by the address's state, and "Correct the address".

## Questions on the ticket, and how they were settled

The ticket asked the owner seven questions.
None of them is about money owed, the law or the owner's accounts beyond what earlier answers settled, so each is a delegated choice ([decisions.md](../../platform/decisions.md), "The checkout quote and the checkout page (2026-12-22)"), and the answers are on #131.

1. **Signed in to check out:** yes, as the launch scope says.
   Checkout without an account is #198.
2. **What the page shows, and in which order:** the address, the payment, the lines, then the price breakdown with the days of delivery, as above.
   The look follows the fixed theme, with nothing new.
3. **A new address during checkout:** yes, through the address book's own form, which leads back.
4. **Payment methods at launch:** online, and cash on delivery where admins offer it.
   The owner's answer of 2026-12-21 settled where; #134 settles which orders.
5. **A delivery date range:** the days of the area, "in 2 to 4 days", never a date, as on the page of a product (#122), because a date needs the shop's holidays and a cut-off time that nobody has given.
6. **A version out of stock at checkout:** checkout stops, and the line says so, until the shopper changes the cart.
   Quoting only what is in stock would charge for an order other than the one in the cart.
7. **Wording under the total:** "Inclusive of GST:" with CGST and SGST, or IGST, which says more than "Inclusive of all taxes" and is what the invoice prints.

## What later tickets must do

- **#132, the delivery fee:** replace `Quotes.DELIVERY_FEE` with the rule, which may depend on the quote's goods and the delivery estimate.
  The fee is taxed by `Charge.of` already, and the page shows it in place of "Free" with nothing to change.
- **#133, placing the order:** call `Quotes.quote` again on the server, refuse unless `problems` is empty, compare `totalPaise` with the `expectedTotalPaise` the page sends, and store each line's numbers as the quote has them: price, MRP, quantity, HSN code, rate, taxable value and the three taxes, the address, the place of supply and the shop's state.
  Add the button to the page, with an `Idempotency-Key` for each attempt.
- **#134, cash on delivery:** add its limits as more problems of the quote, and its fee, if any, as a second `Charge`.
- **#154, store settings (built 2026-12-25):** take the shop's state from the settings in place of the constant.
- **#162, coupons:** pass the discount to `TaxEngine.order` in `Pricing.quote`; the page shows it already.
- **#138, the payment with Razorpay:** the payment window on this page, and Razorpay's script and frame in its content security policy, only on `/checkout`.
- **#170, the legal pages:** link the policies of returns, refunds, cancellation, delivery and payment from the checkout, together with their pages.

## What is cut

- **Placing the order,** its button and its idempotency key (#133).
- **The rule of the delivery fee** (#132), and the limits and fee of cash on delivery (#134).
- **Links to the policies,** which join with their pages (#170): a link to a page that does not exist yet would lead to "not found".
- **A choice of the delivery date or a faster delivery.**
- **Checkout without an account** (#198).

## Open questions for the owner

None new.
The rules of GST that this uses wait for the owner's and a chartered accountant's answers on #130.
