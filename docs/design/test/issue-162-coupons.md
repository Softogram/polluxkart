# Test plan: E16-03 Coupons with usage limits

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed.**
Ticket: #162 (E16-03).
Design: [../low-level/issue-162-coupons.md](../low-level/issue-162-coupons.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Race test:** an integration test that sends many requests at the same moment from many threads, to see that a limit holds when shoppers press together.
- **Failure injection:** a test that makes one step fail on purpose, such as the save of an order, to see that nothing stays held.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop, and checks each page with axe, a checker of accessibility.
- **Injected clock:** a clock that a test sets, so that a rule of days can be tested at midnight exactly.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, never with a tolerance.
The shop keeps coupons between two tests and never deletes one, so each test makes codes of its own (`Coupons.newCode()`).

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/promotion/src/test/java/com/polluxkart/promotion/api/CouponTermsTest.java`, `internal/CouponRulesTest.java`, `internal/CouponAdminChangesTest.java`; `api/order/src/test/java/com/polluxkart/order/internal/PricingTest.java` | `./mvnw -B test -pl order,promotion -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/promotion/CouponAdminTest.java`, `PromotionApiTest.java`; `order/CouponCheckoutTest.java`, `CouponRacesTest.java`, `PlacementFailuresTest.java` (C8 to C12); the sweeps of `WhoMayCallWhatTest`, `ErrorCodesTest`, `MigrationsTest` and `ServiceContractsTest` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/coupons/`, `web/src/lib/coupons.test.ts`, `web/src/lib/checkout.test.ts`, the checkout's `Checkout.test.tsx`, the history's `words.test.ts`, the pages of `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/coupons.spec.ts` | `make ci-e2e` |
| The built website | `infra/compose/test_stack.py`, `test_no_coupon_code_is_in_the_files_that_the_website_serves` | `make ci-e2e` |

`make ci` runs them all.

## The terms (`CouponTermsTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | A share of the goods: 10% of 99999 paise, 15% of 33333, 90% of 101, 50% of 100 | 9999, 4999, 1, 0: rounded down |
| T2 | 20% with a most of ₹500, on goods of 249900, 250000 and 5900000 | 49980, 50000, 50000 |
| T3 | ₹500 off goods of 5900000, 50100, 50000, 100 and 1 | 50000, 50000, 49900, 0, 0: the goods keep ₹1 |
| T4 | Nothing on sale | Nothing off |
| T5 | A smallest order of ₹1,000, and goods of 100000 and 99999 | Reached, not reached |
| T6 | A share of 0 or 91, an amount of 0, a share and an amount together, a most for `FIXED` | Refused when made; the edges of the API are tested over HTTP (A4) |
| T7 | A code typed with spaces and small letters, such as `" diwali 10 "` | `DIWALI10` |
| T8 | The rules of `CouponCheck` and `Redemption` | Terms only with `APPLIES`, a reason only with `REFUSED` |

## The days and limits (`CouponRulesTest`, with an injected clock)

| Id | Case | Expected |
|---|---|---|
| R1 | One nanosecond before midnight in India of the first day, and midnight itself | `NOT_STARTED`, `APPLIES` |
| R2 | One nanosecond before midnight after the last day, and midnight itself | `APPLIES`, `EXPIRED` |
| R3 | No last day, in 2099 | `APPLIES` |
| R4 | 4 of 5 uses, 5 of 5, a million with no limit | `APPLIES`, `USED_UP`, `APPLIES` |
| R5 | A shopper with 1 and 2 uses of a limit of 2 | `APPLIES`, `ALREADY_USED` |
| R6 | Everything wrong at once | The first reason in the order of the design: `PAUSED` |
| R7 | The order's own held use left out | The last use applies to the order that holds it |

## The discount in the quote (`PricingTest`)

| Id | Case | Expected |
|---|---|---|
| Q1 | The worked example of the skill, section 4: ₹2,999 at 18% and ₹499 at 5%, ₹500 off | Shares 42867 and 7133, taxable 258555, tax 41245, total 299800, to the paisa |
| Q2 | 10% of goods of 11899900, with no most and with a most of ₹5,000, and a fee of ₹49 | 1189990 and 500000 off; the fee stays 4900 |
| Q3 | ₹1 off goods of exactly the value of free delivery | The fee is charged again (#132's rule, compared after the discount) |
| Q4 | ₹1 lakh off a case of ₹999 | 99800 off, a total of ₹1, and taxable value plus tax equal to it |
| Q5 | Each reason (parameterized) | No discount, the problem `COUPON_REFUSED` |
| Q6 | Below the smallest order | The quote names it; only then |
| Q7 | A line not on sale | No part of the goods of the coupon |
| Q8 | With cash on delivery (#134): ₹500 off a ₹20,000 order, with a highest total of ₹19,600 in cash and a fee of ₹49 | Refused in cash without the coupon; with it a total of ₹19,549, allowed in cash |

## Over HTTP

### Admins (`CouponAdminTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | A coupon added in small letters | Kept in capitals, read back with every term and `uses` 0 |
| A2 | Where a coupon stands, from its days and uses | `RUNNING`, `NOT_STARTED`, `ENDED`, `USED_UP`, `PAUSED` |
| A3 | A code taken in other letters; two admins add one code at once | 409 `coupon_exists`; one coupon |
| A4 | Every edge of every field, and one step past it | Taken; 400 with the field |
| A5 | Terms that do not fit their kind; a last day before the first | 400 `coupon_value_invalid`; 400 `coupon_dates_invalid` |
| A6 | A change, and a change with an old version | Version raised, code and uses kept; 409 `concurrent_update` |
| A7 | Pause and run again | Terms and version kept |
| A8 | A total limit below the uses | 409 `coupon_limit_below_uses` |
| A9 | An unknown id; a delete | 404 `coupon_not_found`; 405 |
| A10 | A shopper and a stranger on every admin address | 403 and 401 |
| A11 | Every change | One audit entry of the right action and fields, and none for a refusal |
| A12 | `pk_app` writes `uses` | Refused by the database |

### The contract (`PromotionApiTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | A use held, used, given back | `uses` 1, 1, 0 |
| S2 | The same order redeems twice | One use, the same answer |
| S3 | A refusal; another discount than the quote's | `REFUSED` or `CHANGED`, nothing held |
| S4 | A shopper at their limit, and after a use is given back | `ALREADY_USED`, then `APPLIES` |
| S5 | The sweeper before and after the hold | Nothing, then the use given back |
| S6 | Rows written past the code, straight into the tables | The CHECK and the triggers refuse them |
| S7 | The order being placed and its own held use | `APPLIES` for it, `USED_UP` for others |
| S8 | The sweeper picks a held use past its hold, and its order uses it before the sweeper gives it back | The use stays `USED`, and still counts |

### The checkout (`CouponCheckoutTest`)

| Id | Case | Expected |
|---|---|---|
| K1 | A percent coupon up to its most | The discount in the quote and in the order, the code with the order, the use `USED` |
| K2 | A fixed amount with a delivery fee | The fee untouched |
| K3 | Each reason | The quote says it, `order_not_ready`, nothing written |
| K4 | A shopper's second order | `ALREADY_USED`; somebody else's applies |
| K5 | No code, or an empty one | No coupon in the quote |
| K6 | Paused between the quote and the press | Not placed; the fresh quote says why |
| K7 | Changed between the quote and the press | `price_changed` |
| K8 | The same attempt sent again | One order, one use |
| K9 | A cancelled order | Its use given back |
| K10 | 61 quotes with codes in 15 minutes | The 61st is `rate_limited`; a quote without a code still works |

### Races and failures (`CouponRacesTest`, `PlacementFailuresTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | 50 shoppers at once for the last 5 uses, three rounds | Exactly 5 orders with the coupon each round, both outcomes seen, `uses` equal to the limit |
| P2 | One shopper sends 10 attempts at once, a limit of 1 | One order takes the use |
| P3 | One buyer for the last use | It is taken: the partner of P1 |
| C8 | The use held, the save fails | The use given back; the same attempt again takes it |
| C9 | The use held, the stock gone | The use given back with `not_enough_stock` |
| C10 | The save fails and the release fails | `order_coupon_not_released` logged; the sweeper gives it back after the hold |
| C11 | Promotion's answer is lost | The use given back at once, and the next try is not refused |
| C12 | A run died after the use was held | The repeat takes it over: one order, one use |

## On the website

| Id | Case | Expected |
|---|---|---|
| W1 | A code typed with spaces, and "Apply" | Sent as typed; the discount and total of the quote; the sentence of the quote |
| W2 | "Remove" | A quote without the code; an empty field |
| W3 | Each reason, and the smallest goods | Its sentence; "Place order" cannot be pressed, and nothing is sent |
| W4 | An empty field | "Please type the code first.", nothing sent |
| W5 | "Place order" with a coupon | The code that the quote checked; another code is another key |
| W6 | `coupon_refused` | Its sentence beside the button, and a fresh quote |
| W7 | The code in the address of the page | Never |
| W8 | The admin form for both kinds | Amounts sent in paise, fields of the other kind left out |
| W9 | A large discount | Asked first; nothing sent after "Go back" |
| W10 | A wrong code in the browser; a taken code from the API | The field says why, and has the keyboard |
| W11 | The list, pause and run again, the history's words | As the API sent them, in plain words |
| W12 | The built files of the website | None holds `SUMMER50`, `NEW15` or `FREESHIP`, and the search finds the checkout's field |
| W13 | In browsers: an admin adds a coupon, a shopper applies it and places the order, the next order is refused, the admin pauses it and reads its history | Every step as above, with no problem that axe finds |

## Planted mistakes

The results are in the pull request: each was caught by at least one row above.
S8 was added after the mistake "the sweeper gives back used ones" was missed: the sweeper's second step had lost its check that the use is still held, and only a use that moves between the two steps shows it.
