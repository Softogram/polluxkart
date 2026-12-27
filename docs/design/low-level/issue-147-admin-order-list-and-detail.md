# E14-02 Orders in admin: the list of all orders, and the page of one order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23), in `api/order/` and `web/src/app/admin/orders/`.**
Ticket: #147 (E14-02), part of epic #24.
Test plan: [../test/issue-147-admin-order-list-and-detail.md](../test/issue-147-admin-order-list-and-detail.md)

## Words used below

- **Admin:** somebody who runs the shop, signed in with a password and a code from an authenticator app (#97).
  Only an admin may open any address that begins with `/admin` on the website or `/api/v1/admin/` in the API.
- **Status:** where the goods of an order are, such as `CONFIRMED` or `SHIPPED` (#146).
- **Payment status:** where the money of an order is, such as `COD_PENDING` (cash still to be paid at the door) or `CAPTURED` (paid online).
- **Way to pay:** `ONLINE` with Razorpay, or `CASH_ON_DELIVERY`.
- **History of an order:** every move of its status, with when it happened, who made it, and a note where one was written (#146).
- **Mover:** whoever made a move: the shopper of the order, an admin, or the shop itself (a job, or a payment that came in).
- **Filter:** a condition that narrows a list, such as "only orders paid in cash".
- **Page of a list:** a part of a long list, here 50 orders, asked for with `?page=2`.
- **Stable order:** a sort that gives every row one place, also when two rows have the same time, so that a row never shows on two pages or on none.
- **Index:** a sorted copy of some columns that the database keeps, so that it can find rows in that order without reading the whole table.
- **Query:** one statement that the API sends to the database.
- **Personal data:** whatever tells who a person is or where they live: a name, a phone number, an address, an email address.
- **Second door:** another way to the same data, which needs the same guard as the first one ([polluxkart-security-checklist](../../../.claude/skills/polluxkart-security-checklist/SKILL.md)).

## What was already decided before this document

- **Every admin address lives under `/api/v1/admin/`**, and one rule guards the whole path: an admin who has entered the code ([polluxkart-http-api](../../../.claude/skills/polluxkart-http-api/SKILL.md), "Admin paths: one door").
  `WhoMayCallWhatTest` calls every address of the program as every kind of visitor, so a new admin address is covered by itself.
- **Answers name each field one by one**, and admins see only the personal data that a task needs ([polluxkart-security-checklist](../../../.claude/skills/polluxkart-security-checklist/SKILL.md)).
- **Lists use `?page=1&size=...`, at most 100 on a page, in a stable order that ends in the id** ([polluxkart-http-api](../../../.claude/skills/polluxkart-http-api/SKILL.md)).
- **Filters and the page live in the address of the page** ([polluxkart-frontend](../../../.claude/skills/polluxkart-frontend/SKILL.md)).
- **Badges carry a word, never colour alone, and labels name the task** ([polluxkart-design](../../../.claude/skills/polluxkart-design/SKILL.md)).
- **An order keeps everything that it shows** (#133): its lines, every amount, the address and the promised days.
  Nothing here reads catalog or the address book.
- **A shopper reads only their own orders,** through `/api/v1/orders` (#136).
  That code always names one shopper, and stays as it is: admins get their own class and their own addresses.
- **The moves of an order** are #146's, and the actions that make them (packing, shipping, delivering, cancelling, returns) are #149 and later tickets.
- **Payments (#138 to #144), refunds (#145), shipments (#149), invoices (#155, #156) and returns (#151) are not built.**
  So the page of one order shows none of them, not even as an empty box, and each joins it with its own ticket (below).

## Why

Today no admin page shows an order at all.
An order placed in cash waits to be packed, and nobody in the shop can see it, what it holds, or where it goes.
The first version had a list of orders with a search and a status filter, and a window with the order ([parity checklist](../../legacy/parity-checklist.md), "Orders: list, filter, update status, tracking number").
That list showed every shopper's name and phone number in its rows, and any signed-in user could change any order's status ([legacy audit](../../legacy/audit-2026-09.md), section 1.3).

Now an admin finds an order, opens it, and sees everything that is needed to pack it and send it.

## The change

### What an admin sees

| Where | Fields |
|---|---|
| In the list | The order's number, when it was placed, its status, the way to pay and the payment status, the name of its first product with "and 2 more products", how many items, and the total |
| On the page of one order | Everything of the shopper's own page (#136), and also: the coupon's code beside its discount, the fee for cash, who made each move of the history and its note, and a link to the shopper's account |

**The list names no person.**
Nobody needs a name, a phone number or an address to find an order or to see what waits to be packed.
Whoever packs and sends the parcel needs them, so they stand on the page of one order.
The first version showed the name and phone number of every shopper in every row of its list; one look over somebody's shoulder showed fifty of them.

**Never in any answer:** the shopper's email address, the id of the stock's reservation, an idempotency key, the tax of each line (the invoice's, #156), and anything of the payment provider.
The answers are records that name each field, and a test reads the keys of each answer and fails when one is added.

### Finding orders: `GET /api/v1/admin/orders`

```
GET /api/v1/admin/orders?number=00042&status=CONFIRMED&paymentMethod=CASH_ON_DELIVERY&paymentStatus=COD_PENDING
    &shopper=<id of an account>&from=2026-12-01&to=2026-12-31&sort=OLDEST&page=1&size=50
```

| Parameter | What it does |
|---|---|
| `number` | A part of the order's number, in any letters, at most 20. `00042`, `pk2612-00042` and `2612-000` all find `PK2612-00042`. It is a value for the database, never a part of the query, and `%` and `_` mean themselves |
| `status` | One status, such as `CONFIRMED` |
| `paymentMethod` | `ONLINE` or `CASH_ON_DELIVERY` |
| `paymentStatus` | One payment status, such as `COD_PENDING` |
| `shopper` | The id of one account: the orders of one shopper, for the link from the page of an account (#164) |
| `from`, `to` | The first and the last day, in India, both counted in full. A `to` before `from` finds nothing |
| `sort` | `NEWEST` (the default) or `OLDEST` first, by the moment of placing, and between two of one moment by the id |
| `page`, `size` | `page` counts from 1, at most 10,000. `size` is 1 to 100, and 50 when it is not given |

- **Every filter is optional, and all that are given must hold.**
- **Anything else answers 400 `validation_failed`:** an unknown status, a `number` of 21 letters, a `shopper` that is no id, a day that is no day, a page of 0, a size of 101.
- **The answer** is `{ "items": [...], "page": 1, "size": 50, "totalItems": 312, "totalPages": 7 }`, as every list of pages.
  A page behind the last one has no items, and the true `totalItems` and `totalPages`.
- **One query, however many orders there are and whatever the filters.**
  One statement counts the orders that match and takes the 50 of the page, with the number of lines of each and its first line, as the shopper's list of #136 does.
  So the count and the page come from one snapshot of the database and always agree.
- **The conditions are put together from the filters that were given, each with its own bound value**, as the audit log's search does (#165).
  No text that anybody typed ever becomes a part of the statement.
  The direction of the sort comes from the enum, not from the request.
- **One new index**, `orders_by_status (status, placed_at)` in `V20261223100000__orders_for_admins.sql`, for the daily view of one status, such as the confirmed orders that wait to be packed, which are few of all orders.
  An index on the time alone would save nothing: the answer counts every order that matches, so a list of all statuses reads each of them anyway.
  That, and the search of a part of a number, take milliseconds for the tens of thousands of orders that a family shop may reach.

Each item:

```json
{ "number": "PK2612-00042", "placedAt": "2026-12-22T10:15:00Z", "status": "CONFIRMED",
  "paymentMethod": "CASH_ON_DELIVERY", "paymentStatus": "COD_PENDING", "units": 3, "totalPaise": 6004700,
  "lines": 2, "first": { "name": "Galaxy A56", "brand": "Samsung", "choices": "Black, 128 GB" } }
```

No picture: an admin's table has compact rows, and the page of the order has the pictures.

### One order: `GET /api/v1/admin/orders/{number}`

```json
{ "number": "PK2612-00042", "placedAt": "...", "status": "CONFIRMED", "paymentMethod": "CASH_ON_DELIVERY",
  "paymentStatus": "COD_PENDING", "shopperId": "<id of the account>",
  "lines": [ { "name": "...", "brand": "...", "choices": "...", "picture": null, "quantity": 2,
               "unitPricePaise": 2999900, "amountPaise": 5999800 } ],
  "units": 3, "goodsPaise": 6499700, "couponCode": "DIWALI10", "discountPaise": 500000, "deliveryFeePaise": 0,
  "cashFeePaise": 5000, "totalPaise": 6004700, "supply": "WITHIN_STATE", "cgstPaise": 457835, "sgstPaise": 457835,
  "igstPaise": 0,
  "deliverTo": { "name": "Priya Sharma", "phone": "9876543210", "line1": "...", "line2": null, "landmark": null,
                 "city": "Lucknow", "state": "UTTAR_PRADESH", "pincode": "226001", "district": "Lucknow" },
  "fewestDays": 2, "mostDays": 4,
  "history": [ { "from": null, "to": "CONFIRMED", "at": "...", "by": "SHOPPER", "byId": "<id>", "note": null } ] }
```

- **The same fields as the shopper's own page**, with the same meaning, so the website can show both with one set of parts.
- **And four more:** `shopperId`, the account that placed it; `couponCode`, null for none; and in each step of the history `by` (`SHOPPER`, `ADMIN` or `SYSTEM`) with `byId`, the account of the shopper or the admin, null for the shop; and `note`, null for none.
  The shopper's page names nobody and shows no note, because an admin's note is for the shop (#136).
- **Three queries:** the order, its lines and its history, however many lines and moves it has.
- **An unknown number answers 404 `order_not_found`**, the code of the shopper's own page.
- **Nothing is read from identity.** The website asks for the names of the accounts with one call (below).

### The code

- `AdminOrders` in `order.internal`: `find(Filter, Sort, page, size)` and `one(number)`.
  It is a class of its own, beside `ShopperOrders`, and never asks for a shopper unless the filter names one.
- `OrdersForAdmins` in `order.internal.persistence`: the two reads.
  It shares the mapping of an order and its lines with `OrderBook`, so both pages say the same of one order.
- `AdminOrderController` in `order.internal.web`, at `/api/v1/admin/orders`.
- **A test of the code's shape** (`AdminOrdersStayBehindTheAdminDoorTest`, ArchUnit, a library that checks which class uses which) refuses any class but `AdminOrderController` that uses `AdminOrders`, and any class but `AdminOrders` that uses `OrdersForAdmins`.
  So a later controller for shoppers cannot read every order by mistake: that would be a second door to every shopper's address.

### The website: `/admin/orders`

In the menu of the admin area as "Orders", the first of all, because it is the daily work.

- **A sentence of what it is for,** then "Waiting to be packed, the oldest first" as a link: confirmed orders, the oldest first, `?status=CONFIRMED&sort=OLDEST`.
  An order paid online is confirmed once its payment is through, and an order in cash at once, so these are exactly the orders to pack, in the order in which they came.
- **A search form,** whose fields stand in the address: "Order number", "Status", "Way to pay", "Payment", "From", "Until" and "Order" ("The newest first" or "The oldest first").
  The orders of one account keep their filter when the form is sent again, as a hidden field.
- **"312 orders, the newest first"**, then a table with two columns, so that it fits a phone of 360 pixels:
  - "Order": the number as a link to its page, and the badge of its status; below it, the moment ("22 December 2026 at 3:45 pm"), and the payment in words; below that, the first product as it was sold, with "and 1 more product".
  - "Total", on the right: the total, and "3 items".
- **Pages of 50,** with "Previous page", "Page 2 of 7" and "Next page", in the address.
- **The orders of one account** say whose they are above the list: "The orders of Priya Sharma", with "Show every order".
  The name comes from `GET /api/v1/admin/users/names`, one call; a deleted account reads "an account that was deleted".
- **The four states:**
  - Loading: boxes as large as the list, with "Loading the orders" for screen readers, in the route group `(list)`, so the page of one order never has a loading state above it (#164).
  - Empty: "No order yet", "Orders show up here once shoppers place them".
  - No matches: "Nothing matches your filters", with each filter in words and a link without it, and "Clear filters".
  - Failed: the sentence of the error and its reference.
    A filter that the API refuses, such as `?status=LOST`, reads "We could not find this page", as on the accounts.

### The website: `/admin/orders/<number>`

- **The heading** "Order PK2612-00042", with the badge of its status.
- **A list of terms:** "Placed" (the moment), "Payment" (in words, below), "Promised" ("2 to 4 days from the day of the order"), and "Account", the shopper's name as a link to the page of their account, or "An account that was deleted".
- **"What was ordered"**, **"What it costs"** and **"Deliver to"**, the parts of the shopper's page (`OrderParts.tsx`), so both say the same of one order.
  "What it costs" names the coupon: "Discount, coupon DIWALI10".
  "Deliver to" holds the name, the address, the district and the phone number, as the parcel needs them.
- **"What happened"**: each step of the history, the oldest first, in the words of the shopper's page ("Placed", "Paid", "Packed"), with who made it ("by the shopper", "by Ramesh Kumar", "by the shop"), the moment, and the note on a line of its own.
- **Links:** "Everything done to this order", to the history of changes of this order (#165), and "Back to the orders".
- **No button.** Packing, shipping, delivering and cancelling are later tickets, and each adds its own (below).
- **An order that does not exist:** "We could not find this page", with status 404.

### Words for the payment, for admins

The shopper's words speak to "you", so admins have their own table, `paymentInWords` in `web/src/app/admin/orders/words.ts`:

| Way | Payment status | Words |
|---|---|---|
| Online | `AWAITING` | Online, not paid yet |
| Online | `CAPTURED` | Paid online |
| Online | `FAILED` | Online, the payment failed |
| Online | `REFUND_PENDING` | Paid online, the refund has started |
| Online | `REFUNDED` | Paid online, and refunded |
| Cash | `COD_PENDING`, parcel still to come | Cash on Delivery, ₹60,047 to collect |
| Cash | `COD_PENDING`, any other status | Cash on Delivery, nothing collected |
| Cash | `COD_COLLECTED` | Cash on Delivery, collected |
| Cash | `REFUND_PENDING` | Paid in cash, the refund has started |
| Cash | `REFUNDED` | Paid in cash, and refunded |

The parcel is still to come at `CONFIRMED`, `PACKED` and `SHIPPED`, as on the shopper's page, so a cancelled cash order never asks for cash.
The database allows no other pair of a way and a status (`orders_status_fits_payment`, #133).
The filter "Payment" uses the same words without the way: "Not paid yet", "Paid online", "The payment failed", "Cash to collect", "Cash collected", "The refund has started", "Refunded".

### Other changes

- **The page of an account** (#164) gains "Orders of this account", to `/admin/orders?shopper=<id>`.
- **The history of changes** (#165) links the move of an order, "Order PK2612-00042", to the order's page.

## Personal data

- **The list holds none.** Its answer has no field of a person, and a test reads its keys.
- **The page of one order shows the name, the phone number and the address straight away,** because whoever packs the parcel writes them on it.
  A button to show them first would protect them from nobody who may open the page.
- **No search by a shopper's name, phone number or email address.**
  An admin who helps a shopper finds the account first (#164), by a part of its email address or name, and then its orders with one link.
  So the only search over personal data stays the one of #164, and the addresses of these pages carry no personal data: an order's number, and at most the id of an account.
- **Looking at an order writes no audit entry.** Only changes do, as everywhere in the admin area.
- **No log line names a person.** These reads log nothing of their own.
- **No new personal data is kept,** so the shopper's copy of their data (#166) gains nothing.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| No order in the shop | "No order yet" |
| Filters that match nothing | "Nothing matches your filters", each filter in words, and "Clear filters" |
| A `to` before `from` | No order matches, and both filters are named |
| Two orders of one moment | The one with the larger id comes first in the newest first, and last in the oldest first, on every read |
| A new order while an admin is on page 2 of the newest first | Page 2 begins one order later on its next read; nothing stands still while the list grows |
| `?page=9` with seven pages | "Nothing matches your filters", with "Page 9" and a link without it |
| `?status=LOST`, `?shopper=abc`, `?from=yesterday`, `?size=101` | The API answers 400 `validation_failed`, and the website says "We could not find this page" |
| `%`, `_` or a quote typed as a number | Found only where it stands in a number, which is never |
| A number that no order has | 404 `order_not_found`; the page says "We could not find this page" |
| The shopper's account was deleted | "An account that was deleted", without a link |
| An admin who moved an order was deleted | "by an admin whose account was deleted" |
| An order with many moves | Every move, with one call for all the names |
| A shopper, a stranger, an admin without the code | 403, 401 and 403 `totp_required` at both addresses of the API; the website shows its page for each |
| The API does not answer | The page says so, with the reference and "Try again" |

## Questions on the ticket, and how they were settled

The ticket asked the owner seven questions.
None of them touches money, the law or the owner's accounts, or changes what the shop is, so each is a delegated choice of 2026-12-23 ([decisions.md](../../platform/decisions.md), "Orders in admin (2026-12-23)").
Where a question decides how much personal data an admin sees, the narrower option was taken, as for the accounts (#164).

1. **Which filters?** Status, way to pay, payment status, a day from and a day until, and a part of the order's number, which are what the first version and the ticket name; and the orders of one account, for the link from its page.
   Also possible: a filter by state or pincode, which no daily task needs yet.
2. **Which columns, and the newest first?** The number, the moment, the status, the payment, the first product, the items and the total, and no person; the newest first, with "the oldest first" for packing.
   Also possible: the name and phone number of the shopper in each row, as the first version had.
3. **A search by a shopper's phone or email?** No. An admin finds the account (#164) and its orders with one link.
   Also possible: a search over the names, phones and addresses of every order, which would put personal data into the addresses of the pages and their logs.
4. **Export to a spreadsheet at launch?** No, as the ticket's "Out" says.
   A file of every order with names and addresses is the easiest copy of personal data to lose, and a second door to it.
   Also possible: an export, which the accountant's export of #158 covers for money.
5. **A view "waiting to be packed"?** Yes, as one link: confirmed orders, the oldest first.
   Also possible: a page of its own, which would show the same rows.
6. **The phone and address straight away, or after a click?** Straight away, on the page of one order only.
   Also possible: a button that shows them, which protects them from nobody who may press it.
7. **Private notes on an order?** No, not in #147.
   A note about a shopper is new personal data, with a table of its own, its place in the shopper's copy (#166) and its own rules for who may change it.
   The history keeps the note of each move already (#146), and the page shows it.
   Also possible: notes now, as a ticket of their own if the owner wants them.

## What later tickets must do

- **#149, packing and shipping:** add `allowedMoves` or the flags of its actions to the answer of one order, from `Transitions`, and the buttons "Mark as packed" and "Mark as shipped" to the page, with the courier and tracking number under "Deliver to".
  The page never decides from its own rules what may happen next.
- **#150, #152, #153, delivered, returned to us, cancelled by an admin:** their buttons join the same place, and a cancel asks first with the shared confirm dialog, naming the order and the amount.
- **E13 (#138 to #144), payments:** add the payment, its Razorpay ids and its tries to the answer of one order, under the payment's line, and a filter only if a daily task needs it.
- **#145, refunds:** the payment words for `REFUND_PENDING` and `REFUNDED` stand already; add the amount and the day of each refund.
- **#151, returns:** the reason and the pictures of a return, and its buttons.
- **#155, #156, invoices:** the invoice's number and a link to its PDF on the page of one order.
  Built (#156, 2026-12-25) as a button: [issue-156-invoice-pdf-download.md](issue-156-invoice-pdf-download.md).
- **#163, the dashboard:** can count the orders that wait to be packed with `?status=CONFIRMED&size=1`, and link to that view.
- **#167, deleting an account:** BUILT (2026-12-27). Its orders keep everything, and the page says "An account that was deleted".
- **E20-11, staff roles:** a role that may look at orders but not at accounts needs its own rule, both here and in `WhoMayCallWhatTest`.

## What is cut

- Every action on an order, and the payment, refund, shipment, invoice and return of an order: later tickets, each with its own part of the page.
- A search over the personal data of orders, an export, and private notes (above).
- A filter by state, pincode or district.
