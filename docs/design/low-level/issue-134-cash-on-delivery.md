# E12-05 Cash on delivery at checkout: its limits, its fee, and its refusal at placement

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/`, `web/src/app/(shop)/(store)/checkout/` and `web/src/app/admin/cash-on-delivery/`.**
Ticket: #134 (E12-05), part of epic #22.
Test plan: [../test/issue-134-cash-on-delivery.md](../test/issue-134-cash-on-delivery.md)

## Words used below

- **Cash on delivery (COD):** the shopper pays the courier in cash when the parcel comes.
  The shop sends the parcel before it has any money.
- **Open cash order:** an order paid in cash whose parcel is still on its way to the shopper: `CONFIRMED`, `PACKED` or `SHIPPED`.
- **Quote:** the server's calculation of every amount of a checkout from today's data (#131).
  It saves nothing, and it lists what stops the order as `problems`.
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **Row lock:** a mark that PostgreSQL puts on a row, so that a second transaction that wants the same row waits until the first one ends.
- **Trigger:** a small program inside the database that runs by itself when a row is written, and can refuse the write.
- **Race:** two requests at the same moment, each of which reads what the other has not written yet.
- **Transaction:** a group of database changes that are saved all together or not at all.
- **Audit entry:** a line in the history of admin changes (#104), with who changed what and what it was before.

## What was already decided before this document

- **Cash on delivery is offered where admins switch it on, area by area** (owner decision, 2026-12-21, [decisions.md](../../platform/decisions.md), "Delivery areas and cash on delivery are set in admin").
  #327 built the switch, and the quote of #131 offers cash only there (`CASH_NOT_OFFERED`).
- **"Cash on delivery and areas should be configurable from admin"** (the same decision, in the owner's words).
- **A cash order is saved as `CONFIRMED` with `COD_PENDING`, and its reservation is committed by the order service's own listener of `OrderPlaced`** (#133).
  A failure between the save and the commit leaves an active reservation that the listener tries again for about two hours, and the sweeper is the last net (#124, #133).
- **Every account has a confirmed email address** (#91): registration needs the link in the email, and Google sign-in refuses an address that Google has not confirmed.
- **Placing an order works out a fresh quote,** refuses unless it can be placed, and refuses a total that the shopper did not see (#133).
- **Each rule of the checkout that admins set is one row, read anew for every quote,** with a version and an audit entry for every change (#132, the delivery fee).

## Why

Cash on delivery is how many shoppers in India prefer to pay, and it is also the way to lose money without being paid.
A shopper who refuses the parcel costs the courier both ways and keeps the stock out of the shop for a week or two.
Somebody who places ten cash orders as a joke costs ten of those.

The first version offered cash on every order, with no limit at all.
So the relaunched shop limits how much one order may cost in cash, and how many cash orders one shopper may have on their way at once.
It may also charge a fee for paying in cash, shown before the shopper chooses.

There is a second reason for a highest value: India's income tax law forbids taking ₹2 lakh or more in cash for one transaction, or from one person in one day (section 269ST of the Income-tax Act, 1961).
The shop must never ask a courier to collect that much from one shopper.

## The change

### The rule

One rule for the whole shop, which admins set:

| Part | Meaning | A new shop starts with | Admins may set |
|---|---|---|---|
| Highest total in cash | The most that one order may cost when it is paid in cash, every fee included | ₹50,000 | ₹1 to ₹1,99,999.99 |
| Open cash orders at most | How many orders paid in cash one shopper may have on their way at once, the new one included | 2 | 1 to 10 |
| Fee for cash | What paying in cash adds to an order, GST included | ₹0 | ₹0 to ₹1,000 |

And one rule across the parts: **the open orders at most times the highest total stays below ₹2 lakh.**
So the cash that one shopper can owe the shop at once never reaches what the law forbids, also when two parcels come on one day.
With ₹50,000 and 2, that is ₹1 lakh.

These values are the recommended answers to the owner's questions, asked on #134 on 2026-12-22.
Nobody waits for the answers: admins type others into `/admin/cash-on-delivery`.

**Cash is allowed for an order exactly when every rule holds:**

1. The delivery area of the address offers cash (#327).
2. The total with the fee for cash is at most the highest total.
   An order of exactly ₹50,000 may be paid in cash, one paisa more may not.
3. The shopper has fewer open cash orders than the most.
   With 2 at most, a shopper with 2 parcels to pay in cash on their way waits until one is delivered, or pays online.

When the area does not offer cash, the limits are not looked at: no change of the cart could help.

**What counts as open** is one function of the database, `orders.open_cash_orders(user)`: orders of the shopper paid in cash whose status is `CONFIRMED`, `PACKED` or `SHIPPED`.
A delivered, cancelled, returned or refused parcel (`DELIVERED`, `CANCELLED`, `RETURN_REQUESTED`, `RETURNED`, `RTO`) owes the courier nothing any more.
An order paid in cash is never `PENDING_PAYMENT`.
The quote and the trigger of placement both ask that one function, so the two can never count differently.

### Where it is kept

`orders.cash_rule`, one row like `orders.delivery_fee_rule` (#132): `most_total_paise`, `open_orders_most`, `fee_paise` and `version`.
The database checks every range of the table above, and the rule across the parts (`cash_rule_below_the_law`), so a mistake in the code cannot save a rule that the law forbids.
`pk_app` may read and change the row, never add a second one or take it away.

### How the quote applies it

`Quotes` reads the rule and the shopper's open cash orders with one query, and `Pricing.quote`, which stays pure, decides.

The answer of `POST /api/v1/checkout/quote` has a part `cash` in place of the boolean `cashOnDelivery` of #131:

```json
"cash": { "refusals": ["CASH_ABOVE_LIMIT"], "feePaise": 0, "mostTotalPaise": 5000000, "openOrdersMost": 2, "openOrders": 0 }
```

- `refusals` names each rule of cash that does not hold for this order, in a fixed order, also when the shopper chose to pay online.
  Empty when the order may be paid in cash.
  So the page can say why before the shopper chooses.
- `feePaise` is the fee for paying in cash, told before the shopper chooses, as the commerce rules ask.
- `mostTotalPaise` and `openOrdersMost` are the rule, so that the page can name the limit in its sentence.
- `openOrders` is how many open cash orders the shopper has now, so that the sentence says it truly.
  It is above the most only after an admin lowered the most.

When the shopper chose cash, each refusal is also a problem of the quote, which stops the order:

| Problem | When |
|---|---|
| `CASH_NOT_OFFERED` | The area of the address does not offer cash (since #131) |
| `CASH_ABOVE_LIMIT` | The total with the fee for cash is above the highest total |
| `CASH_ORDERS_AT_LIMIT` | The shopper has as many open cash orders as the most, or more |

They come last in the list, after the problems of #131.

**The fee is its own line.**
The quote has a second `Charge`, `cashFee`, beside the delivery fee: the fee when the shopper chose cash, and zero for online payment.
The total holds it, and so do the taxable value and the GST.
A cart with nothing on sale pays no fee for cash, as it pays no delivery fee.

### Placement

`POST /api/v1/orders` refuses with **409 `cod_not_available`** whenever the shopper chose cash and a rule of cash does not hold.
That is the case also when the browser skipped the quote, because placement works out its own fresh quote first (#133, step 3).
When the fresh quote lists a problem of cash, `cod_not_available` wins over `order_not_ready`, because it names the one change that the page itself offers: paying online.
Like `order_not_ready`, it names no reason: the page asks for a fresh quote, which says why.

The order keeps its fee for cash, with its taxable value and GST, in five new columns of `orders.orders` (`cash_fee_paise` and its parts).
The database checks that the total is the goods less the discount, with the delivery fee and the fee for cash, and that only an order paid in cash has a fee for cash.

### Shoppers who place at once

Step 3 of placement counts the open cash orders without a lock.
Two attempts of one shopper that run together both see one open order of two, and both pass.
So the count that decides comes later, when the order is saved, in the database itself.

A trigger runs after each new order paid in cash (`orders_within_cash_limit`):

1. It holds the shopper's row of `orders.cash_shoppers`, adding it first when it is the shopper's first cash order.
   A second order of the same shopper waits here until the first one's transaction ends.
2. It counts the shopper's open cash orders with `orders.open_cash_orders`, the new one included, now that every earlier order is either saved or gone.
3. More than the most refuses the order.

The trigger belongs to the owner of the schema (`SECURITY DEFINER`), so `pk_app` has no right at all on `orders.cash_shoppers`.
`OrderBook.save` turns the refusal into `cod_not_available`.
Nothing else changes in #133's steps: the save fails, the stop of the run wins, and the reservation is released, so the refused order holds no stock.

The trigger counts against the most at the moment of the save, also when an admin changed it since the quote.
The highest total is compared in the quote only, like the delivery fee, so a change of it counts from the next quote.

### What the shopper sees

**How you pay**, on the checkout page:

- "Cash on Delivery" stands where the area offers it, or while it is chosen, as since #131.
- A fee for cash shows in its hint: "Pay the courier when the parcel comes. ₹49 more for paying in cash."
- Where the area offers cash and a limit stops this order, a sentence under the choices says why, in place of the choice:
  - "Cash on Delivery is for orders up to ₹50,000. Please pay online."
  - "You have 2 orders on their way that you pay in cash, which is the most at once. Please pay online, or order again once one has come."
  - Above the most, after an admin lowered it: "You have 3 orders on their way that you pay in cash, and the most at once is 2." with the same ending.
  - With one: "You have 1 order on its way that you pay in cash, which is the most at once."

**What it costs** shows "Cash on Delivery fee" as its own line, when cash is chosen and the fee is more than zero.

**Before you can order** gives each problem of cash its sentence:

| Problem | Sentence |
|---|---|
| `CASH_NOT_OFFERED` | "Cash on Delivery is not offered at this address. Please choose to pay online." (since #131) |
| `CASH_ABOVE_LIMIT` | "Cash on Delivery is for orders up to ₹50,000. Please choose to pay online." |
| `CASH_ORDERS_AT_LIMIT` | "You have 2 orders on their way that you pay in cash, which is the most at once. Please choose to pay online.", worded as above for one order or above the most |

**After "Place order"**, a refusal `cod_not_available` says "Cash on Delivery is not possible for this order any more. Please choose to pay online." beside the button, and the page asks for a fresh quote, which shows the reason.

### What admins do

`/admin/cash-on-delivery`, in the admin menu after "Delivery fee", shows the rule in words and a form with its three parts.
Like the delivery fee, the form asks before it saves, because every checkout shows a change at once, and it sends the version that it showed.

- `GET /api/v1/admin/checkout/cash-on-delivery` reads the rule with its version.
- `PUT /api/v1/admin/checkout/cash-on-delivery?version=N` changes it: 204, 409 `concurrent_update` when somebody saved since, 400 `validation_failed` for a part out of its range, and 400 `cash_limits_too_high` when the open orders times the highest total reach ₹2 lakh.
- A change writes one audit entry, `CASH_ON_DELIVERY_RULE_CHANGED`, with each part that changed; a save that changes nothing leaves no trace.

The page says that switching cash on and off is done area by area, on the page of delivery areas, with a link there.

### The GST of the fee

The fee for cash is taxed like the goods, as the delivery fee is: split across the lines by their amounts, each share at its line's rate (`Charge.of`).
That is the recommendation of #130's question 4, which names delivery charges and fees for cash on delivery together, until the chartered accountant answers.

## Edge cases

- **A total of exactly the highest total** may be paid in cash; one paisa more may not.
- **The fee takes the total above the highest:** goods of ₹49,990 with a fee of ₹49 cannot be paid in cash, because the courier collects ₹50,039.
- **An admin lowers the most of open orders while a shopper places an order:** the trigger counts against the new most, and the shopper reads `cod_not_available`.
- **An admin lowers the highest total after the quote:** the order is placed at the old one, as a changed delivery fee counts from the next quote.
- **A shopper above the most after an admin lowered it** (3 open orders and a most of 2): `CASH_ORDERS_AT_LIMIT`, as at the most, and the sentence names both numbers.
- **Ten placements of one shopper at once:** exactly as many as the most are saved, and the others hold no stock.
  They are refused with `cod_not_available`, or with `order_not_ready` when the first saved order emptied the cart before their quote.
- **Two shoppers at once:** each waits only for their own row, so neither waits for the other.
- **A parcel delivered, cancelled or refused:** the shopper may place another cash order at once.
- **A repeat of an attempt that placed a cash order:** answers with the order, also when the shopper is at the most now, because a repeat is answered before the quote (#133).
- **The area stops offering cash after a cash order was placed:** the order stays as it is.

## Questions on the ticket, and how they were settled

The ticket asked the owner nine questions.

1. **Cash on delivery at launch?** Answered by the owner on 2026-12-21: yes, where admins switch it on, area by area.
2. **The highest order value:** money, so asked on #134 on 2026-12-22. Built: ₹50,000, which admins change.
3. **The most open cash orders of one shopper:** money, so asked. Built: 2.
4. **A verified email first?** Settled by #91: every account has a confirmed address, so there is nothing more to check. Delegated.
5. **A fee for cash?** Money, so asked. Built: none, with the line ready for one that admins type in.
6. **Which areas?** Answered by the owner on 2026-12-21 (#327).
7. **Products never sold for cash?** No rule by product: the highest total keeps expensive phones online. Delegated.
8. **The words for each reason:** as above. Delegated.
9. **Shoppers whose cash parcels keep coming back:** nothing at launch. The shop learns of a refused parcel only with E14-07, which records it; the most of open orders already limits the harm. Delegated, and a wish for E14-07.

Settled while building it, also delegated:

10. **The fee counts in the highest total,** because the courier collects it.
11. **The most of open orders is checked in the database when the order is saved,** under a lock of the shopper, so orders placed at once cannot pass it.
12. **The open orders at most times the highest total stays below ₹2 lakh,** checked by the API and by the database.
13. **`cod_not_available` wins over `order_not_ready`** when a fresh quote lists both kinds of problem.
14. **A limit that stops cash is said before the shopper chooses,** in place of the choice, where the area offers cash.
15. **The quote tells the shopper's own number of open cash orders,** so that the sentence stays true for a shopper above the most.
16. **The website checks no limit itself.**
    It works out no amount (a rule of `web/`), so the admin's form shows the API's refusal `cash_limits_too_high` after the question.

## What later tickets must do

- **#135, the confirmation:** the page and the email show the fee for cash as its own line, when there is one (`cash_fee_paise`).
- **#136, the history of orders:** the same.
- **E14-05, cash collected:** no change; a delivered order is no longer open.
- **E14-07, parcels that come back:** an `RTO` frees a place among the open orders. Decide with the owner whether refused parcels limit a shopper's cash later.
- **#155 and #156, invoices:** print the fee for cash as a line of its own, with its GST, from the order's columns.
- **#162, coupons:** the highest total is compared with the total after the discount; nothing to change.
- **The chartered accountant's answer to #130's question 4** changes `Charge.of` for both fees at once.
- **The delivery check of a product page** says "Cash on Delivery is available." where the area offers it (#327), and names no highest total.
  A later ticket of that page may name it, so that a shopper looking at a phone above it knows before the checkout.

## What is cut

- **Recording the cash that the courier collected** (E14-05).
- **Parcels returned undelivered** (E14-07), and any rule about shoppers whose parcels come back.
- **Checkout without an account** (E20-09) and phone verification (E20-01).
- **The page of the cash on delivery policy** (E17-01).
- **A fee in per cent of the order,** or a fee that differs by area: one amount, until the owner asks for more.

## Open questions for the owner

Asked on #134 on 2026-12-22, and nobody waits:

1. The highest order value paid in cash (recommended: ₹50,000).
2. How many open cash orders one shopper may have at once (recommended: 2).
3. A fee for paying in cash (recommended: none at launch).

Also worth a word with the chartered accountant: whether the rule of ₹2 lakh in cash reads the same under the new Income-tax Act, 2025.
