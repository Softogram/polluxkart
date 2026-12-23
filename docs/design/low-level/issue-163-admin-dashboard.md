# E16-04 The dashboard for admins: the numbers of a normal day

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-23), in `api/order/` and `web/src/app/admin/`.**
Ticket: #163 (E16-04), part of epic #26.
Test plan: [../test/issue-163-admin-dashboard.md](../test/issue-163-admin-dashboard.md)

## Words used below

- **Admin:** somebody who runs the shop, signed in with a password and a code from an authenticator app (#97).
- **Dashboard:** the home page of the admin area, `/admin`, with the numbers that the people who run the shop look at first each day.
- **Tile:** one box of the dashboard, with one number or a few that belong together.
- **India day:** a day from midnight to midnight in India, which is 18:30 to 18:30 in UTC, the time of the clocks of servers.
- **Status:** where the goods of an order are, such as `CONFIRMED` or `SHIPPED` (#146).
- **Confirmed:** an order paid online whose payment is through, or an order paid in cash, at once.
  Those are exactly the orders to pack.
- **Cash to collect:** what the courier takes at the door for an order paid in cash (`COD_PENDING`).
- **Value of an order:** its total, what its shopper pays: the goods less the discount, with the delivery fee and the fee for cash, GST included.
- **Revenue:** the money that the accounts count as the shop's income.
  This page shows no number by that name.
- **Snapshot:** what the database holds at one moment; one query reads one snapshot, so its numbers agree with each other.
- **Streaming:** the website sends the page in parts: the frame first, and each tile when its numbers have come.
- **Version (SKU):** one thing a shopper can buy, such as the black Galaxy A56 with 128 GB.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

## What was already decided before this document

- **Numbers must not lie** ([polluxkart-design](../../../.claude/skills/polluxkart-design/SKILL.md), "Numbers must not lie"): no invented number, a count of a part says so, and a rate with nothing to divide by shows a sentence.
- **Business numbers come from the shop's own database,** not from an analytics tool ([stack.md](../../platform/stack.md)).
- **Each service gives its own numbers through its own address,** and the website puts them together: no query across schemas (Rules 3 and 4 of [service-boundaries.md](../high-level/service-boundaries.md)).
- **Days that matter to people are India days** ([data-model.md](../high-level/data-model.md)).
- **The page does no arithmetic on money:** every amount comes whole from the API in paise, and `formatPaise` writes it ([polluxkart-commerce](../../../.claude/skills/polluxkart-commerce/SKILL.md)); `pnpm lint` refuses `+ - * /` on a name that ends in `Paise`.
- **Orders in admin** (#147): the list `/admin/orders` with its filters `status`, `paymentStatus`, `from` and `to`, and the link "Waiting to be packed" to confirmed orders, the oldest first.
- **Low stock** (#120): a version on sale runs low when what can still be sold is at the shop's limit or below, and `/admin/low-stock` lists them by joining catalog's versions on sale with inventory's numbers.
- **Not built yet, so on no tile:** payments online that come through (#139), refunds (#145), packing and shipping (#149), returns (#151), invoices (#155, #156) and reviews (#160).

## Why

Today `/admin` shows only the list of areas.
Whoever opens it in the morning cannot see whether orders wait, how the day went, or what runs out, without opening three pages and counting by hand.
The first version had a dashboard with orders, revenue and low stock ([parity checklist](../../legacy/parity-checklist.md)), but its "revenue" was every order's total, also unpaid and cancelled ones, and nothing said so.

Now `/admin` opens with four tiles, and every number on them is a link to the list that it counts.

## The change

### The four tiles

| Tile | Number | Its list |
|---|---|---|
| **Waiting to be packed** | The confirmed orders, whenever they were placed: "4 orders" | `/admin/orders?sort=OLDEST&status=CONFIRMED` |
| | Those of them paid in cash, with the cash to collect: "3 paid in cash", "₹90,047.50 to collect" | `/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=CONFIRMED` |
| **Placed today** | The orders placed today, in India, and their value: "7 orders", "₹1,20,000" | `/admin/orders?from=<today>&to=<today>` |
| | The same orders by where each stands now, with the count and the value of each status: "Waiting for payment, 2, ₹80,000" | `/admin/orders?from=<today>&status=<status>&to=<today>` |
| **Placed in the last 7 days** | The same for today and the six days before it: "17 to 23 December 2026" | `/admin/orders?from=<six days ago>&to=<today>`, and each status |
| **Low stock** | The versions on sale that run low: "5 versions", with "2 versions are out of stock, and 3 more run low." | `/admin/low-stock` |

**Every number is exactly the count, or the sum of the totals, of its list.**
An admin who doubts a number opens it and finds the same orders, because the API counts with the very conditions that the list uses: the same statuses, and the same first and last moments of each India day (`AdminOrders.Filter.since` and `until`).
The links are written as the list writes its own address, with the filters sorted by name, so one list has one address.

**The value of a period is no revenue, and says what it is.**
Each order counts with what its shopper pays, GST and delivery included, as it was placed, whatever happened to it since.
So an online order that is not paid yet, and an order cancelled since, are in it.
That is why the tile shows the same orders by where each stands now, each status in its own row with its own value: nobody has to read a sentence to see that ₹80,000 of a day's ₹1,20,000 is not paid yet.
A sentence under each table says it in words too.
Which number the accounts call revenue (placed, paid, invoiced or delivered; before or after discounts and refunds; with or without GST) is the chartered accountant's question, asked on #163, and waits for invoices (#155, #156).

**What waits to be packed has no day.**
An order confirmed last week and still not packed is the most urgent of all, so the tile counts every confirmed order.
Its cash line tells whoever packs how much the courier will bring back for these parcels.

**A tile with nothing shows a sentence, never a zero as a number:** "No order waits to be packed.", "No order was placed today.", "Nothing runs low.", and "Nothing is on sale yet." when catalog has nothing on sale.

**No rate, no chart.**
A rate such as "cancelled of all orders" needs enough orders to mean anything, and has nothing to divide by on a quiet day.
A chart of orders per day needs the days to be read from the database one by one, or a table of counts per day; neither is needed to run a day yet.

### The order service: `GET /api/v1/admin/orders/summary`

```json
{
  "toPack": { "orders": 4, "inCash": 3, "cashToCollectPaise": 9004750 },
  "placedToday": {
    "from": "2026-12-23", "to": "2026-12-23", "orders": 7, "totalPaise": 12000050,
    "byStatus": [
      { "status": "PENDING_PAYMENT", "orders": 2, "totalPaise": 8000000 },
      { "status": "CONFIRMED", "orders": 4, "totalPaise": 3000050 },
      { "status": "CANCELLED", "orders": 1, "totalPaise": 1000000 }
    ]
  },
  "placedInSevenDays": { "from": "2026-12-17", "to": "2026-12-23", "orders": 12, "totalPaise": 25999900, "byStatus": [] }
}
```

- **Today is the India day of the shop's clock** (`Clock`), worked out in the API, never in the browser or in the website's server.
  The answer names the days of each period, and the website builds the links from them, so a page drawn a moment before midnight links to the days that it counted.
- **One query, however many orders there are.**
  It groups the orders by status and counts each period with a `FILTER` of its own first and last moment, and the confirmed orders with theirs.
  So every number comes from one snapshot: the orders to pack and the confirmed orders of today never disagree.
- **`byStatus`** holds only the statuses that some order of the period has, in the order of the lifecycle (the order of `OrderStatus`).
  Together they make `orders` and `totalPaise` of the period; the API adds them up, in paise, with `Math.addExact` and `Money.plus`, which refuse an overflow.
- **It names no person and no order:** only counts, sums and days.
- **The code:** `AdminOrders.summary()` reads the clock and makes the two periods with `Filter.placed(from, to)`; `OrdersForAdmins.summary(day, week)` runs the query; `AdminOrderSummary` holds the numbers; `AdminOrderController.summarizeOrdersAsAdmin` answers.
  It goes through `AdminOrders` and `OrdersForAdmins` like every other read of every shopper's orders, so `AdminOrdersStayBehindTheAdminDoorTest` holds as it is.
- **A new index,** `orders_by_placing (placed_at)` in `V20261223180000__orders_by_placing.sql`, finds the orders of the last seven days without reading the others; the list's `from` and `to` use it too.
  The confirmed orders come from `orders_by_status` of #147.
- **The address** is under `/api/v1/admin/`, so only an admin who has entered the code may ask, and `WhoMayCallWhatTest` covers it by itself.
  Spring takes the written path `/summary` before the pattern `/{number}`, and no order number can be `summary`.

### Low stock: the reading of `/admin/low-stock`

The tile uses `readLowStock()` of #120 as it is, with its limit, its cap of 5,000 versions and its sentence (`summaryOf`), so it can never count other versions than the page that it links to.
When only the first 5,000 versions on sale were looked at, the tile says so, as the page does.

**Its calls grow with the versions on sale, as on `/admin/low-stock`:** one for the limit, and two for each hundred versions, at most 101.
The ticket asks for the same number of calls however many products exist, and this tile cannot keep it: only catalog knows which versions are on sale, only inventory knows their numbers, and neither may ask the other (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).
The ways out are those that #120 weighed: inventory keeps a copy of what is on sale from catalog's events, which needs the owner to change Rule 7, or the two schemas are read in one query, which the architecture forbids.
Until then the tile stands in a part of the page of its own (below), so a shop with many versions makes the stock come later and never holds up the orders.
A family shop has a few hundred versions today: about seven calls.

### The website: `/admin`

- **First the heading and who is signed in,** then the four tiles in a grid of two columns on a laptop and one on a phone, then "Everything in the admin area" with the list of areas as before.
- **The page asks `GET /api/v1/me` before anything else.**
  A shopper gets "We could not find this page" with status 404, as before, because nothing has been sent yet.
- **Then the orders and the stock come each in a part of the page of its own** (a React `Suspense` boundary, streamed by Next.js), with boxes as large as their tiles while they come and "Counting the orders" or "Counting the stock" for screen readers.
  So a slow or failed part never hides the other.
- **A part that fails** shows the sentence of the error, its reference (the request id, with which the log lines are found), and "Try again":
  "We could not count the orders just now." in a tile "Orders" in the place of the three order tiles, or "We could not count the stock just now." in "Low stock".
  A mistake in our own code says only that something went wrong on our side, with no reference, and is written to the log.
- **Numbers** are written with Indian digit grouping ("1,23,456 orders", "₹1,20,000.50"), with digits that are all as wide (`tabular-nums`), and those of a table stand on the right.
- **Each number is a link that stands alone,** 44 pixels high, and the statuses in the tables use the words of the badges of the list ("Waiting for payment", "Confirmed"), so the list that opens says the same.
- **The code:** `web/src/app/admin/Dashboard.tsx` (`OrderNumbers`, `StockNumbers`, their loading boxes), `web/src/app/admin/numbers.ts` (`readOrderSummary`, `listOf`, `daysOf`, `countOf`, `TO_PACK_IN_CASH`, the sentence of the value), and `web/src/app/admin/page.tsx`.
- **A test helper,** `asTheServerSendsIt` in `web/src/test/server.tsx`, waits for each async part of a page as the server does, because the made-up browser of component tests draws none.

## Personal data

None.
The answer of the summary holds counts, sums and days, and a test reads its keys and looks for a name, a phone, a city and an order number in it.
The tiles show no order and no person; whoever opens a list sees what #147 shows there.
Nothing is written to a log but a failure of our own code, which holds no data of a shopper.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| No order in the shop | "No order waits to be packed.", "No order was placed today." and "No order was placed in these seven days." |
| Orders today, none of them to pack | The two period tiles count them; "No order waits to be packed." |
| Orders to pack, none in cash | "4 orders", and "None of them is paid in cash." |
| An order placed at 23:59:59.999 in India | It counts in today until midnight; at 00:00 it moves into "the last 7 days" only |
| An order placed six days ago at 00:00 in India | In the last seven days until the next midnight, then in neither |
| An order cancelled since it was placed | It stays in its period, in its own row "Cancelled", with its value |
| An online order not paid yet | It counts in its period, in its own row "Waiting for payment"; it is not to pack |
| A period of several months or years | "28 November to 4 December 2026", "29 December 2026 to 4 January 2027" |
| More than 5,000 versions on sale | "Only the first 5,000 versions on sale were looked at, so more may run low." |
| The order service fails | The tile "Orders" with the sentence, the reference and "Try again"; the stock still shows |
| Inventory or catalog fails | "Low stock" with the sentence and the reference; the orders still show |
| Inventory leaves a version out of its answer | "Low stock" says something went wrong on our side, as `/admin/low-stock` fails |
| A shopper, a stranger, an admin without the code | "We could not find this page", the sign-in, or the code, as before; the API answers 403, 401 and 403 `totp_required` |

## Questions on the ticket, and how they were settled

The ticket asked the owner five questions.
None of them moves money, touches the law or the owner's accounts, or changes what the shop is, so each is a delegated choice of 2026-12-23 ([decisions.md](../../platform/decisions.md), "The dashboard for admins (2026-12-23)").

1. **Which numbers?** What waits to be packed, with its cash to collect; the orders placed today and in the last seven days, with their value, by where each stands now; and the versions that run low.
   Waiting to be shipped, refunds, reviews and returns get no tile until their tickets build them.
   Also possible: the number of accounts or of products, as the first version had, which nobody needs to run a day.
2. **What is "revenue"?** No number is called revenue.
   The value of the orders placed is shown, with every status in its own row, and the accountant's question is asked on #163.
   Also possible: the value of orders paid, or of orders delivered, which would need the payments (#139) and the delivery (#150) that are not built.
3. **Which periods?** Today, and today with the six days before it, in India.
   Also possible: this month and this financial year, which belong to the accountant's export (#158).
4. **Charts?** No, numbers only.
   Also possible: a chart of orders per day, a later ticket if the owner wants one.
5. **A link from each number to its list?** Yes, to exactly the orders that it counts.

## What later tickets must do

- **#149, packing and shipping:** a tile "Waiting to be shipped" for `PACKED`, with its cash to collect, from the same query (one more `FILTER`), and its link `?sort=OLDEST&status=PACKED`.
  Once parcels are on their way, the cash on its way (`SHIPPED` and `COD_PENDING`) can join it.
  A total of all cash still to collect needs a list that takes several statuses, so it is a choice of that ticket, not a sum on the page.
- **#139, payments that come through:** nothing changes here; a paid online order moves from "Waiting for payment" to "Confirmed" by itself.
- **#142, payments that run out:** an unpaid order becomes "Cancelled" in its row.
- **#145, refunds; #151, returns; #160, reviews:** each may add a tile of what waits for an admin, with its list, from its own service's address.
- **#155, #156, invoices:** when the accountant has said what revenue is, a number by that name may join, with its sentence.
- **E20-11, staff roles:** a role that may see orders but not stock needs its own rule for each part of this page.
- **When inventory may know what is on sale (the owner, Rule 7):** the low-stock tile can ask one count of inventory, and the exception in `polluxkart-frontend` goes.

## What is cut

- A number called revenue, sales or profit, and any rate.
- Charts, and periods longer than seven days.
- Tiles for what is not built: payments online, refunds, shipments, invoices, returns and reviews.
- Visitor numbers and forecasts, which the ticket leaves out.
