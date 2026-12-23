# Test plan: E14-02 Orders in admin: the list of all orders, and the page of one order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #147.**
Ticket: #147 (E14-02).
Design: [../low-level/issue-147-admin-order-list-and-detail.md](../low-level/issue-147-admin-order-list-and-detail.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Key set:** the names of the fields of an answer, compared whole, so that a field added later fails the test until somebody means it.
- **Tie:** two orders placed at the same moment, which only the id can put in order.
- **India day:** a day from midnight to midnight in India, 18:30 to 18:30 in UTC (the time of the clocks of servers).
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, with the order's own row.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/AdminOrdersTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` in `api/` |
| Shape of the code | `api/order/src/test/java/com/polluxkart/order/internal/AdminOrdersStayBehindTheAdminDoorTest.java` | `./mvnw -B test -pl order -am` in `api/` |
| Component | `web/src/app/admin/orders/words.test.ts`, the pages' tests under `web/src/app/admin/orders/`, the account page's test, the history of changes' words, the admin home page, and the pages built on the server in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-orders.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

The integration tests write their orders straight into the database as placing does (`OrderWalk`, #146), each of a real account of the test, with its line and its first row of history, and `OrderStates.move` walks it on.
The list sees every order of the shared test database, so each test places its orders on India days of its own far in the future, and names those days in `from` and `to`, or names its own shopper.
A count across the whole table is never asserted.

## The list: `GET /api/v1/admin/orders` (`AdminOrdersTest`)

| Id | Case | Expected |
|---|---|---|
| L1 | Three orders of two shoppers on a day of the test | The answer has the keys `items`, `page`, `size`, `totalItems` and `totalPages`; each item exactly `number`, `placedAt`, `status`, `paymentMethod`, `paymentStatus`, `units`, `totalPaise`, `lines` and `first`, and `first` exactly `name`, `brand` and `choices`; the values equal the order's row; nothing names a person: the name, the phone and the city of the orders are nowhere in the body |
| L2 | Twelve orders of one moment, with ids on both sides of the first bit, and three more a second apart, read five at a time, newest and oldest first, each twice | Every order exactly once over the pages, in the order of time and then of the id as PostgreSQL orders a `uuid`; the oldest first is exactly the newest first turned round; both reads give the same pages |
| L3 | Each filter alone, on the orders of one day: `status`, `paymentMethod`, `paymentStatus`, `shopper` | Exactly the orders that hold it, and no other of the day |
| L4 | `number` as a part, in small letters, and as the whole number; `shopper` with another shopper's id | The orders whose numbers hold it, whatever the letters; the whole number gives that one order; the other shopper's orders only |
| L5 | `from` and `to` around the edge of an India day: an order at 18:29:59.999 UTC and one at 18:30:00 UTC | `from` of the next India day leaves out the first and keeps the second; `to` of the first day keeps the first and leaves out the second |
| L6 | Every filter at once | Exactly the one order that holds them all |
| L7 | A `to` before `from` | 200, no items, `totalItems` 0 and `totalPages` 0 |
| L8 | `%`, `_` and `'` as the number | No items, and no error: they mean themselves |
| L9 | A page behind the last one | 200 with no items, and the true `totalItems` and `totalPages` |
| L10 | `status=LOST`, `paymentMethod=CARD`, `paymentStatus=PAID`, `shopper=abc`, `from=yesterday`, `to=2026-13-01`, `sort=RANDOM`, a `number` of 21 letters, `page` 0 and 10001, `size` 0 and 101 | 400 `validation_failed` for each; a `number` of 20 letters, `page` 10000 and `size` 100 answer 200 |
| L11 | No `size` | Pages of 50 |
| L12 | A page of 5 orders and one of 50, without a filter and with every filter | One query in the schema `orders` for each, and no query in another schema |

## One order: `GET /api/v1/admin/orders/{number}` (`AdminOrdersTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | A cash order with a coupon and a fee for cash, written as placing writes it | Exactly the keys of the design, and of each line, of `deliverTo` and of each step; the values equal the order's row: `shopperId`, `couponCode`, `discountPaise`, `cashFeePaise`, the phone and the address |
| D2 | An online order that the shop confirmed, an admin packed and shipped with a note | Four steps, oldest first: null to `PENDING_PAYMENT` by `SHOPPER` with the shopper's id and no note; to `CONFIRMED` by `SYSTEM` with no id; to `PACKED` and to `SHIPPED` by `ADMIN` with the admin's id and the note |
| D3 | An order without a coupon | `couponCode` null and `discountPaise` 0 |
| D4 | A number that no order has, and a text that is no number | 404 `order_not_found` |
| D5 | An order of one line and one move, and one of three lines and four moves | Three queries in the schema `orders` for each, and none in another schema |
| D6 | The order of another shopper than any that the admin knows | 200: an admin reads every order, which is the point; only an admin can |

## Who may call it

| Id | Case | Expected |
|---|---|---|
| A1 | (`WhoMayCallWhatTest`) Both new addresses, as a stranger, a shopper, an admin without the code and an admin | 401 `unauthenticated`, 403 `forbidden`, 403 `totp_required`, and an answer that is not a refusal; the sweep finds them by itself, because they begin with `/api/v1/admin/` |
| A2 | (`AdminOrdersStayBehindTheAdminDoorTest`) The classes that use `AdminOrders` and `OrdersForAdmins` | Only `AdminOrderController`, and only `AdminOrders`; the test fails for a made-up class that uses either |
| A3 | (`AdminOrdersTest`) The log lines of reading an order and of a search by number | None holds the name, the phone or the address of the order |
| A4 | (unchanged, `OrderHistoryTest` and `OrderConfirmationTest`) A shopper's own list and order | Still only their own, and another shopper's number is 404 |

## The words (`words.test.ts`)

| Id | Case | Expected |
|---|---|---|
| W1 | Every pair of a way to pay and a payment status that the database allows, with a status on its way and one that is not | The words of the design's table; cash to collect names the order's total; a cancelled cash order says "nothing collected" |
| W2 | Every payment status in the filter | Its word, and no word stands twice |
| W3 | A history step by the shopper, by a known admin, by an admin whose account was deleted, and by the shop | "by the shopper", "by Ramesh Kumar", "by an admin whose account was deleted", "by the shop" |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| P1 | The list with two orders, one of two lines | "2 orders, the newest first"; a table with the columns "Order" and "Total"; each row has the number as a link to its page, the badge's word, the moment in India, the payment in words, the first product with "and 1 more product", the total and "3 items"; the API was asked once, for `page=1` |
| P2 | Filters in the address, with an unknown parameter | The API is asked for exactly those filters; each field shows its value; "Previous page" keeps the filters and leaves out the page |
| P3 | One order, the oldest first | "One order, the oldest first" |
| P4 | Filters that match nothing | "Nothing matches your filters", a link without each filter, named in words ("Status: Confirmed", "From 1 December 2026"), and "Clear filters" to `/admin/orders` |
| P5 | No order at all, also with `sort=OLDEST` | "No order yet", and no search form |
| P6 | The API fails | "Try again" and the reference, and no table |
| P7 | Loading | A region that is busy, "Loading the orders" |
| P8 | The orders of one account | One call for its name; "The orders of Priya Sharma" and "Show every order"; the search form keeps the account as a hidden field; a deleted account reads "an account that was deleted" |
| P9 | The link "Waiting to be packed, the oldest first" | Leads to `/admin/orders?sort=OLDEST&status=CONFIRMED` |
| P10 | The page of one order, with a coupon, a fee for cash and four moves | The heading with the number and the badge; "Placed", "Payment", "Promised" and "Account" with the shopper's name as a link to their account; "What was ordered" with each line; "What it costs" with "Discount, coupon DIWALI10" and "Cash on Delivery fee"; "Deliver to" with the name, the address and the phone; "What happened" with each step, who made it, its moment and its note; one call for the names, each id once |
| P11 | The shopper's account and an admin's account were deleted | "An account that was deleted", without a link; "by an admin whose account was deleted" |
| P12 | A number that does not exist, and a failure | The rejection "not found" (`NEXT_HTTP_ERROR_FALLBACK;404`); the failure with "Try again" |
| P13 | Anything on the page that could act | No button at all |
| P14 | (account page, changed) A shopper's account | "Orders of this account" leads to `/admin/orders?shopper=<id>` |
| P15 | (history of changes, changed) A move of an order | "Order PK2612-00042" links to `/admin/orders/PK2612-00042` |
| P16 | (admin home, changed) The areas | "Orders" is the first, with its sentence |
| P17 | (`addresses.test.ts`) `/admin/orders` and `/admin/orders/<number>` | Built on the server for every visit, each with its title, and the calls of each page |

## In a real browser (`admin-orders.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper places one order online and one in cash; an admin opens "Orders" from the menu and searches the cash order's number | One row, with "Confirmed" and the payment to collect; `look()` finds nothing wrong |
| B2 | The admin opens it | The heading, the lines, "What it costs", "Deliver to" with the phone, and "What happened" with "Placed" by the shopper; no button; `look()` |
| B3 | From the order to the account, and from the account to its orders | The account's page; "Orders of this account" lists both orders, the newest first, under "The orders of" the account; `look()` |
| B4 | Under the account's filter, the status "Confirmed" and the oldest first, sent with the form | The address keeps the account; the cash order, and not the online one, which waits for its payment |
| B5 | A shopper opens `/admin/orders` and the order's page | "We could not find this page", and neither the number nor the name of the order; the order's page answers 404, and the list 200, because its loading boxes are sent before the API refuses (as on `/account/orders`, #136) |

## What a failure of each part gives

| Part | What the admin gets |
|---|---|
| The database | The page "Something went wrong on our side", with the reference and "Try again" |
| The names of accounts (identity) | The same page: the list of one account and the page of an order need the names, and say so rather than show an id |
| A filter in the address that the API refuses | "We could not find this page" |

## Reachability of each new write

There is none: both addresses only read.
The migration adds one index and no table, and the migrations from empty run it in every integration test.

## Not covered, and why

- **Which index the database chooses.** PostgreSQL reads a small table whole rather than through an index, so a test of the plan would fail or pass by the size of the test database, not by the code.
  The design names the index; a later ticket with many orders can measure them.
- **Firefox, Linux and Windows,** as for every page so far.

## Seen failing

87 mistakes were planted in the code one after another, to see that a test fails for each: 40 in the API and 47 in the website.
Each run began with the code as it is, which no test refused.

**The API** (`AdminOrdersTest`, `AdminOrdersStayBehindTheAdminDoorTest`, `OrderHistoryTest`, `WhoMayCallWhatTest`): 39 of 40 were noticed.

- The number: the whole number only, capitals only, `LIKE` instead of `strpos`, spaces kept, 200 letters allowed (L4, L6, L8, L10).
- Each filter left out, and `OR` instead of `AND` (L3 to L7).
- India days: from after midnight, until midnight included, days in UTC, the last day not counted (L5, and most tests, which name their own days).
- Order and pages: always the newest or the oldest first, ties by chance or the other way, pages that overlap, page 2 that is page 1, the size ignored, pages of 20, the oldest first by default, a size of 1000 and a page of 100000 allowed (L2, L9 to L11).
- Counts and lines: the count of the page instead of all, one line for every order, the last line as the first, the pages counted down (L1, L9, L11).
- One order: no coupon read or shown, no note, nobody who made a move, the newest move first, another shopper's id, an unknown number as a failure of the shop (D1 to D4, D6).
- **Not noticed, and equivalent:** the last `ORDER BY` of the list taken away.
  The page arrives sorted from the part of the query that chooses it, and PostgreSQL keeps that order in every plan of this query, so no test can tell.
  The line stays, because only it promises the order.

Writing these mistakes showed that no list test had an order with several lines, so "the last line as the first" and "one line for every order" could not have been noticed.
L1's second test was written then, before the run, with an order that keeps its lines in the database from the last to the first.

**The website** (the pages and words of orders, the account page, the history's words, the admin home, the shopper's pages of an order): 45 of 47 were noticed.

- The payment's words, who made a move, the addresses of orders and the words of each filter (W1 to W3).
- Each filter not asked of the API, the names asked always or of the wrong account, the empty state with filters, the account lost by the form or kept by "Show every order", the order of the list always said to be the newest first, a row without its brand, its payment, its items or "and 1 more product", pages that lose the filters (P1 to P9).
- The page of one order: admins or the shopper not named, names asked twice, a link to another account, the account unnamed, no note, no coupon, the shopper's heading, the history of changes of the account instead of the order, the promise of the fewest days twice (P10, P11).
- Elsewhere: the coupon never named, admins' heading on the shopper's pages, no "Orders of this account", no link from the history of changes, "Orders" not first (P14 to P16, and the tests of #135 and #136).
- **Not noticed, and equivalent:** the name of the account taken from the first name of the answer instead of by its id, and the names asked for every mover instead of admins only.
  The list asks for one id, and the API answers only the ids asked; a shopper's move is the order's own shopper, whose id is asked anyway.

**In a real browser** (`admin-orders.spec.ts`, on a phone, an iPhone and a laptop), the first run found what no component test could: the number of each order in the list, and the account on the order's page, were links 20 pixels high, and a link that stands on its own needs 44 for a thumb.
They stand alone now.
