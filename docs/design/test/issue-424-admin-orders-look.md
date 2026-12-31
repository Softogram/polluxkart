# Test plan: E16-12 The admin's frame, start page, orders and invoices in look B

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-31), every row passed.**
Ticket: #424 (E16-12).
Design: [../low-level/issue-424-admin-orders-look.md](../low-level/issue-424-admin-orders-look.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API that counts what it is asked (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Frame:** the menu around every admin page, and on a phone the bar at the top with the button that opens it.
- **Pill:** the small number beside the name of an area in the menu.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

Most of what the four pages did before stays tested by the plans of #147, #149, #150, #152, #153, #155, #156, #157, #163 and the returns (#151, #401 to #403, #434, #435).
Their rows were changed only where the look moved a word or a place, and every one of them still passes.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `AdminOrderSummaryTest` and `AdminOrdersTest` in `api/app/` | `make ci-heavy`, on GitHub |
| Component | `web/src/app/admin/`: `AdminMenu.test.tsx`, `page.test.tsx`, `Dashboard.test.tsx`, `orders/(list)/page.test.tsx`, `orders/[number]/steps.test.ts`, `orders/[number]/page.next-step.test.tsx`, `orders/[number]/page.test.tsx`, `invoices/(list)/page.test.tsx`; and `web/tests/contrast.test.ts` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/admin-frame.spec.ts`, `admin-orders.spec.ts`, `dashboard.spec.ts`, `invoices.spec.ts`, and every spec that opens an area of admin | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| Every admin page stands in the frame of look B, on a phone and on a laptop | F1, F2, F4, F6, F7, E1 |
| The start page, the orders, one order and the invoices look as drawn, with their four states | W1 to W8, L1 to L3, N1 to N7, V1, E2 to E4 |
| The new parts with a yes work, or have a ticket of their own | A1, A2, W5, E2; #453 to #458 |
| Nothing that a page does today is lost | The rows of the earlier plans named above, and E5 |
| axe finds nothing, and the colours pass the contrast test | E1 to E5, and `contrast.test.ts` |

## Integration tests

| Id | What | Expected |
|---|---|---|
| A1 | The summary with three orders packed on any day, two delivered in cash with the cash still to come, one delivered whose cash came, and confirmed, shipped, cancelled and online orders (S10 of `AdminOrderSummaryTest`) | `packed` counts every packed order, `cashToCome` every delivered order in cash whose cash has not come, with exactly its total, and neither counts the others; each is the number of the list that it leads to |
| A2 | The summary names only the numbers of the design, in one query of the order service (S1 and S8) | The two new numbers stand beside the old ones, with no person and no order, still in one query |
| A3 | The first line of an order in the list of admins (L1 of `AdminOrdersTest`, `theFirstLineBringsItsPicture`) | The picture that its version had when the order was placed, and none for a line without one |

## Component and build tests

### The frame

| Id | What | Expected |
|---|---|---|
| F1 | The menu | Four groups, "Every day", "What you sell", "Delivery and payment" and "The shop", with their areas in the order of the pick, each leading to its page. Every area stands in exactly one group, and every `page.tsx` under `admin/` belongs to one area |
| F2 | The open area, on its own page and on a page inside it | `aria-current="page"` on its page, `"true"` inside it, on `bg-background` in `font-semibold`, and on no other area |
| F3 | The pills | Orders shows the orders to pack, Reviews the reviews to check, Low stock nothing; a screen reader hears "Orders, 3 to pack", from the name of the link, and not the pill. No pill at 0. The bag on the phone's bar leads to the orders to pack, and says their number too. Every link of the frame shows only words that its name holds, in their order. One call for each number |
| F4 | The end of the menu, and the phone | "Signed in as" with the email address, and "To the shop". On a phone the button "Admin menu" opens the same menu in a side panel. On a laptop the menu stands in the page, on sage, with its title for a screen reader alone |
| F5 | A number that could not come | No pill, and the frame and the page stay |
| F6 | Somebody who is no admin, nobody, and an admin without the code; and an admin | The page alone, without the frame, and no number asked for. For an admin the frame, with the orders to pack in the menu and on the bag, and the reviews to check |

### The start page

| Id | What | Expected |
|---|---|---|
| W1 | The page | The title "Start" with "Signed in as", then "What waits for you" with five lines, each a link to its list, then "Orders placed" with "Today" and "The last 7 days" |
| W2 | One of the three parts fails | The two others still show, and the failed one says so in its place |
| W3 | While the numbers come | The page comes first; each part shows boxes as large as its lines, and says what comes |
| W4 | No review waits | "0 reviews to check" with its sentence, and the link still leads to the queue |
| W5 | The orders that wait | To pack with the cash to collect, packed for the courier (new 8), and delivered whose cash has not come (new 9), each with its sentence and its list. Nothing waiting says so. One order in its own words, many with Indian digit grouping |
| W6 | The orders or the stock could not be counted | The sentence, what the API's answer means, the reference and "Try again", and no number; our own mistake says only that something went wrong, and is written into the log |
| W7 | The orders placed | Each period with its number, its value and its orders by where they stand now. No order placed says so, and shows no zero as a number. No number is called revenue |
| W8 | The versions that run low | Counted as `/admin/low-stock` counts them, with the limit that admins set, also none, in the same calls, and a sentence when only part was looked at |

### The orders

| Id | What | Expected |
|---|---|---|
| L1 | The list | On a laptop a table with Order, Placed, What (a picture of 40 pixels), Payment, Where it stands and Total. On a phone a card for each, with a picture of 48 pixels, that the number leads from as a whole |
| L2 | The tabs "Orders by where they stand" | All, To pack with its number, Packed, Shipped, Waiting for payment and Returns, each with its address. The list shown has `aria-current="page"`, and no tab is marked for a list with other filters. "To pack" has no number when none waits or the number did not come |
| L3 | The filters on a phone | The order number stays in sight; the other six fields stand in the panel "Filters", which ends with "Show the orders"; a laptop has one "Search" after the filters |

### One order

| Id | What | Expected |
|---|---|---|
| N1 | The next step | For each move that the API allows, the title of the rule, in its order; each step has a sentence; there are eight |
| N2 | The other steps | Named only while one of them is allowed |
| N3 | The bars | Placed, Paid, Packed, Shipped and Delivered for an order paid online, Paid last for one in cash; each done, next or to come, which a screen reader hears. None for a cancelled order or one that came back. Each bar is at least as wide as its word, with the tick above it on a phone, and `admin-ship-replacement.spec.ts` measures that every word fits under its bar with five ticks on each phone |
| N4 | The order of the parts | The box "Next step" first with the step's button, and "If it must stop" last with what becomes of the money and "Cancel this order" |
| N5 | The title | Where you are, the order's number with its status, and "Placed", the way to pay and the total |
| N6 | A step pressed, and the page loads the order again | Its sentence stays in sight, and the box names the step after it |
| N7 | Nothing moves the order on | No box "Next step" |

### The invoices

| Id | What | Expected |
|---|---|---|
| V1 | The list | "Numbers for your accountant" in its box, a table with Invoice, Issued, Order, Place of supply, Total, GST and PDF on a laptop, a credit note and a challan under their invoice with "Taken back" and "Sent again", and cards on a phone. The days stand behind "Days", which counts the days chosen |

### The build test

`addresses.test.ts` builds the website and asks its pages.
The start page shows the menu with "Start" open and the pills, and asks for who is signed in, the summary and the reviews once each, however many parts of the page use them.
Every page of admin has its title.

## Browser tests

Each runs on a phone, an iPhone and a laptop, against the whole shop in containers.
axe looks at each page, no page is wider than the screen, and nothing to press is below 44 pixels.

| Id | What | Expected |
|---|---|---|
| E1 (F7, F6) | `admin-frame.spec.ts` | On a laptop the menu stands left of the page; on a phone it is behind "Admin menu", and the bar leads to the orders to pack. Its four groups, the open area marked, also inside an area, and a link of the menu that closes it on a phone. Without JavaScript too. A shopper gets "not found" without the frame |
| E2 | `dashboard.spec.ts` | Every number of the start page is the API's, an order placed in cash is counted at once, the menu's pill says the same, and each number opens its list with its tab marked |
| E3 | `admin-orders.spec.ts` | The orders from the menu, the tabs, one order as a row or a card, its bars and its next step "Pack it", "If it must stop", and the filters behind "Filters" on a phone |
| E4 | `invoices.spec.ts` | The days behind "Days" on a phone, and "Numbers for your accountant" |
| E5 | Every other spec that opens an area of admin | It opens it from the menu, on a phone through "Admin menu", and does what it did before |

## Planted mistakes

Each mistake was planted alone in a throw-away copy, and the tests above ran against it.

| Where | Mistakes | Noticed |
|---|---|---|
| The API (`m424.py`) | 18 | 18 |
| The website (`w424.py`) | 89 | 88 |

The copy without a mistake passed every test.

**Eight were not noticed at first, and are now:**

- The API: the packed orders read from the column of the cash to come, and the cash to come of the last group of statuses alone.
  S10 had two orders of each, and no order of a status after the delivered ones.
  It has three packed orders now, and a cancelled one.
- The bag on the phone's bar counting the reviews.
  F6 checked only which part stood there; it now shows the frame with its numbers and reads the name of each link.
- The menu not in the page on a laptop, its title shown there too, and the menu on white.
  F4 and the side panel's own tests read the classes of the panel now.
- A mistake of our own explained as an answer of the API.
  W6 now checks that the sentence for the API's answer is shown, and not the one for a mistake of our own.
- The button "Record the cash" before the delivery could not be noticed, because the API never allows it before.
  It was replaced by a mistake that hides "Record the cash paid back", which N1 notices.

**The one not noticed is no mistake that anybody could see:** the pill's number without `aria-hidden`.
The name of each link with a pill says its number, and a name given with `aria-label` takes the place of what the link holds, so a screen reader reads the number once either way.
The pill keeps `aria-hidden`, as the count of the cart does.

The API's mistakes: packed counting the confirmed or the shipped, or only today's; the cash to come counting the cash recorded, the orders paid online, the shipped, or only today's; its money of every delivered order, of the orders to pack, or left out; packed read as the cash to come; the cash to come of one group; either left out of the answer, or its money in rupees; and the first line's picture left out of the list or the answer, or that of the last line.

The website's mistakes: in the frame, an area lost, in two groups or under another group's name, the start page holding every page, the open area marked wrongly or not at all, a pill lost, at 0, in white on teal, not in the name of its link, or joined to its word, the shop's name joined to "Admin", the bag leading elsewhere, unnamed, counting the reviews or standing as the menu's row, a refused number that breaks the frame, nobody signed in, no way to the shop, the frame for any account, the menu's button unnamed, and the panel's place, title and ground; on the start page, its title and its line, two calls for the summary, a line leading to another list or counting other orders, one order in the words of many, a zero shown where nothing waits, a failure that hides the page, has no reference, is not written down or is explained wrongly, the stock without its limit or its cut, the reviews leading elsewhere or their oldest not named, and one loading box for three lines; in the orders, a tab lost, leading elsewhere or marked wrongly, the number of "To pack" lost or in other words, the pictures, the cards and the table on the wrong screen, a card that leads only from its number, and the panel without its button; on one order, steps that the API does not allow, in another order or without their status, the bars of a cancelled order, of what is next and of cash recorded, in five equal columns or with the tick beside the word on a phone, a state that a screen reader does not hear, the box "Next step" lost, without its title or without what happens, a button that loses its place, the cancel without its money, the heading of "If it must stop", the title without its status, and the crumbs; in the invoices, the accountant's link, the days, their panel, the words of a credit note and a challan, and the table on a phone.

## What is not tested here, and why

- **The new parts 1, 3, 4, 11, 13 and 14.** Each has its own ticket (#453 to #458) and tests.
- **How the pages of #426 and #428 look.** They keep their look inside the frame until their own builds.
