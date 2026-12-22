# E12-03 The delivery fee

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/` and `web/src/app/admin/delivery-fee/`.**
Ticket: #132 (E12-03), part of epic #22.
Test plan: [../test/issue-132-delivery-fee-rules.md](../test/issue-132-delivery-fee-rules.md)

## Words used below

- **Quote:** the server's calculation of every amount of a checkout, from today's data (#131).
  It saves nothing, and it is the only place that works out the delivery fee.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **GST (Goods and Services Tax):** India's tax on sales, inside every price and every fee of the shop.
- **Threshold:** an order value from which delivery is free.
  Here it is called "free from".
- **Drip pricing:** showing a charge only at the last step, which India's rules against dark patterns forbid ([compliance](../../product/compliance.md), section 4).
- **Version:** a number of the rule that grows with each change, so an admin cannot undo, without noticing, what another one saved a moment before.
- **Audit entry:** a line in the history of changes that says who changed what, from what, to what (#104).
- **Row lock:** a mark that PostgreSQL puts on a row, so a second writer waits until the first one is done.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

## What was already decided before this document

- **The delivery fee is a rule of the shop that only the quote applies** (proposed in the skill `polluxkart-commerce`, section 13), and the fee is its own line before the shopper commits, never added at the end ([compliance](../../product/compliance.md), section 4).
- **The quote has the fee's line already, at zero, and the page shows "Free" for it** (#131).
  `Charge.of` taxes a fee like the goods: split across the lines on sale by their amounts, each share at its line's rate ([decisions.md](../../platform/decisions.md), "The GST engine", until a chartered accountant answers #130's question 4).
- **Shipping is manual at launch** (owner decision, 2026-09-13): the shop books couriers itself, so no courier says what a parcel costs.
- **Finished work is merged without the owner,** and only something very important is asked (owner decisions, 2026-12-19 and 2026-12-20).
  How much delivery costs is money, so the amounts are the owner's, and the rule is built so that nobody waits for them.

## Why

The first version worked the fee out twice ([legacy audit](../../legacy/audit-2026-09.md), section 3.4).
The browser charged ₹49 with free delivery above ₹500, and the server charged ₹50 with free delivery from exactly ₹500.
So the pay button could show another amount than the one charged.

Now the rule lives in one row of the database, the quote is the only code that applies it, and the website only shows what the quote says.

## The change

### The rule

One rule for all of India, with two parts:

- **The fee:** what an order pays for delivery, GST included.
  Zero means that delivery is free for every order.
- **Free from (may be empty):** an order whose goods come to this amount or more is delivered free.
  Empty means that every order pays the fee.

`DeliveryFeeRule.feeFor(goods)` in `order.internal` is the rule, and nothing else works out a fee:

| The goods | The fee |
|---|---|
| Nothing on sale, so nothing to deliver | 0 |
| Below "free from", or no "free from" | the fee |
| Exactly "free from", or more | 0 |

**The goods** are what the shopper pays for the lines on sale: GST included, after any discount of a coupon (#162), and without the fee itself.
Lines out of stock or short of stock count, as they count in the total, because the page shows that total.
It is `TaxedOrder.net()`, the sum that the engine already gives.

A new shop starts with a fee of zero and no "free from", so delivery stays "Free", as the checkout says today.

### Where it is kept

The first table of the order service, in its schema `orders`:

```sql
CREATE TABLE orders.delivery_fee_rule (
    id              boolean PRIMARY KEY DEFAULT true CONSTRAINT delivery_fee_rule_one_row CHECK (id),
    fee_paise       bigint  NOT NULL DEFAULT 0
                    CONSTRAINT delivery_fee_rule_fee_range CHECK (fee_paise BETWEEN 0 AND 1000000),
    free_from_paise bigint
                    CONSTRAINT delivery_fee_rule_free_from_range CHECK (free_from_paise BETWEEN 1 AND 100000000),
    version         bigint  NOT NULL DEFAULT 0
);
```

- **Exactly one row,** as the low-stock limit of #120 keeps its number: the migration adds it, and the running shop (`pk_app`) may read and change it, but neither add a second row nor delete the first.
- **The fee is at most ₹10,000, and "free from" is ₹0.01 to ₹10,00,000.**
  The limits catch a mistake of typing, such as rupees typed twice, and stand in the database as well as in the API.
- `Migrations.SCHEMAS` names `orders`, so Flyway runs the schema's files.

### How the quote reads it

`Quotes.quote` reads the rule with one query, before it asks the other services, and hands it to `Pricing.quote`, which works out the fee from the goods.

- **One query, one row:** the fee and "free from" always come from the same version of the rule.
  A quote can never take the fee of one version and the amount of another, also while an admin saves.
- **Nothing keeps the rule.** The next quote after a change uses the new rule, on every page.
- **The quote opens no transaction,** as before: reading its own table is no call to another service, so `ServiceCallGuard` has nothing to refuse.

The quote's `delivery` gains one field, `freeFromPaise`: the rule's "free from", but only when the rule charges a fee at all, and null otherwise.
So the page can say why delivery is free or what makes it free, without working anything out.

### What the shopper sees

At the checkout, under the delivery line of the sums:

| The rule | The delivery line | Under it |
|---|---|---|
| Free for every order | "Free" | nothing |
| ₹49 for every order | "₹49" | nothing |
| ₹49, free from ₹500, and the goods come to ₹300 | "₹49" | "Free delivery on orders of ₹500 or more." |
| ₹49, free from ₹500, and the goods come to ₹500 | "Free" | "Free delivery on orders of ₹500 or more." |

The total holds the fee, and "Inclusive of GST" holds the fee's GST, as the quote of #131 already does.
The cart's page and the drawer keep "Delivery is worked out at checkout.", which stays true.

### What admins do

`/admin/delivery-fee`, in the admin menu after "Delivery areas":

- **The rule in words,** such as "Orders below ₹500 pay ₹49 for delivery. Orders of ₹500 or more are delivered free."
- **A form:** "Delivery fee in rupees" (0 for free delivery), and "Free delivery from, in rupees (optional)" (empty for none).
- **Before a change is saved, the page asks,** as it does for a new price of a product on sale: "Change the delivery fee?", with the rule now and after saving in words, and "Every checkout shows it at once.".
  "Save it" saves, and "Go back", the shared dialog's other button, sends nothing.
  A save that changes nothing is sent without asking.
- After saving: "Saved." with the new rule in words.
  After 409 `concurrent_update`: the page says that somebody else saved first, and keeps what was typed.

The API:

| Address | Does | Answers |
|---|---|---|
| `GET /api/v1/admin/checkout/delivery-fee` | Reads the rule | `{feePaise, freeFromPaise, version}` |
| `PUT /api/v1/admin/checkout/delivery-fee?version=N` | Changes it, with `{feePaise, freeFromPaise}` | 204 |

- **Only admins who entered their code** may call them, because they begin with `/api/v1/admin/` (`WhoMayCallWhatTest` calls them as everybody).
- **The change holds the row** (`SELECT ... FOR UPDATE`) and compares its version with the one that the form showed.
  Another version answers 409 `concurrent_update`, and nothing changes.
- **Every change writes one audit entry,** `DELIVERY_FEE_CHANGED`, in the same transaction.
  It holds each part of the rule that changed, before and after: `DELIVERY_FEE_PAISE`, `FREE_DELIVERY_FROM_PAISE`, or both, as the entries of a courier do.
  A save that changes nothing leaves no trace: no new version and no entry.
- A fee below 0 or above ₹10,000, "free from" below 1 paisa or above ₹10 lakh, or no fee at all: 400 `validation_failed` with the field.
  A number with a point, or in quotes: 400 `malformed_body`, as everywhere in the API (#125).

### A rule that changes while shoppers check out

- **A quote is never stored,** so a change counts from the next quote on.
  A page that is open shows its last quote until it asks again: after another choice of address or payment, or a change of the cart.
- **No order can be placed before #133.**
  #133 works out a fresh quote when the shopper orders and compares its total with the one that the page showed.
  Another total answers 409 `price_changed` with the new quote, so nobody pays a fee that they did not see.
  That part is #133's to build and test; this ticket tests that a change of the rule changes the next quote, and only the next one.
- **Two admins at once** with the same version: one saves, and the other gets 409.

### The GST of the fee

Unchanged: `Charge.of` taxes the fee like the goods it comes with, until the chartered accountant answers #130's question 4.
The invoice (#156) prints the fee as the order stores it (#133).

## Edge cases

- **An empty cart, or only lines not on sale:** no goods, so no fee, and no `Charge` without a line to tax it like (`Charge.of` refuses that).
- **A coupon that makes the goods free** (#162): the goods are zero, so the fee is zero too. #162 may decide otherwise.
- **Exactly "free from":** free. One paisa less pays the fee.
- **A fee of zero with a "free from":** free for everybody, and the quote says no "free from", because nothing is free from it.
  Admins can keep the amount for later, such as after a festival with free delivery.
- **"Free from" below the fee,** such as ₹49 free from ₹10: allowed, it is still one clear rule.
- **An order to an area that is not delivered to, or with a pincode that the directory does not know:** the fee is the same everywhere, so it is quoted, and the order is stopped by its problem as before.

## Questions on the ticket, and how they were settled

The ticket asked the owner seven questions.

**Asked again on #132, because they are about money** (2026-12-22): whether delivery costs anything at launch, whether one amount holds for all of India, and the amounts.
Nobody waits for the answers: they go into `/admin/delivery-fee`, not into code, and until then delivery stays free.

**Settled as delegated choices** ([decisions.md](../../platform/decisions.md), "The delivery fee (2026-12-22)"):

1. **Admins change the rule in admin,** with a version and an audit entry for each change, rather than through a release of code.
2. **"At or above":** an order of exactly the amount is delivered free, which is what "free delivery on orders of ₹500 or more" says.
3. **After a coupon:** the amount is compared with what the shopper pays for the goods after a discount.
   So a coupon never makes the shop pay for delivery on an order worth less to it than the amount.
4. **A new total after a change is confirmed again:** #133 answers 409 `price_changed` with the new quote, as the [order service](../../services/order/README.md) promises.
5. **The GST of the fee** is the question that #130 asked the owner and the chartered accountant already (question 4).
6. **One amount for all of India** until the owner says otherwise.
   A fee for each delivery area would be one more column of each area of #327, which the delivery estimate hands to the quote.
   A fee by weight needs the weight of every version, which is optional in the catalog today.

## What later tickets must do

- **#133, placing the order:** work out a fresh quote with the rule of that moment, compare its total with `expectedTotalPaise`, and answer 409 `price_changed` with the new quote when they differ.
  Store the fee's amount, taxable value and taxes on the order as the quote has them, so the invoice prints what the shopper paid.
  Test it with a change of the rule between the quote and the order.
- **#134, cash on delivery:** a fee for cash, if the owner wants one, is a second `Charge` beside this one, never a part of it.
- **#156, the invoice:** print the delivery fee as its own line with its taxes, from the order.
- **#162, coupons:** nothing to change: the rule already takes the goods after the discount.
  Decide whether an order that a coupon makes free still pays for delivery.
- **#170, the legal pages:** the page about delivery says the rule in the words of `/admin/delivery-fee`, read from the API through a public address that it adds.
- **#181, the runbooks, and the launch (#185, #186):** an admin sets the owner's amounts in `/admin/delivery-fee` on the production shop before it opens, because every new database starts with free delivery.

## What is cut

- **A fee by area, by weight, or by courier.** One amount for all of India until the owner asks for more.
- **The rule in the cart.** The cart says that delivery is worked out at checkout, which is true and needs no second place for the rule.
- **"Add ₹... for free delivery".** It would nudge shoppers to buy more, and needs no rule of its own: the sentence under the delivery line says the amount.
- **The fee for cash on delivery** (#134).
- **A public address for the rule,** which #170 adds with the page that needs it.

## Open questions for the owner

On #132 (2026-12-22): whether delivery costs anything at launch, one amount for all of India or more, and the fee and the amount from which delivery is free.
