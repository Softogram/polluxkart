# E16-03 Coupons with usage limits

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/promotion/`, `api/order/` and `web/src/app/admin/coupons/`, with the coupon field of the checkout.**
Ticket: #162 (E16-03).
Test plan: [../test/issue-162-coupons.md](../test/issue-162-coupons.md)

## Words used below

- **Coupon:** a code that a shopper types at checkout for a discount, such as DIWALI10.
- **Quote:** the server's calculation of every amount of a checkout, from today's data (#131).
  It saves nothing.
- **Placement:** the steps that turn a quote into an order (#133).
- **Paise:** hundredths of a rupee.
  Every amount here is a whole number of paise.
- **GST (Goods and Services Tax):** India's tax on sales, inside every price.
- **Use:** one order that took a coupon.
  The shop keeps it as a row of `promotion.coupon_redemptions`, and "redeem" means taking one.
- **Row lock:** a mark that PostgreSQL puts on a row, so that a second writer waits until the first one is done (`SELECT ... FOR UPDATE`).
- **Trigger:** a small program in the database that runs on every change of a table, inside the same change.
- **CHECK constraint:** a rule of a table that the database itself refuses to break.
- **Idempotency key:** a unique id sent with a request, so that repeating it does not repeat its effect.
  Here the order's id plays that part for a use.
- **Largest remainder method:** a way to split an amount into whole paise across lines so that the parts add up exactly (`TaxEngine.discountShares`, #130).
- **Sweeper:** a job that runs every minute and gives back what was held too long.
- **Audit entry:** a line in the history of changes that says who changed what, from what, to what (#104).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

## What was already decided before this document

- **Only the server knows codes and works out a discount** (skill `polluxkart-commerce`, section 11).
  The first version kept three codes in the browser's code (`legacy/frontend/src/pages/CartPage.jsx`) and never applied them to an order.
- **A discount is split across the lines before GST,** with the largest remainder method, and each line is taxed on what is left (section 4, and #130's `TaxEngine.order`, which takes the discount already).
- **Limits hold under a row lock at placement,** and 50 shoppers racing for the last 5 uses make exactly 5 (section 11).
- **A use is compensated when placement fails after it,** like a reservation of stock (#133).
- **The delivery fee compares the goods after the discount** (#132, delegated choice): a coupon can take an order below the value from which delivery is free.
- **Finished work is merged without the owner,** and only something very important is asked (owner decisions, 2026-12-19 and 2026-12-20).
  Every other question of the ticket is a delegated choice in [decisions.md](../../platform/decisions.md), "Coupons (2026-12-22)".

## The coupon

A coupon has a code and terms.

| Part | Rule |
|---|---|
| Code | 3 to 20 letters and digits. The shop keeps it in capitals, and a code typed in small letters or with spaces is the same code. It never changes, because shoppers may have it written down. |
| Kind | `PERCENT`, a share of the goods, or `FIXED`, an amount off the goods. |
| Share | 1% to 90%, for `PERCENT` only. |
| Most off one order | ₹1 to ₹1 lakh, for `PERCENT` only, and may be empty. |
| Amount off | ₹1 to ₹1 lakh, for `FIXED` only. |
| Smallest order | The goods, GST included and before the discount, must come to this much or more. From one paisa to ₹10 lakh, and may be empty. |
| First day, last day | Days in India. A coupon starts at midnight in India of its first day and ends at midnight after its last day. The last day may be empty, for no end. |
| Orders that may use it | All shoppers together, 1 to 10 lakh, and may be empty for no limit. |
| Orders of one shopper | 1 to 100. |
| Status | `ACTIVE` or `PAUSED`, changed by a press of its own. There is no delete. |

The discount is worked out by `CouponTerms.discountOn(goods)` in `promotion.api`, a pure function:

- `PERCENT`: the share of the goods, rounded down to the paisa, then cut to the most off one order.
- `FIXED`: the amount.
- Either way, the goods always keep ₹1 to pay (`CouponTerms.LEAST_TO_PAY`), because Razorpay takes no payment below ₹1.
- The delivery fee is never part of it.

## Where it is kept

Two tables of the promotion service, in the schema `promotion` (`V20261222190000__create_coupons.sql`):

- `promotion.coupons`: one row of each coupon, with a counter `uses`.
- `promotion.coupon_redemptions`: one row of each use, keyed by the order's id, so that one order takes one coupon once.

The counter changes only through two triggers, `count_new_use` and `move_use`, which run as the owner of the schema.
`pk_app`, the database user of the API, may not write `uses` at all.

| Rule | Where it holds |
|---|---|
| The total limit | The CHECK `coupons_uses_within_limit`, `uses <= total_limit`, on the counter that the trigger raises |
| The limit of one shopper | The trigger counts the shopper's uses that are not given back, and refuses with `coupon_redemptions_per_shopper` |
| One coupon for one order | `order_id` is the primary key of a use |
| A use moves one way | `HELD` to `USED` or `RELEASED`, `USED` to `RELEASED`; anything else is refused with `coupon_redemptions_one_way` |
| A use that is given back counts no more | `move_use` lowers the counter in the same change |
| A discount only with a coupon | `orders_discount_has_coupon` on `orders.orders`, which keeps the code with the order |

So the database refuses a broken limit even when the code is wrong.
The code takes `SELECT ... FOR UPDATE` on the coupon row first, which makes every redemption of one coupon wait for the one before it, and then checks everything again.

## What other services may ask (`PromotionApi`)

| Call | What it does |
|---|---|
| `check(shopper, typed, placing)` | Whether the shopper may use the code now, and its terms. It writes nothing. `placing` is the order being placed, whose own held use does not count against it, so that a repeat that takes over a run that died is not refused the use that it holds. |
| `redeem(order, shopper, code, goods, discount)` | Takes a use under the coupon's lock, held for 30 minutes. It checks everything again, and the discount too: when the terms changed since the quote, it answers `CHANGED`. Asked again for the same order, it takes nothing a second time and answers as before. |
| `use(order)` | The order is saved: its held use counts for good. Asked again, it changes nothing. |
| `release(order)` | The order failed or was cancelled: its use goes back to the coupon. Asked again, it changes nothing. |

What `check` answers, in this order of reasons:

| Outcome | When |
|---|---|
| `NOT_FOUND` | No coupon has the code, or the code has the wrong form |
| `PAUSED` | An admin paused it |
| `NOT_STARTED` | Before midnight in India of its first day |
| `EXPIRED` | From midnight after its last day |
| `USED_UP` | Its orders reached the total limit |
| `ALREADY_USED` | The shopper's orders reached the limit of one shopper |
| `BELOW_MINIMUM` | The goods are below the smallest order; the quote then names that amount |
| `APPLIES` | It takes something off |

`redeem` answers `REDEEMED`, `RELEASED` (a use of this order that was given back since), `REFUSED` with one of the reasons above, or `CHANGED`.

The sweeper `coupon_hold_expiry` runs every minute, for at most 5 minutes, and gives back every use still `HELD` past its 30 minutes.
That catches a use whose order was never saved, because the program stopped between two steps.

## The quote

`Quotes.quote(shopper, address, paymentMethod, coupon, placing)` asks `promotion.check` when the shopper typed a code, and hands the answer to the pure `Pricing.quote`.

- A code that applies: `Pricing` works out the discount from the goods on sale, splits it across those lines with `TaxEngine.discountShares`, and `TaxEngine.order` taxes each line on what is left.
  The delivery fee is worked out after it, on the goods after the discount.
- A code that does not apply: no discount, and the problem `COUPON_REFUSED`, so that the order cannot be placed until the shopper removes the code.
  A shopper is never surprised by a total without the discount that they asked for.
- The quote answers `coupon: { code, outcome, minimumOrderPaise }`, the code as the shop keeps it and why it does or does not apply.
  `minimumOrderPaise` is there only for `BELOW_MINIMUM`.
- Every quote with a code counts toward the limit `coupon_checks_per_account`, 60 in 15 minutes, so that nobody guesses codes by trying them.

**The worked example of the skill, to the paisa** (`PricingTest`): a line of ₹2,999 at 18%, a line of ₹499 at 5% and ₹500 off.
The shares are 42,867 and 7,133 paise, the first line is taxed on 257,033 and the second on 42,767, and the order comes to taxable 258,555 plus tax 41,245, which is ₹3,498 less ₹500.

## Placing an order

The steps of #133 gain one, between the total check and the stock:

1. A repeat of an attempt that placed its order is answered first.
2. The run of the attempt begins.
3. A fresh quote, with the code that the page sent; a problem or another total stops the run, and nothing is held.
4. **`promotion.redeem` takes the use**, with the discount of the quote.
5. The stock is reserved.
6. The order is saved with its code and discount.

After step 4, every stop gives the use back with `promotion.release`, as it gives back stock.
A redemption whose answer is lost, such as a timeout, is given back at once too: release works by the order's id, so the use does not block the shopper's own next try for 30 minutes.
A use that cannot be given back is logged as `order_coupon_not_released`, and the sweeper gives it back later.

| `redeem` answers | Placement |
|---|---|
| `REDEEMED` | Goes on to the stock |
| `RELEASED` | 409 `order_being_placed`, as for stock given back since |
| `REFUSED`, `CHANGED` | 409 `coupon_refused`: "This coupon cannot be used on this order" |

A coupon paused or used up before placement's own quote is refused there already, as `order_not_ready`, because that quote has the problem `COUPON_REFUSED`.
`coupon_refused` comes only from a race between the quote of step 3 and the redemption of step 4.

The fingerprint of an attempt adds the code only when there is one, so attempts of before keep theirs.

**After the order:** the listener `order.use_coupon` calls `promotion.use` once `OrderPlaced` is stored, and `order.give_back_coupon` calls `promotion.release` on `OrderCancelled`.
An order sent back by the courier (RTO) or returned keeps its use.

## The admin pages

Under `/api/v1/admin/promotions/coupons`, for admins only:

| Request | Answer |
|---|---|
| `GET` | Every coupon, the newest first, with its uses and where it stands today |
| `POST` with the code and the terms | 201 with the id |
| `GET /{id}` | The coupon |
| `PUT /{id}?version=N` with the terms | 204; 409 `concurrent_update` when somebody saved in between |
| `PUT /{id}/status` with `ACTIVE` or `PAUSED` | 204; the version stays |

Where a coupon stands today: `RUNNING`, `PAUSED`, `NOT_STARTED`, `ENDED` or `USED_UP`.

| Error | Status | When |
|---|---|---|
| `coupon_not_found` | 404 | No coupon has the id |
| `coupon_code_invalid` | 400 | The code is not 3 to 20 letters and digits |
| `coupon_exists` | 409 | Another coupon has the code, in any letters |
| `coupon_value_invalid` | 400 | The terms do not fit the kind, such as a most for `FIXED` |
| `coupon_dates_invalid` | 400 | The last day comes before the first |
| `coupon_limit_below_uses` | 409 | A total limit below the uses so far |

Every change writes an audit entry: `COUPON_ADDED`, `COUPON_CHANGED`, `COUPON_PAUSED` or `COUPON_RESUMED`, with the fields `COUPON_*` that changed.

The website has `/admin/coupons` (the list), `/admin/coupons/new` and `/admin/coupons/[id]` (change, pause, and a link to its history).
The form asks first before a coupon of half the goods or more, or of ₹5,000 or more, because a wrong digit costs the shop money on every order.
Amounts are typed in rupees and sent in paise, as on the page of the delivery fee.

## The checkout

The page has a "Coupon" box beside "What it costs", with the field "Coupon code" and "Apply".

- The page sends the code as typed with the quote, and knows no codes itself.
- It shows what the quote says: "DIWALI10 takes ₹500 off your order.", or the reason, such as "The coupon DIWALI10 is for goods of ₹2,000 or more.", and "Remove".
- The discount stands in the sums as "Discount", and the total is the quote's.
- The code stays out of the address of the page, so that no shared link carries it on.
- "Place order" sends the code that the quote checked, and another code is another attempt with a key of its own.
- After `coupon_refused`, the page says so beside the button and asks for a fresh quote, which names the reason.
- The pages for errors (`app/error.tsx`) say the general sentence from `lib/api/general.ts`, and no longer bring the sentences of `explain.ts`.
  The bundler copied those into each page for errors, so every page of the shop loaded them three times, and the coupon's sentences took two pages over their 180 KB of scripts.
  `app/error.test.tsx` checks what the page says.

## What is cut, and how to add it later

- **One coupon for each order.** Several would need an order of applying them, which is a choice of the shop.
  To add it, a use would need its own key beside the order's id.
- **No coupon for chosen shoppers only.** It would need a list of shoppers for each coupon, and a way to tell them.
- **No discount on the delivery fee.** A "free delivery" coupon would be a third kind that sets the fee to zero in `Pricing`.
- **How a discount is shown on the GST invoice** waits for the owner's chartered accountant (#159).
  The order lines keep each line's share of the discount and its tax already, so the invoice will only print them.

## Planted mistakes

Each was put into the code by `build/m162.py` and caught by a test (results in the pull request).
One more comes from #132: the value of free delivery compared before the discount.
