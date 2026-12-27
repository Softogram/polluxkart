# Test plan: E12-06 The page after "Place order", and the email of a placed order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22), every row passed in the full check of #135.**
Ticket: #135 (E12-06).
Design: [../low-level/issue-135-order-confirmation.md](../low-level/issue-135-order-confirmation.md)

## Words used below

- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with the stand-in for the API (`standInApi()`) in place of the real one.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **Outbox row:** one email that waits in `notification.email_outbox`, known by its dedupe key.
- **Round:** one go of a race test with fresh data; a race is run over several rounds, because one round can pass by luck.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending its number.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Every amount is compared as a whole number of paise, exactly.
An email is read back from its outbox row and opened with the shop's own key, so a test sees exactly what will be sent.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `api/notification/src/test/java/com/polluxkart/notification/internal/FormatsTest.java`, `EmailTemplatesTest.java`; `api/shared-kernel/src/test/java/com/polluxkart/shared/IndianStateTest.java` | `./mvnw -B test -pl notification,shared-kernel -am` in `api/` |
| Integration | `api/app/src/test/java/com/polluxkart/order/OrderConfirmationTest.java`, `order/internal/OrderEmailsTest.java`, and the sweep of `WhoMayCallWhatTest` | `./mvnw -B test -pl app -am` |
| Component | the page's `page.test.tsx` and `Confirmation.test.tsx` under `web/src/app/(shop)/(store)/orders/[number]/confirmation/`, the checkout's `Checkout.test.tsx`, `web/src/lib/checkout.test.ts`, `web/src/lib/format.test.ts`, `web/src/lib/orders.test.ts`, and the pages built on the server in `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/order-confirmation.spec.ts`, and `checkout.spec.ts` and `cash-on-delivery.spec.ts`, which now follow the shopper onto the order's page | `make ci-e2e` |

`make ci` runs them all.

## How amounts and the rest are written (`FormatsTest`, `IndianStateTest`)

| Id | Case | Expected |
|---|---|---|
| F1 | `money` of 0, 1, 99, 100, 99900, 100000, 2999900, 12999950, 10000000, 1000000000 and 99999999999 paise | `₹0`, `₹0.01`, `₹0.99`, `₹1`, `₹999`, `₹1,000`, `₹29,999`, `₹1,29,999.50`, `₹1,00,000`, `₹1,00,00,000`, `₹99,99,99,999.99`. The same table stands in the website's `format.test.ts` |
| F2 | `days` of 1 and 1, 3 and 3, 2 and 4 | "1 day", "3 days", "2 to 4 days", as the website's `daysOf` |
| F3 | `items` of 1 and 3 | "1 item", "3 items" |
| F4 | `phone` of 9876543210 | "98765 43210" |
| F5 | `inWords` of every state | The name in the website's list `STATES` of `web/src/lib/address.ts`, read from that file, for each state and no other |

## The emails as they are written (`EmailTemplatesTest`)

| Id | Case | Expected |
|---|---|---|
| T1 | An order placed in cash, with a fee for cash, inside the shop's state | The whole text exactly as the design shows it, the fee as its own line, CGST and SGST |
| T2 | The same order paid online and confirmed | Subject "We have your payment for order PK2612-00042", "We have your payment of ₹X for order PK2612-00042." and no sentence about cash |
| T3 | An order to another state with a discount and a delivery fee | "Discount: -₹X", "Delivery: ₹Y" and "Inclusive of GST: IGST ₹Z." |
| T4 | A name, a product, choices and an address line with `<script>`, quotes, a line break and `${7 * 7}` | Text in the HTML, never a tag; the subject has one line; nothing works out 49 |
| T5 | Every email looks like ours, including the two new ones | The layout, one heading, links only to the shop, only the theme's colours, nothing loaded, the footer |

## Reading one order (`OrderConfirmationTest`)

A shopper with a cart, a saved address in Uttar Pradesh, pincodes from 380000, and a delivery area of 2 to 4 days with cash.

| Id | Case | Expected |
|---|---|---|
| C1 | The shopper reads the order they just placed in cash | 200, the fields of the design and no other, every amount equal to the order's row, the lines in the order of the cart with their pictures, the address with its district, 2 and 4 days |
| C2 | The same with a fee for cash of ₹49 | `cashFeePaise` 4900, and the total holds it. The rule is put back afterwards |
| C3 | An order paid online | `PENDING_PAYMENT`, `cashFeePaise` 0 |
| C4 | Shopper B reads shopper A's number | 404 `order_not_found`, the same body as for a number that does not exist (without the request id), and none of A's number, name, address or products |
| C5 | Somebody signed out reads it | 401 `unauthenticated` |
| C6 | A number that is no order number, `abc` | 404 `order_not_found` |
| C7 | The product is renamed after the order | The answer still names it as it was bought |
| C8 | An order of one line and one of three | Two queries in the schema `orders` for each, and no query of another schema |

