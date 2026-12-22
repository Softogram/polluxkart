# Test plan: E12-05 Cash on delivery at checkout

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed in the full check of #134.**
Ticket: #134 (E12-05).
Design: [../low-level/issue-134-cash-on-delivery.md](../low-level/issue-134-cash-on-delivery.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Boundary table:** one test that runs the same rule for many values side by side, here exactly at a limit, one below and one above.
- **Round:** one go of a race test with fresh data; a race is run over several rounds, because one round can pass by luck.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly.
The rule of cash is one row that every test of the shop shares, so each test that changes it puts it back as a new shop has it (₹50,000, 2, no fee), also when it fails.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/order/src/test/java/com/polluxkart/order/internal/CashRuleTest.java`, `PricingTest.java`, `TaxEngineStaysPureTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/CashOnDeliveryTest.java`, `CashRuleAdminTest.java`, `CashOrdersAtOnceTest.java`, `order/internal/CashOrderRulesTest.java`, `CheckoutQuoteTest.java`, `DeliveryFeeTest.java`, `PlaceOrderTest.java`, `PlacementFailuresTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/cash-on-delivery/`, `web/src/lib/cash-on-delivery.test.ts`, `web/src/lib/checkout.test.ts`, the checkout's `Checkout.test.tsx`, the history's `words.test.ts`, the admin menu's `page.test.tsx`, and the pages built on the server in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/cash-on-delivery.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The rule (`CashRuleTest`)

| Id | Case | Expected |
|---|---|---|
| R1 | The edges of each part: a highest total of 100 and of 19999999 paise, 1 and 10 open orders, a fee of 0 and of 100000 | Made |
| R2 | One beyond each edge: 99 and 20000000, 0 and 11 orders, -1 and 100001 | Refused, naming the part (a fee of -1 is no money at all) |
| R3 | The rule of ₹2 lakh: 9999999 times 2, 10000000 times 2, 1999999 times 10, 2000000 times 10, 19999999 times 1 | Made, refused, made, refused, made |
| R4 | The fee for goods of 0, and for goods of 1 paisa, with a fee of 4900 | 0, then 4900 |

## The rules in the quote (`PricingTest`)

A cart of one line of ₹20,000 at 18% inside Uttar Pradesh, with delivery free, unless a row says otherwise.

| Id | Case | Expected |
|---|---|---|
| Q1 | Boundary table of the highest total, paid in cash: a highest total of the total, of the total less 1 paisa, and of the total plus 1 paisa | No refusal, `CASH_ABOVE_LIMIT`, no refusal |
| Q2 | Boundary table of open cash orders against a most of 2: 0, 1, 2 and 3 | No refusal, no refusal, `CASH_ORDERS_AT_LIMIT`, `CASH_ORDERS_AT_LIMIT` |
| Q3 | An area without cash, with the total above the highest and 2 open orders | Only `CASH_NOT_OFFERED` |
| Q4 | Both limits at once | `CASH_ABOVE_LIMIT`, then `CASH_ORDERS_AT_LIMIT` |
| Q5 | Each refusal of Q1 to Q4 with online payment chosen | The same `cash.refusals`, and no problem of cash |
| Q6 | A fee of ₹49 with cash chosen | The fee is a `Charge` of 4900 split over the lines like the delivery fee, the total is ₹20,049, and the taxable value and GST hold it |
| Q7 | The same with online payment chosen | No fee is charged, the total is ₹20,000, and `cash.feePaise` still says 4900 |
| Q8 | The fee takes the total above the highest: a highest of ₹20,000 and a fee of ₹49 | `CASH_ABOVE_LIMIT`, also with online chosen |
| Q9 | A cart with nothing on sale, cash chosen, a fee of ₹49 | No fee, and the problems of #131 |
| Q10 | Every problem at once | The problems of #131 in their order, then those of cash |

## Over HTTP

### The quote (`CashOnDeliveryTest`, `CheckoutQuoteTest`, `DeliveryFeeTest`, `CashOrderRulesTest`)

| Id | Case | Expected |
|---|---|---|
| H1 | The quote at an area with cash, as a new shop has the rule | `cash` is `{refusals: [], feePaise: 0, mostTotalPaise: 5000000, openOrdersMost: 2, openOrders: 0}`; at an area without cash, `refusals` is `[CASH_NOT_OFFERED]` also with online chosen |
| H2 | A shopper with 2 open cash orders asks for a cash quote | `CASH_ORDERS_AT_LIMIT` among the problems and `openOrders` 2; online: no problem, the same refusal in `cash` |
| H3 | One of the two is packed, shipped and delivered, through `OrderStates.move`; then a third is placed, and one is cancelled by the shopper | Still refused while packed and shipped; no refusal once delivered; refused again with the third; no refusal after the cancel |
| H4 | Every status of an order paid in cash, and of one paid online, walked there through `OrderStates.move` (`CashOrderRulesTest`) | Only `CONFIRMED`, `PACKED` and `SHIPPED` of cash count, and orders paid online never |
| H5 | A fee of ₹49 set by an admin | The quote with cash has the fee in its total; with online it has not |
| H6 | The questions of one quote | Two queries in the schema `orders`: the delivery fee's (#132), and one for the rule of cash and the count together |

### Placement (`CashOnDeliveryTest`, `PlaceOrderTest`, `PlacementFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | Cash at an area without it, straight to `POST /api/v1/orders` without a quote | 409 `cod_not_available`, a stopped attempt, nothing held, no order |
| P2 | A total of exactly the highest total, in cash | 201, `CONFIRMED`, `COD_PENDING`, its reservation committed |
| P3 | One paisa above it | 409 `cod_not_available`, nothing held |
| P4 | A shopper with 2 open cash orders places a third | 409 `cod_not_available`; online it is placed |
| P5 | A fee of ₹49 | The order keeps 4900 and its parts in `cash_fee_*`, the total holds it, and the database's sums agree |
| P6 | Cash at an area without it, with a line whose last unit went to somebody else after the add | The quote lists `LINES_TO_CHANGE` and `CASH_NOT_OFFERED`; placing answers 409 `cod_not_available`, not `order_not_ready` |
| P7 | A repeat of an attempt that placed a cash order, after the shopper reached the most | The same order, 201 |
| P8 | A save that another rule of the database refuses: the save takes the number of the shopper's first order (`PlacementFailuresTest`, C8) | 500, never `cod_not_available`, and no rule's name in the answer; one order, and the units given back |

### Shoppers at once (`CashOrdersAtOnceTest`, `CashOrderRulesTest`)

| Id | Case | Expected |
|---|---|---|
| K1 | 10 placements in cash at once of one shopper with no open order, each with its own key, a most of 2, enough stock, over 5 rounds with a new shopper each | Exactly 2 orders each round; the other 8 refused with 409 `cod_not_available`, or `order_not_ready` when the first order emptied the cart before their quote, and at least one `cod_not_available` each round; only the 2 orders hold stock |
| K2 | The test holds the shopper's lock with a cash order of its own that it has not committed, while a placement of that shopper, with 1 open order, runs (`CashOrderRulesTest`) | The placement waits for the lock (seen in `pg_stat_activity`), and after the test commits, it is refused with `cod_not_available` and gives its unit back |
| K3 | The same lock held for one shopper while another shopper places in cash (`CashOrderRulesTest`) | The other is placed while the lock is still held |
| K4 | An admin lowers the most to 1 between a shopper's quote and their order, with 1 open order | 409 `cod_not_available`, nothing held |

### The database (`CashOrderRulesTest`, `CashRuleAdminTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | An order in cash written straight into the table above the most, with a delivered one and one paid online beside the 2 open ones; then the most raised to 3 and lowered to 1 | Refused by `orders_within_cash_limit`; placed at 3; refused again at 1, and the 3 on their way stay; online always placed |
| D2 | `pk_app` reads, adds, changes or deletes rows of `orders.cash_shoppers` | Refused each time |
| D3 | `pk_app` adds or deletes a row of `orders.cash_rule` | Refused |
| D4 | A rule outside a range, or at ₹2 lakh, written straight into the row | Refused by the rule of its part, or by `cash_rule_below_the_law`; a highest total of 20000000 reaches the law even with 1 order, and PostgreSQL names that rule first |
| D5 | An order paid online with a fee for cash, an order whose fee does not add up, a fee of -1, and an order whose total and taxes leave its fee out | Refused by `orders_cash_fee_only_for_cash`, `orders_cash_fee_adds_up`, `orders_cash_fee_range` and `orders_total_adds_up` |

### Admins (`CashRuleAdminTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | `GET` as an admin | The rule as a new shop has it, at its version |
| A2 | `PUT` of new values at that version | 204, the next quote uses them, the version is one more, and one audit entry names each changed part with before and after |
| A3 | The same save twice | The second changes nothing and writes no audit entry |
| A4 | `PUT` at an old version | 409 `concurrent_update`, nothing changed |
| A5 | Each part out of its range, and a part missing | 400 `validation_failed` naming the field |
| A6 | 4 orders of ₹50,000, 2 of ₹1 lakh, 10 of ₹20,000 | 400 `cash_limits_too_high`, nothing changed; a paisa less is saved |
| A7 | A shopper, and a stranger | 403, and 401 |
| A8 | Another change of the rule is saved in a transaction that the test holds open, while an admin saves theirs with the version that both saw | The admin's save waits for it (seen in `pg_stat_activity`), then answers 409 `concurrent_update`; the rule is the other change's |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | The sentences of each problem and each refusal, with the limit in rupees and the shopper's number of orders: one order, at the most, and above the most | As in the design, one each |
| W2 | The checkout with a refusal of a limit and online chosen | No "Cash on Delivery" choice, and the sentence in its place under "How you pay" |
| W3 | The same with cash chosen | The choice stays checked, and "Before you can order" says why |
| W4 | An area without cash | No choice and no sentence, as in #131 |
| W5 | A fee of ₹49 | The hint of the choice names it; with cash chosen, a line "Cash on Delivery fee ₹49" in "What it costs"; with online, no such line |
| W6 | "Place order" refused with `cod_not_available` | The sentence beside the button, a fresh quote asked, and the focus on the button |
| W7 | The admin page and its form | The rule in words with the link to the areas, the confirm question with now and after, a save sends the version, a part out of shape refused before the question, `cash_limits_too_high` shown in words after it with what was typed kept, an old version says somebody saved since |
| W8 | The history of changes | Words for `CASH_ON_DELIVERY_RULE_CHANGED` and its three fields |

## In real browsers (`cash-on-delivery.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| E1 | An admin sets a highest total of ₹25,000, 1 open order and a fee of ₹49 on the page of admin | Saved after the question; the page says the rule in words; `look()` passes |
| E2 | A shopper with one charger of ₹9,999 chooses cash at home | The hint names ₹49, "Cash on Delivery fee ₹49" and a total of ₹10,048, and "You pay ₹10,048 in cash when the parcel comes." |
| E3 | They place the order | The thank-you, with the cash sentence |
| E4 | Back at the checkout with another charger | No cash choice, and the sentence of one open order in its place |
| E5 | The admin sets a highest total of ₹5,000 and 2 orders; the shopper reloads | The sentence of the highest total |

Each step calls `look()`, which checks the page with axe and the contrast rules.
The test puts the rule and the areas back as a new shop has them in a `finally`.

## What the user gets when something fails

- The quote fails: "Try again", as since #131.
- Placement refused for cash: the sentence beside the button and the fresh quote's reason.
- An admin's save refused: the sentence of `explain` for the code, and the form keeps what they typed.

## Not covered, and why

- **The courier's cash limit for one parcel:** a fact of the courier's contract, not of the shop. The owner sets the highest total below it.
- **A fee in per cent:** not built.

## Seen failing

Planted mistakes, one after another, each run against the unit tests and the integration tests of this plan (`build/m134.py` and `build/w134.py` in the private notes).
The run without a mistake passed first.

- **The API: 47 mistakes, all noticed.**
  Among them: each range of the rule one beyond its edge, the law reached only above it or looked at for one order, a fee for an empty cart, the fee or delivery left out of what the courier collects, the highest total itself refused, the most of open orders one more, the limits looked at where no cash is offered, refusals that stop an online order, no refusal that stops a cash order, the fee charged online or not taxed, the open orders not told or not counted, a limit that is not a problem of cash, a delivered order still open or a shipped one no longer, online or every shopper's orders counted, a refusal of cash answered as `order_not_ready`, the save's refusal not seen, a refused save that keeps its order, the fee not saved, no lock of the shopper or one lock for every shopper, the trigger one off either way, looking at online orders or naming another rule, the database's rules taken out one by one, an old version that overwrites, a save of the same rule that leaves a trace, the audit entry without the fee or with the new rule as the old, no audit entry, and the version not counted.
- **Three were missed at first,** and each got a test: any refused save read as the most of cash (P8, a save that takes a number another order has), the database's total without the fee (D5, a total and taxes that leave it out and still add up to each other), and the rule read without its lock (A8, a save that waits for a change being saved).
- **The pages: 28 mistakes, all noticed,** such as one order said as orders, the fee never said or left out of the hint, a save of the same rule that asks or a different fee taken as the same rule, the limit naming another amount, a shopper above the most said as at it, no sentence for a limit, the problem of open orders said as the highest total, no fresh quote after `cod_not_available`, cash offered whatever the limits, a chosen cash that disappears, the limits said while cash is chosen, the fee's line for online or none at all, a form that asks nothing or sends no version, the open orders sent from another field, the question that says the old rule twice, no menu entry, the history counting orders in rupees or leading nowhere, and a digit in the law's sentence.
