# promotion

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22) by #162, coupons with usage limits.**
Design: [../../design/low-level/issue-162-coupons.md](../../design/low-level/issue-162-coupons.md).
Choices: [decisions.md](../../platform/decisions.md), "Coupons (2026-12-22)".

## Owns

Coupons, their limits and validity windows, and redemptions.
Schema: `promotion`, with the tables `coupons` and `coupon_redemptions`.
A use of a coupon is called a redemption, one row for each order.

## Promises

- A coupon is validated and its discount computed only on the server, from the current cart, never from a total the browser sends.
- Total and per-user limits are enforced under a row lock when an order is placed, so parallel orders cannot exceed a limit.
- The database holds the limits too: the counter of uses changes only through triggers, a CHECK keeps it within the total limit, and a trigger refuses a shopper's use past their limit.
- A redemption is tied to exactly one order, keyed by its id; cancelling that order gives the use back, and an order sent back or returned keeps it.
- A use is held for 30 minutes while its order is placed; the job `coupon_hold_expiry` gives back one that is still held after that.
- Discounts never take the goods below ₹1, never touch the delivery fee, and respect a maximum discount when set.
- The discount appears on the quote, split across the lines before GST; how it stands on the invoice waits for the chartered accountant (#159).

## Interface

`PromotionApi`:

- `check(shopper, typed, placing)`: whether the shopper may use the code now, and its terms; it writes nothing.
- `redeem(command)`: takes a use for an order under the coupon's row lock, and checks everything again; the same order asked again takes nothing more.
- `use(order)`: the order is saved, and its use counts for good.
- `release(order)`: the order failed or was cancelled, and its use goes back.

`CouponTerms.discountOn(goods)` is the one pure function that works out a discount.

## Endpoints

The shopper applies a coupon through `POST /api/v1/checkout/quote` and `POST /api/v1/orders`, with `couponCode`.
Admin: `/api/v1/admin/promotions/coupons`, to list, add, read, change and pause coupons.

## Events

None published.

## Refuses

- Unknown, paused, not yet started, ended, used up and per-shopper used up coupons, each with its own reason.
- Orders whose goods are below the coupon's smallest order.
- More than 60 quotes with a code in 15 minutes for one account.
- Admin: `coupon_not_found`, `coupon_code_invalid`, `coupon_exists`, `coupon_value_invalid`, `coupon_dates_invalid`, `coupon_limit_below_uses`.

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - where discounts enter the quote
