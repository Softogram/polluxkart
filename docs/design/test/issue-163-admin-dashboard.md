# Test plan: E16-04 The dashboard for admins: the numbers of a normal day

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #163.**
Ticket: #163 (E16-04).
Design: [../low-level/issue-163-admin-dashboard.md](../low-level/issue-163-admin-dashboard.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Key set:** the names of the fields of an answer, compared whole, so that a field added later fails the test until somebody means it.
- **India day:** a day from midnight to midnight in India, 18:30 to 18:30 in UTC.
- **Fixed clock:** a clock that a test sets to one moment, so "today" is the day that the test chose.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, with the totals that the test's own orders were given.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/AdminOrderSummaryTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` in `api/` |
| Shape of the code | `AdminOrdersStayBehindTheAdminDoorTest` (#147), unchanged | `./mvnw -B test -pl order -am` in `api/` |
| Component | `web/src/app/admin/Dashboard.test.tsx`, `numbers.test.ts`, `page.test.tsx`, and the page built on the server in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/dashboard.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

The integration tests write their orders straight into the database as placing does (`OrderWalk.placedAt`, which #147 had in its own test), each with a total of its own: ₹29,999 a line, less ₹5,000 for a coupon, and ₹49 more for cash.
So a sum that takes a wrong order, or leaves one out, cannot come out right by chance.
The shared test database holds the orders of every other test, so each test of a period places its orders on India days of its own far in the future (from 2051, 20 days apart), and asks with a fixed clock on that day.
The orders to pack have no day, so that test compares what it adds, before and after, and compares the whole with the lists.

## The summary: `GET /api/v1/admin/orders/summary` (`AdminOrderSummaryTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | An admin asks, with an order of the test placed now | Exactly the keys `toPack`, `placedToday` and `placedInSevenDays`; `toPack` exactly `orders`, `inCash` and `cashToCollectPaise`; each period exactly `from`, `to`, `orders`, `totalPaise` and `byStatus`, and each row of it exactly `status`, `orders` and `totalPaise`; today is the India day of the clock, and the seven days start six days before it; no order number, shopper id, name, phone, city or product is in the body |
| S2 | Nine orders around a day of the test: at its first and last moment, at noon, cancelled, with a coupon, at the last moment of the day before, at the first moment of six days ago and shipped since, at the last moment of seven days ago, and at the first moment of the next day, the last two confirmed in cash, so that the query reads them for what waits to be packed and only the edges of each period leave them out; the clock at the last moment of the day | Today: 4 orders, the sum of their four totals; by status exactly `PENDING_PAYMENT 1`, `CONFIRMED 2`, `CANCELLED 1`, each with its sum, in the order of the lifecycle |
| S3 | The same | The last seven days: 6 orders and their sum; exactly `PENDING_PAYMENT 1`, `CONFIRMED 3`, `SHIPPED 1`, `CANCELLED 1`; the order of seven days ago and that of the next day in neither; the rows add up to the period |
| S4 | The same, compared with the list of #147 | For each period, and for each of its statuses: the count and the sum of the totals of `/api/v1/admin/orders?from=..&to=..` (and `&status=..`), read page by page, equal the summary's |
| S5 | The clock at 18:29:59.999 UTC, and then at 18:30:00 UTC, of the day of the test | Before: today is the day of the test; after: today is the next day, with only the confirmed order of its first moment, and the seven days start five days after the first ones and leave out the order of six days ago |
| S6 | A day of the test whose only neighbours are an order a moment before its seven days and one a moment after it, both confirmed | Both periods: 0 orders, a sum of 0, and no row by status |
| S7 | Six orders: confirmed in cash, confirmed in cash with a coupon, confirmed online, waiting for payment, packed in cash, and cancelled in cash | What waits to be packed grows by exactly 3 orders, 2 of them in cash, and by exactly the totals of those two; and it equals the lists `status=CONFIRMED` and `status=CONFIRMED&paymentStatus=COD_PENDING`, counted and summed |
| S8 | The summary asked once, and again after 30 more orders | One query in the schema `orders` each time, and none in any other schema |
| S9 | A shopper, and a stranger with no session | 403 with none of the numbers in the body, and 401 |
| S10 | Every address under `/api/v1/admin/`, with the summary among them (`WhoMayCallWhatTest`) | A shopper 403, a stranger 401, an admin without the code 403 `totp_required` |

## The tiles (`Dashboard.test.tsx` and `numbers.test.ts`)

| Id | Case | Expected |
|---|---|---|
| T1 | 4 orders to pack, 3 of them in cash, ₹90,047.50 to collect | "4 orders" links to `/admin/orders?sort=OLDEST&status=CONFIRMED`; "3 paid in cash" links to `?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED`; "₹90,047.50 to collect"; one call only, to the summary |
| T2 | Seven orders today in three statuses, twelve in the week in four | "23 December 2026" and "17 to 23 December 2026"; each count links to `/admin/orders?from=..&to=..`, and each status to the same with `status=..`; the value of each, written by `formatPaise`; the rows in the order of the answer, with the words of the badges; every cell of numbers right-aligned in digits of one width; the sentence of what the value counts |
| T3 | Nothing to pack, nothing placed | "No order waits to be packed.", "No order was placed today.", "No order was placed in these seven days."; no link, no table, no ₹0 and no "0 orders" |
| T4 | One order to pack, none in cash | "1 order", and "None of them is paid in cash." with no amount to collect |
| T5 | 1,23,456 orders to pack | "1,23,456 orders", grouped as in India |
| T6 | The summary refused with 503 | One tile "Orders" with "We could not count the orders just now.", the reference `request-1` and "Try again"; no number and no rupee anywhere; written to the log |
| T7 | Inventory leaves a version out of its answer | "Low stock" says that something went wrong on our side, with no reference, and writes it to the log |
| T8 | Seven versions, of which two out of stock and two low | "4 versions" links to `/admin/low-stock`; "2 versions are out of stock, and 2 more run low."; the limit's sentence |
| T9 | Nothing on sale; nothing low | "Nothing is on sale yet."; "Nothing runs low."; no link |
| T10 | A limit of 0 | "1 version", "One version is out of stock.", and "none can still be sold" |
| T11 | Two versions on sale, then 150 | Exactly the limit, one part of catalog and one of inventory; then 5 calls |
| T12 | A catalog that always has a next part | The sentence of the first 5,000 versions, and the low one counted |
| T13 | The limit refused with 503 | "We could not count the stock just now." with the reference, and no link |
| T14 | The boxes while the tiles come | "Counting the orders" and "Counting the stock" for screen readers, and four boxes |
| T15 | The days of a period: one day, a week in a month, across two months, across two years, the end of February in a leap year | "23 December 2026", "17 to 23 December 2026", "28 November to 4 December 2026", "29 December 2026 to 4 January 2027", "23 to 29 February 2028" |
| T16 | Each link of a tile, read by the list's own filters and written again as the list writes its address | The same address, so one list has one address |
| T17 | 0, 1, 2 and 1,00,000 | "0 orders", "1 order", "2 orders", "1,00,000 orders" |

## The page (`page.test.tsx`, `addresses.test.ts`)

| Id | Case | Expected |
|---|---|---|
| P1 | An admin opens `/admin` | The headings in order: "Admin", the four tiles, then "Everything in the admin area"; the numbers link to their lists; exactly the calls `/api/v1/me`, the summary, and the three of the stock |
| P2 | The summary fails | "Low stock" still shows its number; "Orders" says that they could not be counted, with the reference |
| P3 | The stock fails | The orders still show; "Low stock" says that it could not be counted, with the reference |
| P4 | The areas, a shopper, and the other cases of #164 and before | As before: the list of areas, Orders first; a shopper gets the missing page |
| P5 | The website built for the servers, `/admin` asked over HTTP with an answer for each call | The HTML holds each number as a link to its list, the value, the days, and the low stock; exactly the five calls |
| P6 | Inventory never answers | The first part holds who is signed in, the boxes "Counting the orders" and "Counting the stock", and the areas; then the part of the orders comes on its own, without the stock |

## In real browsers (`web/e2e/dashboard.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| E1 | An admin reads the dashboard; a shopper places an order in cash through the shop's own pages; the admin reloads | "Waiting to be packed" grows by one, and the cash to collect by exactly the order's total as its page shows it; "Placed today" grows by one |
| E2 | The admin follows the number to pack | The list of confirmed orders, the oldest first, holds the new order |
| E3 | At the size of a phone, of an iPhone and of a laptop | `look()`: no text cut, nothing wider than the screen, and every link at least 44 pixels high |

## Planted mistakes

46 mistakes were planted in the code one after another (`mutate.py` and `mutate_web.py`), and each test run was read: 21 in the API and 25 in the website.
Every one of them was noticed.
Three API mistakes went unnoticed at first, and the tests were made stronger for them:

- **Counting the day or the week up to midnight too** (`<=` in place of `<`): the orders a moment outside the periods were waiting for their payment, and the query reads those only inside the periods anyway, so its other conditions hid the mistake.
  Now the orders at the edges are confirmed in cash, which the query reads for what waits to be packed, and only the edges of each period leave them out (S2, S5, S6).
- **The answer giving the number of orders to pack as the number in cash:** the tests compared the server's numbers, and only the names of the answer's fields.
  Now S1 compares every number of the answer with those that the server counts.

| Id | Mistake | Seen failing |
|---|---|---|
| M1 | Today in UTC, not in India | S5 |
| M2 | The seven days from seven days ago, or from five | S1, S2, S5, S6 |
| M2c | Today with yesterday | S1, S2, S5 |
| M3 | `placed_at <= until` for the day's count, or for the week's sum | S2, S4, S6 |
| M3c | `placed_at > since` for the day | S2, S4, S5 |
| M4 | The cash to collect over every confirmed order, or over every order in cash; every confirmed order counted as in cash | S7 |
| M5 | The orders to pack of today only; confirmed orders of other weeks not read; packed orders counted to pack | S2, S4, S6, S7 |
| M6 | A status of 0 orders kept in `byStatus` | S2, S4, S6 |
| M7 | The statuses in the order of their names, not of the lifecycle | S2, S5 |
| M8 | The day's value taken from the week, the week's count from the day, or the count in cash from the count to pack | S2, S4, S5, S7 |
| M9 | The answer with the count of orders as the count in cash, or with its two periods swapped | S1 |
| W1 | The link of a status without its days or its last day, the filters unsorted, or the cash to pack of every status | T16, T2 |
| W2 | A number in the place of each sentence: no order to pack, none placed, none in cash, nothing low, nothing on sale | T3, T4, T9 |
| W3 | The value of a period from its first status; the cash from the count; a status's count from the period; digits without grouping; one order as "1 orders"; a status without its words; the week's days as today; the days of two months or two years in one | T1, T2, T5, T15, T17 |
| W3j | The cut at 5,000 versions unsaid | T12 |
| W4 | The stock and the orders in one part of the page, the stock outside a part, or no numbers at all | P1, P6 |
| W5 | A failure without its reference; our own mistake not written to the log; the failure of the orders in the words of the stock | T6, T7 |

P6 is the test "sends the frame first, and the orders while the stock is still being counted": inventory never answers, and the orders must still come (`inParts` in `web/src/test/server.tsx`).
