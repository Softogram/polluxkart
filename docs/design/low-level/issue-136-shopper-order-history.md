# E12-07 The history of orders, and the page of one order, for shoppers

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/order/` and `web/src/app/(shop)/(account)/account/orders/`.**
Ticket: #136 (E12-07), part of epic #22.
Test plan: [../test/issue-136-shopper-order-history.md](../test/issue-136-shopper-order-history.md)

## Words used below

- **Order history:** the list of a shopper's own orders, at `/account/orders`, the newest first.
- **The order's page:** the page of one order, at `/account/orders/<number>`, which a shopper can open again at any time.
  The confirmation page of #135, `/orders/<number>/confirmation`, stays the page right after "Place order".
- **Status:** where the goods of an order are, such as `CONFIRMED` or `SHIPPED` (#146).
- **Payment status:** where the money of an order is, such as `COD_PENDING` (cash still to be paid) or `CAPTURED` (paid online).
- **History of statuses:** every move of an order, with when it happened, from the table `orders.order_status_history` (#133, #146).
- **Page of a list:** a part of a long list, here ten orders, asked for with `?page=2`.
- **Stable order:** a sort that gives every row one place, also when two rows have the same time, so that a row never shows on two pages or on none.
  Here the newest order first, and between two orders of the same moment, the larger id first.
- **IDOR (insecure direct object reference):** reading somebody else's data by sending its number.
  Order numbers follow each other, so anybody can guess the next one.
- **Query:** one statement that the API sends to the database.
- **Snapshot:** a copy of something as it was at one moment, kept with the order (#133).

## What was already decided before this document

- **A shopper sees and acts only on their own orders**, and "not yours" answers exactly like "does not exist" ([order](../../services/order/README.md), "Ownership", built for one order in #135).
- **An order keeps everything it shows** (#133): its lines with names, choices, pictures and prices, every amount, the address and the promised days.
  Nothing here reads catalog, the cart or the address book.
- **Every amount comes from the API, and the website adds nothing up** ([polluxkart-commerce](../../../.claude/skills/polluxkart-commerce/SKILL.md)).
- **Days, never a date** (#131).
- **A status badge always carries a word, never colour alone** ([polluxkart-design](../../../.claude/skills/polluxkart-design/SKILL.md)).
- **Lists use `?page=1&size=...`, at most 100 on a page, in a stable order that ends in the id** ([polluxkart-http-api](../../../.claude/skills/polluxkart-http-api/SKILL.md)).
- **Pages of one shopper are built for every visit, never kept, and not for search engines** (`X-Robots-Tag: noindex` for `/account` in `web/next.config.ts`).
- **Payments online (E13), tracking links (#149), invoices (#156), cancelling (#137) and returns (#151) are not built yet.**
  So this page shows none of them, and each joins with its own ticket (below).

## Why

Today a shopper sees one order once, at `/orders/<number>/confirmation`, and can find it again only through its email.
There is no list of their orders, and nothing says what happened to an order after it was placed.
The first version had a history of orders ([parity checklist](../../legacy/parity-checklist.md), "Order history"), so the rebuild needs one.

## The change

### The list of a shopper's orders: `GET /api/v1/orders?page=1&size=10`

For a signed-in shopper, who gets their own orders only.

```json
{
  "items": [
    { "number": "PK2612-00042", "placedAt": "2026-12-22T10:15:00Z", "status": "CONFIRMED", "units": 3,
      "totalPaise": 6004700, "lines": 2,
      "first": { "name": "Galaxy A56", "brand": "Samsung", "choices": "Black, 128 GB",
                 "picture": { "files": [], "alt": "" } } }
  ],
  "page": 1, "size": 10, "totalItems": 1, "totalPages": 1
}
```

- **The shopper is in the query:** `WHERE user_id = :shopper`, from the session, never from the request.
  So the list of another shopper cannot be asked for at all.
- **The order is stable:** `ORDER BY placed_at DESC, id DESC`.
  Two orders of the same moment keep their places, so each order stands on exactly one page.
- **`page` counts from 1, at most 10,000. `size` is 1 to 100, and 10 when it is not given.**
  Anything else answers 400 `validation_failed`.
- **A page behind the last one** answers with no items, and with the true `totalItems` and `totalPages`, so the website can lead back.
- **One query, however many orders a shopper has.**
  One statement counts the shopper's orders, takes the ten of the page, and for each the number of its lines and its first line, so the count and the page come from one snapshot of the database and always agree.
  The index `orders_of_a_shopper (user_id, placed_at DESC)` of #133 finds a shopper's orders.
- **Every order is in the list, also an online order that was never paid and is cancelled.**
  An order that disappears from a list worries a shopper more than one that says "Cancelled".
- `ShopperOrders.list(shopper, page, size)` in `order.internal` does it, from `OrderBook.listedFor(shopper, size, skipped)`, and `OrderController.listOwnOrders` turns it into the answer.

### One order: `GET /api/v1/orders/{number}`, with two more fields

Built in #135, with the owner in the query.
#136 adds:

- **`paymentStatus`:** one of `AWAITING`, `CAPTURED`, `FAILED`, `COD_PENDING`, `COD_COLLECTED`, `REFUND_PENDING` and `REFUNDED`.
- **`history`:** every move of the order, the oldest first, each with `from` (null for the first), `to` and `at`.
  It holds no note and no name of who moved it: an admin's note is for the shop, and the shopper needs to know what happened, not who pressed what.

So it reads with three queries, the order, its lines and its history, however many lines and moves it has.
The answer only gains fields, so a website built against the old answer goes on working.

### Words for every status

One table in `web/src/lib/orders.ts`, `STATUSES`, with a word for the badge and a sentence for the order's page.
TypeScript refuses a status without its words, so a status that a later ticket adds cannot show as a code.

| Status | Badge | Sentence on the order's page |
|---|---|---|
| `PENDING_PAYMENT` | Waiting for payment | When your payment is through, we send you an email. |
| `CONFIRMED` | Confirmed | We are getting it ready. It comes in 2 to 4 days from the day of the order. |
| `PACKED` | Packed | It is packed and leaves us soon. It comes in 2 to 4 days from the day of the order. |
| `SHIPPED` | Shipped | It is on its way to you. It comes in 2 to 4 days from the day of the order. |
| `DELIVERED` | Delivered | It was delivered. |
| `RTO` | Back with us | The courier could not deliver it and brought it back to us. |
| `RETURN_REQUESTED` | Return requested | You asked to return it, and we are looking at your request. |
| `RETURNED` | Returned | We have it back. |
| `CANCELLED` | Cancelled | This order is cancelled. |

The days are the order's own, `fewestDays` and `mostDays`, written by `daysOf` as the checkout writes them.
"From the day of the order" keeps the promise true on a page that is opened a week later, without making it a date.

The badge kinds use only readable pairs: `warning` for a payment that waits, `secondary` for an order on its way, `success` (a green dot beside dark text) for delivered, and `outline` for the rest.
None of the faint pairs of #48 is used.

### Words for the payment

`paymentOf(order)` gives one sentence from the way of paying and the payment status, and it knows whether the parcel is still to come:

| Way | Payment status | Sentence |
|---|---|---|
| Online | `AWAITING` | Online, not paid yet. |
| Online | `CAPTURED` | Paid online. |
| Online | `FAILED` | Online, the payment did not go through. |
| Online | `REFUND_PENDING` | Paid online. The refund has started. |
| Online | `REFUNDED` | Paid online, and refunded. |
| Cash | `COD_PENDING`, parcel still to come | Cash on Delivery: you pay ₹60,047 when the parcel comes. |
| Cash | `COD_PENDING`, any other status | Cash on Delivery. |
| Cash | `COD_COLLECTED` | Paid in cash on delivery. |
| Cash | `REFUND_PENDING` | Paid in cash. The refund has started. |
| Cash | `REFUNDED` | Paid in cash, and refunded. |

The parcel is still to come at `CONFIRMED`, `PACKED` and `SHIPPED`, as on the confirmation page.
So a cancelled cash order never asks for cash.
The database allows no other pair of a way and a status (`orders_status_fits_payment`, #133), and a test of every pair checks the table.

### Words for each step of the history

`stepOf(step)` names a move by where it went, and by where it came from where that matters:

| Move | Words |
|---|---|
| The first row, from nothing | Placed |
| `PENDING_PAYMENT` to `CONFIRMED` | Paid |
| `RETURN_REQUESTED` to `DELIVERED` | Return not accepted |
| Any other, to a status | The badge's word of that status, such as "Shipped" |

Each step stands with its day in India, such as "Shipped on 24 December 2026", the oldest first.

### The list page: `/account/orders`

- **Each order** is a row with its number as the link to its page ("Order PK2612-00042"), the day it was placed, the badge of its status, the picture and name of its first line with "and 1 more product" or "and 3 more products" when it has more lines, the count of items and the total.
- **Ten orders on a page**, with `Pages` ("Previous page", "Page 2 of 5", "Next page") at the bottom, and the page in the address (`?page=2`), so the back button and a reload keep it.
  The first page has no `page` in its address.
- **The four states:**
  - Loading: `loading.tsx` shows boxes as large as the heading and the first rows.
    It stands in the route group `(list)`, so the order's page, which can be missing, has none above it (#164).
  - Empty: "You have no orders yet" and "Go shopping", to the front page.
  - No such page: a page behind the last one says "There is no page 7 of your orders" and leads to the first page.
    It is no "Nothing matches your filters", because the list has no filters.
  - Failed: `PageFailed`, with the sentence, "Try again" and the reference; a signed-out visitor goes to sign in, and comes back to the same page of the list.
- **No filter and no search.**
  A shopper of one shop has few orders, and ten on a page in the order of time find any of them in a few presses.
  A filter can join when shoppers ask for one.

### The order's page: `/account/orders/<number>`

- **The heading** is "Order PK2612-00042", with the badge of its status beside it.
  The tab's title is "One of your orders", apart from the confirmation page's "Your order".
- **Then where it stands:** the sentence of its status, "Placed on 22 December 2026", and the sentence of the payment.
- **What happened:** the steps of the history, the oldest first, each with its day.
- **Then the order as it was placed,** the same three parts as the confirmation page, from one component: what was ordered (picture, brand, name with choices, "Quantity 2 at ₹29,999 each" and the amount), what it costs (the items, a discount when there is one, delivery, the Cash on Delivery fee when there is one, the total, and "Inclusive of GST: ..."), and where it goes.
  `OrderParts.tsx` in `web/src/components/orders/` holds them, and the confirmation page uses the same component, so both pages say the same.
- **What leads on:** "All your orders", back to the list.
- **Who sees what,** as on the confirmation page: a signed-out visitor goes to sign in and comes back; another shopper and a number that does not exist get the page "not found" with status 404, with none of the order.
  There is no `loading.tsx` above the page, so a missing order never answers with status 200 first.
- **A line has no link to its product,** as on the confirmation page: the order shows what was bought, not what is sold today.

### Other changes

- **"Your orders" is the first link of `/account`**, the page that the header's account link leads to.
- **The confirmation page** leads to "All your orders" too, beside "Go on shopping".
- **The email of an order leads to the order's page,** `/account/orders/<number>` (`ShownOrder.page()`), no longer to the confirmation page.
  The email is read later, often days later, when "Thank you, your order is placed" is no longer the news, and the order's page has its history.

## Edge cases

| Situation | What happens |
|---|---|
| A shopper with no order | The list says "You have no orders yet" |
| A shopper with 23 orders | Pages 1 and 2 have ten each, page 3 has three, and no order is on two pages |
| Two orders of one shopper at the same moment | The one with the larger id comes first, on every read |
| A new order is placed while the shopper is on page 2 | Page 2 begins one order later on its next read; the list is newest first, and nothing stands still while it grows |
| `?page=7` with two pages | "There is no page 7 of your orders", and a link to the first page |
| `?page=0`, `?page=abc`, `?size=101` | The API answers 400 `validation_failed`, and the website shows "not found" |
| `?page=abc` or `?page=1.5` on the website | The page shows "not found" without asking the API. The list has a loading state above it, so the answer streams with status 200, and the account's pages are out of search engines anyway |
| Shopper B opens shopper A's order's page | The page "not found", status 404, and none of A's order |
| Shopper B asks for the list | Only B's own orders, because the list has no parameter that names a shopper |
| A signed-out visitor opens the list or an order, also from the email | Sign in, then back to the same page |
| A product is renamed or archived after the order | The list and the page show it as it was bought |
| An online order that was never paid, and is cancelled | In the list, with "Cancelled", and its page says so; nothing asks for a payment |
| A cash order is cancelled | "Cash on Delivery." and nothing about paying cash |
| A status that a later ticket adds | TypeScript refuses the build until it has its words |
| The database does not answer | The failure with its reference, and "Try again" |

## Questions on the ticket, and how they were settled

The ticket asked six questions.
None of them touches money or the law, or changes what the shop is, so all six are delegated choices ([decisions.md](../../platform/decisions.md), "The history of orders and the page of one order (2026-12-22)").

1. **The words for each status:** the table above, short words for the badge and one sentence for the page.
   Also possible: the words of the first version, which showed the codes in capitals.
2. **Which orders the list shows:** all of them, also unpaid online orders that were cancelled.
   Also possible: hiding cancelled ones, which would make an order disappear without a word.
3. **How many on a page, and any filter:** ten, in the order of time, without a filter or a search.
   Also possible: 20 or 24 like the catalog; an order's row is taller than a product's card on a phone.
4. **Re-order from a past order:** not in #136.
   The ticket's scope leaves it out unless the owner adds it, and the parity checklist allows a line to drop only when the owner says so in writing.
   So the line stays open there, with a note, and #356 (E12-09) builds it, or the owner drops it.
5. **The history of statuses:** every step with its day, because each step is a moment that a shopper asks about ("when was it shipped?").
   Also possible: only the current status and the day of the order.
6. **The GST on the page:** the one sentence of the confirmation page and the checkout, "Inclusive of GST: CGST ₹X and SGST ₹Y.", from `gstNote`.
   The taxable value and the rate of each line belong to the GST invoice (#156).

Settled while building it, also delegated:

7. **The address of the order's page** is `/account/orders/<number>`, under the account, as the skill `polluxkart-frontend` planned the account pages.
8. **The email leads to the order's page,** no longer to the confirmation page.
9. **No action yet:** the answer has no flags such as "may be cancelled", because no action exists.
   Each ticket that builds one adds its flag to the answer and its button to the page, so the page never decides from its own rules.

## What later tickets must do

- **#137, cancelling:** add `cancellable` to the answer of one order, from the rule of the order service, and the button on the order's page.
  The words for a cancelled order may then say who cancelled it.
  Built (#137, 2026-12-24) as "Cancel order" under "Buy again": [issue-137-shopper-cancels-before-packing.md](issue-137-shopper-cancels-before-packing.md).
  The words do not say who cancelled yet.
- **E13 (#138 to #144), paying online:** add `payable` to the answer for an order that waits for its payment, and the button "Pay now" on the order's page and on the confirmation page.
- **#145, refunds:** the payment words for `REFUND_PENDING` and `REFUNDED` stand already; add the amount and the day if the refund has them.
- **#149, packing and shipping:** add the shipment, the courier's name, the tracking number and the link of `ShippingProvider.tracking`, to the answer of one order, and show them on the order's page under "What happened".
  The list may show "Shipped" with nothing more.
- **#151, returns:** add `returnable` and the button to ask for a return.
- **#156, the invoice:** add the address of the invoice to the answer of one order, and a link "Download the GST invoice" on the order's page.
  Built (2026-12-25) as the invoice's number in the answer and a button on the page: [issue-156-invoice-pdf-download.md](issue-156-invoice-pdf-download.md).
- **#147, orders in admin:** reads orders through `/api/v1/admin/orders`, never through these addresses.
- **The new name of the shop (#352):** these pages name no shop; nothing to change.
- **#356, buying again:** puts the lines of a past order that are still on sale into the cart, at today's prices, with the cart's notices of a changed price (#127).

## What is cut

- Cancelling, paying, returning and downloading an invoice from the order's page (#137, E13, #151, #156).
- Tracking links (#149).
- Re-order (#356).
- A filter or a search of orders.
- Admin screens of orders (#147).