## The emails of an order (`OrderEmailsTest`)

The real outbox, with the job that sends switched off as in every test, so each email waits with its text.
The same shop as above, with pincodes from 390000.
E5 and E6 call the listener itself, built from the shop's own parts, because the shop's copy runs later on another thread.

| Id | Case | Expected |
|---|---|---|
| E1 | A cash order is placed through the API | One row `order.order_placed/<id>`, template `order-placed`, to the shopper's own address, the subject with the number, and the text with each line, the total, the address and the days |
| E2 | Another shopper placed an order just before | The email of each holds its own number, lines and address, and none of the other's |
| E3 | An order paid online is placed | No row of the order once its listeners are done |
| E4 | The event of a cash order comes again | Still one row, and the log line `email_repeated` |
| E5 | The listener runs for one order ten times at once, five rounds | One row in each round |
| E6 | An online order moves to `CONFIRMED` by the shop (as E13 will do it) | One row `order.payment_confirmed/<id>` with the subject of a payment; a second delivery of its event adds none |
| E7 | A fee for cash | Its own line, "Cash on Delivery fee: ₹49", in the email |
| E8 | The logs of these flows | Neither the shopper's address nor their name, the address of delivery or a line of the email's text |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| P1 | The page reads the order once on the server, with the visitor's cookie | One `GET /api/v1/orders/{number}` for the number of the address |
| P2 | A cash order | "Thank you, your order is placed", "You pay ₹X in cash when the parcel comes.", "We deliver it in 2 to 4 days." and its number |
| P3 | An order that waits for its payment | "Your order waits for its payment" and no sentence about cash or days |
| P4 | A cancelled order, and one that is delivered, sent back or returned | "This order is cancelled", and no thanks; for the others no sentence about cash or days |
| P5 | A fee for cash, a discount, delivery free, and a fee of delivery | Each as its own line, "Free" for delivery that costs nothing |
| P6 | Inside the state and to another state | "Inclusive of GST: CGST ₹X and SGST ₹Y." and "Inclusive of GST: IGST ₹Z.", from `gstNote` |
| P7 | The lines | Brand, name and choices, "Quantity 2 at ₹29,999 each" and the amount; no link to a product |
| P8 | The API answers 404, 401 and 503 | The page "not found", sign in and back, and the failure with its reference |
| P9 | "Place order" in the checkout succeeds | The thank-you with "See your order", and the page opened anew at `/orders/<number>/confirmation` |
| P10 | The checkout's other sentences of the GST | Unchanged, now from `gstNote` |

## In a real browser (`order-confirmation.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A shopper places a cash order on the checkout page | The confirmation page, its heading, number, lines and total, and nothing wrong on it (`look()`) |
| B2 | The email of that order in the fake inbox | Its subject with the number, and its button leads to the page |
| B3 | The back button on the confirmation page | Not the checkout |
| B4 | Another shopper opens the address | The page "not found" with status 404 |
| B5 | A signed-out visitor opens it | The page to sign in, and the page of the order after signing in |

## What a failure of each part gives

| Part | Fails | What the shopper gets |
|---|---|---|
| The database, while the page reads | No answer | The failure with its reference, "Try again" |
| Identity, while the listener asks for the address | An exception | Nothing yet: the event is tried again, and the email is written once it works |
| The outbox | An exception | The same: tried again, one row in the end |
| The mail service | Down | The email waits in the outbox and is tried 30 times in 24 hours (#101) |

## Reachability of each new write

The only new write is the outbox row.
E1 places the order through `POST /api/v1/orders`, as the checkout page does, and reads the row back.
E6 makes the move through `OrderStates.move`, which E13 will call; nothing in the shop makes that move yet.

## Not covered, and why

- **The email in Gmail, Outlook and on an iPhone:** #89, with the real mail service.
- **A payment verified by Razorpay:** E13 builds it; E6 makes the same move of the order by hand.
- **The account deleted before the email:** no email, tested since #167 ([issue-167-account-deletion.md](issue-167-account-deletion.md), A2).
- **The support contacts:** not built yet (#171, E17).
