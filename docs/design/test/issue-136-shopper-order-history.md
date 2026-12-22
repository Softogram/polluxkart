# Test plan: E12-07 The history of orders, and the page of one order, for shoppers

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed in the full check of #136.**
Ticket: #136 (E12-07).
Design: [../low-level/issue-136-shopper-order-history.md](../low-level/issue-136-shopper-order-history.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would, through every filter.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending its number.
- **Tie:** two orders placed at the same moment, which only the id can put in order.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly, with the order's own row.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `api/app/src/test/java/com/polluxkart/order/internal/OrderHistoryTest.java`, the changed `order/OrderConfirmationTest.java` and `order/internal/OrderEmailsTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` in `api/` |
| Component | `web/src/lib/orders.test.ts`, the pages' tests under `web/src/app/(shop)/(account)/account/orders/`, the confirmation page's tests, the account page's test, and the pages built on the server in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/order-history.spec.ts`, and `order-confirmation.spec.ts`, whose email now leads to the order's page | `make ci-e2e` |

`make ci` runs them all.

The integration tests write most orders straight into the database as placing does (`OrderWalk`, #146), because a shopper may have only two open orders in cash and every order through checkout needs stock and a cart.
Each is of a real account of the test, with its line and its first row of history, and `OrderStates.move` walks it on.
H8 and D1 place their orders through `POST /api/v1/orders`, as the checkout page does.

## The list: `GET /api/v1/orders` (`OrderHistoryTest`)

| Id | Case | Expected |
|---|---|---|
| H1 | Shopper A has three orders, shopper B two | A's list holds exactly A's three numbers, the newest first, and B's exactly B's two; each item has the fields `number`, `placedAt`, `status`, `units`, `totalPaise`, `lines` and `first`, and no other; `page` 1, `size` 10, `totalItems` 3, `totalPages` 1 |
| H2 | One shopper with 23 orders, a few seconds apart | Pages 1, 2 and 3 hold 10, 10 and 3; together every order once, in the order of time; `totalItems` 23 and `totalPages` 3 on each page |
| H3 | Twelve orders of one moment, read five at a time, twice | Every order once over three pages, the larger id first (as PostgreSQL orders a `uuid`), and the same pages on the second read |
| H4 | A page behind the last one, and a shopper with no order | 200 with no items, `totalItems` 3 and `totalPages` 1; and no items, 0 and 0 |
| H5 | `page` 0, -1, `abc`, 10001; `size` 0, 101, `abc` | 400 `validation_failed` for each; `size` 100 answers 200 |
| H6 | A page of a shopper with 2 orders, and the first and the last page of a shopper with 25 | One query in the schema `orders` for each, and no query of another schema |
| H7 | Somebody signed out | 401 `unauthenticated` |
| H8 | An order of three lines through checkout | `lines` 3, `units` and `totalPaise` equal to the order's row, `first` the first line of the cart with its picture; after the product is renamed, `first` still names it as it was bought |
| H9 | An online order that was cancelled | In the list, with `CANCELLED` |

## One order: `GET /api/v1/orders/{number}`

| Id | Case | Expected |
|---|---|---|
| C1 | (`OrderConfirmationTest`, changed) The fields of the answer | Those of #135, then `paymentStatus` and `history`, and no other |
| C4 | (unchanged) Shopper B reads shopper A's number | 404 `order_not_found`, the body of a number that no order has, and none of A's data |
| C8 | (changed) An order of one line and one move, and one of three lines | Three queries in the schema `orders` for each |
| D1 | (`OrderHistoryTest`) A cash order placed through checkout | `paymentStatus` `COD_PENDING`, and one step: `from` null, `to` `CONFIRMED`, `at` the moment of placing; a step has the fields `from`, `to` and `at`, and no note or name of who moved it |
| D2 | An order paid in cash, walked to `SHIPPED` by an admin with a note | Three steps, oldest first: null to `CONFIRMED`, `CONFIRMED` to `PACKED`, `PACKED` to `SHIPPED`; the note of the moves is nowhere in the answer |
| D3 | An order waiting for its payment, walked to `CONFIRMED` | Two steps, null to `PENDING_PAYMENT` and `PENDING_PAYMENT` to `CONFIRMED`; `paymentStatus` equal to the order's row |
| D4 | Shopper B reads A's walked order | 404, and none of A's steps |
| D5 | Two moves of one moment, the second written with the moment of the first | Both, read three times, in the order they were written: `at`, then the id of the row, which PostgreSQL makes from the time |

## The email (`OrderEmailsTest`, changed)

| Id | Case | Expected |
|---|---|---|
| E1 | A cash order is placed through the API | The text ends with the address of the order's page, `/account/orders/<number>` |

## The access sweep (`WhoMayCallWhatTest`)

| Id | Case | Expected |
|---|---|---|
| W1 | `GET /api/v1/orders` | In the list for whoever is signed in: 401 for a stranger, never 403 or 500 for anybody |

## The words (`orders.test.ts`)

| Id | Case | Expected |
|---|---|---|
| T1 | Every status | Its word and its sentence of the design; the days of the order in the sentences of `CONFIRMED`, `PACKED` and `SHIPPED`, and in no other |
| T2 | `paymentOf` for every way and payment status that the database allows, and `COD_PENDING` for every status | The sentence of the design; cash to pay only at `CONFIRMED`, `PACKED` and `SHIPPED`, with the order's total |
| T3 | `stepOf` | "Placed" for the first row, "Paid" from `PENDING_PAYMENT` to `CONFIRMED`, "Return not accepted" from `RETURN_REQUESTED` to `DELIVERED`, otherwise the word of the status |
| T4 | `moreLinesOf` and the address of a page of the list | Nothing for one line, "and 1 more product", "and 3 more products"; `/account/orders` for page 1, `/account/orders?page=2` |
| T5 | No sentence holds a code such as `PENDING_PAYMENT` or a word in capitals | None |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| P1 | The list reads once on the server with the visitor's cookie | One `GET /api/v1/orders` with `page` 1, and `page` 2 for `?page=2` |
| P2 | A list of two orders | Each row: "Order PK2612-00042" as a link to `/account/orders/PK2612-00042`, the day, the badge's word, the first line's brand and name with its choices, "and 1 more product", the items and the total |
| P3 | A list of 23 orders on page 2 | "Previous page" to `/account/orders`, "Page 2 of 3", "Next page" to `?page=3` |
| P4 | No order | "You have no orders yet" and "Go shopping" |
| P5 | A page behind the last | "There is no page 7 of your orders", and a link to `/account/orders` |
| P6 | The API answers 503, 401 and 400 | The failure with its reference; sign in and back to the same page of the list; "not found" |
| P7 | The loading state | Boxes and "Loading your orders" for a screen reader |
| P8 | The order's page reads the order once | One `GET /api/v1/orders/{number}` for the number of the address |
| P9 | A cash order on its way | "Order PK2612-00042", the badge "Confirmed", "We are getting it ready. It comes in 2 to 4 days from the day of the order.", "Placed on ...", "Cash on Delivery: you pay ₹X when the parcel comes." |
| P10 | A shipped order with three steps | "What happened" lists "Placed on ...", "Packed on ...", "Shipped on ...", oldest first |
| P11 | A cancelled cash order | "This order is cancelled.", "Cash on Delivery." and nothing about paying cash or days |
| P12 | The lines, the sums and the address | As on the confirmation page, from the same component; no link to a product |
| P13 | The API answers 404, 401 and 503 | The page "not found", sign in and back to the order's page, and the failure with its reference |
| P14 | The account page | "Your orders" is its first link, to `/account/orders` |
| P15 | The confirmation page | A link "All your orders" to `/account/orders`, and the rest as #135 tested it |

## In a real browser (`order-history.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper places an order in cash and one online, then opens "Your orders" from the account page | Both, the newest first, with the badges "Waiting for payment" and "Confirmed", and nothing wrong on the page (`look()`) |
| B2 | They open the cash order | Its page with the heading, the badge, the payment sentence, "Placed on ...", the lines and the total, and nothing wrong on it |
| B3 | "All your orders" | Back on the list |
| B4 | Another shopper opens the address of the order, and their own list | The page "not found" with status 404; "You have no orders yet" |
| B5 | A signed-out visitor opens the list | The page to sign in, and the list after signing in |
| B6 | (`order-confirmation.spec.ts`) The email's button, signed out | Sign in, then the order's page `/account/orders/<number>` |

## What a failure of each part gives

| Part | Fails | What the shopper gets |
|---|---|---|
| The database, while a page reads | No answer | The failure with its reference, and "Try again" |
| The API, while the website builds a page | No answer | The failure that says the shop is not available just now, with its reference |

The list and the page read the order service only, so no other service can fail them.

## Reachability of each new write

There is none: #136 only reads.
The email's new address is written by the existing listener, which E1 reaches through `POST /api/v1/orders`.

## Not covered, and why

- **The links between pages of the list in a real browser:** a browser test would need eleven orders, and a shopper may hold only two open orders in cash. P3 checks the links, and H2 and H3 the pages themselves.
- **Moves made by real admins and couriers:** no address makes a move yet (#147, #149); D2 and D3 make them with `OrderStates.move`, as those tickets will.
- **Cancelling, paying, returns, tracking and invoices on the order's page:** not built (#137, E13, #151, #149, #156).
- **Re-order:** #356.
