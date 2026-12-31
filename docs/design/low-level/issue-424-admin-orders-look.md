# E16-12 The admin's frame, start page, orders and invoices in look B

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-31), in `web/src/app/admin/`, `web/src/components/store/SidePanel.tsx` and `api/order/`.**
Ticket: #424 (E16-12), part of epic #26.
Test plan: [../test/issue-424-admin-orders-look.md](../test/issue-424-admin-orders-look.md)

## Words used below

- **Frame:** what stands around every admin page: the menu, and on a phone the bar at the top.
- **Layout:** a file of Next.js, `layout.tsx`, whose part stands around every page in its folder, and stays when somebody moves from one of these pages to another.
- **Pill:** a small round label with a number in it, beside the name of an area in the menu.
- **Side panel:** a window that slides in from the edge of the screen, the browser's own `<dialog>` (`SidePanel`, #118).
- **Next step:** the one step that moves an order on, such as "Ship this order", in a box of its own on the order's page.
- **Summary:** the API's one answer with the numbers of the start page (`GET /api/v1/admin/orders/summary`, #163).
- **Suspense:** a part of a page that comes on its own once its data is there, so that the rest of the page does not wait for it.

## What was already decided before this document

- **The owner picked look B, "side menu and next step", on 2026-12-30** (#423): "go with side menu and next step, all as recommended".
  The whole answer and the sizes are the comment "The owner's pick, 2026-12-30" on #423.
- **The new parts of #423 that the owner said yes to:** 1 (correct a tracking number), 3 (a packing slip), 4 (the day of delivery), 8 (packed orders on the start page), 9 (cash not come on the start page), 11 (find an order by phone or email), 13 (private notes) and 14 ("Refund again").
  2, 5, 6, 7, 10 and 12 are "not at launch" or "no", and nothing of them is built or shown.
- **The theme is fixed** (owner decision, 2026-09-13), and the four faint pairs have their answers (owner decision, 2026-12-29, #407).
- **The page of one order has no loading boxes** (#147), so that a mistyped number answers "not found" at once.
- **The pages of #426 (the catalogue) and #428 (the settings)** keep how they look inside the frame until their own builds.

## The change

```
laptop                                              phone
+------------+---------------------------------+    +-------------------------------+
| P Admin    | Orders > PK2612-00042           |    | [=]  P Admin           (bag 3)|
|            | Order PK2612-00042  [Packed]    |    +-------------------------------+
| Every day  | Placed ... · Online · ₹64,489   |    | Order PK2612-00042  [Packed]  |
|  Start     | [Placed][Paid][Packed][Ship][De]|    | [Pl][Pa][Pk][Sh][De]          |
|  Orders  3 | +--------------------+ +------+ |    | +---------------------------+ |
|  Invoices  | | Next step          | |Deliv.| |    | | Next step                 | |
|  Reviews 2 | | Give it to the     | |to    | |    | | [ Ship this order ]       | |
|  Low stock | | courier, and ship  | +------+ |    | +---------------------------+ |
| What you   | | [Ship this order]  | |...   | |    |  What was ordered ...         |
| sell ...   | +--------------------+ +------+ |    |  ...                          |
|            | What was ordered      | If it | |    |  If it must stop              |
| Signed in  | What happened         | must  | |    |  [ Cancel this order ]        |
| To the shop|                       | stop  | |    |                               |
+------------+---------------------------------+    +-------------------------------+
```

| Part | Where |
|---|---|
| The frame: menu, phone bar, counts | `web/src/app/admin/layout.tsx`, `AdminMenu.tsx`, `areas.ts` |
| A page's part beside the menu | `AdminFrame` in `AdminFrame.tsx`, now only the page's `<main>` |
| The title of a page | `PageTitle.tsx`: where you are, the title and one quiet line |
| The start page | `web/src/app/admin/page.tsx` and `Dashboard.tsx` |
| The orders | `web/src/app/admin/orders/(list)/page.tsx` |
| One order | `web/src/app/admin/orders/[number]/page.tsx` and `steps.ts` |
| The invoices | `web/src/app/admin/invoices/(list)/page.tsx` |
| Two more numbers, and the picture of the first line | `api/order/`: the summary and the list of orders |

### The frame

**It is a layout now,** `web/src/app/admin/layout.tsx`, so the menu stays when an admin moves from one page to another.

- **It shows only to an admin.** It asks the API who is signed in (`GET /api/v1/me`).
  For anybody else it shows the page alone, as before: the page answers "not found" or leads to signing in.
  A page that is not found shows the shop's page "not found" in place of the whole frame, because Next.js puts it around the layout.
- **`AdminFrame` stays in every page,** and is now only the page's `<main>`: up to 1,280 pixels wide in the room beside the menu, 32 pixels at each side, and 16 on a phone.
  So the 45 pages and loading parts that use it need no change, and a page that failed still shows inside the frame.
- **On a laptop** the menu is a column of 256 pixels at the left, on `bg-secondary`, that stays in sight when the page scrolls.
  It starts with the logo and the label "Admin", which lead to the start page.
- **On a phone** a bar at the top has the button "Admin menu", the logo, and a bag that leads to the orders to pack, with their number.
  The button opens the same menu from the left in a side panel of 340 pixels, on `bg-secondary`, with "Close".
  It works without JavaScript, as the shop's menu does.
- **The menu has four groups,** each area a row of 44 pixels with its icon of 20 pixels:

| Group | Areas |
|---|---|
| Every day | Start, Orders, Invoices, Reviews, Low stock |
| What you sell | Products, Categories, Brands |
| Delivery and payment | Delivery areas, Delivery fee, Cash on Delivery, Couriers, Coupons |
| The shop | News bar, Tax settings, Accounts, History of changes |

- **The open area stands on `bg-background`** with `shadow-sm` and `font-semibold`, and says so to a screen reader with `aria-current`: "page" on its own page, and "true" on a page inside it, such as one order.
- **Orders and Reviews have a pill** with the orders to pack and the reviews to check, teal with dark text, and none when the number is 0.
  A screen reader hears "Orders, 3 to pack", because the name of the link says the number, as the cart's button does, and skips the pill.
  A name made of the visible word and a hidden sentence would read "Orders , 3 to pack" in a browser, which puts a space around every part laid out as a box.
  The tab "To pack" of the orders is named the same way, as "To pack, 3 waiting".
- **Low stock has no pill.** Its number needs every version on sale, read 100 at a time (#120), which is too much for every page. The start page shows it.
- **The numbers come on their own** (Suspense), so a slow count never holds a page back.
  Until they come, Orders and Reviews stand there without a pill.
  They are counted anew whenever a page loads, and after every step that changes an order, because each step loads the page again.
  Moving by the menu keeps them as they were, until the next page that loads.
- **At its end** "Signed in as" with the admin's email address, and "To the shop".
- **The page "News bar"** (#438) is newer than the drawing, and joins "The shop".
- **Every area stands in exactly one group,** and a test says so.

### The title of a page

`PageTitle` draws where you are (only on a page inside an area, such as one order), the title in `font-heading text-3xl` (`text-2xl` on a phone), and one quiet line in `muted-foreground`.
The four pages of this ticket use it; the others keep their titles until #426 and #428.

### The start page

- **The title "Start", as in the menu,** with "Signed in as" and the email address below. Its tab still says "Admin".
- **"What waits for you": one list in one box,** five lines, each with its icon of 24 pixels in a round `bg-secondary`, the number with its words as a link in `text-xl` (`text-lg` on a phone), and a sentence below.

| Line | Leads to | Sentence |
|---|---|---|
| N orders to pack | `/admin/orders?sort=OLDEST&status=CONFIRMED` | "2 of them are paid in cash: ₹3,498 to collect at the door. The oldest first." |
| N orders packed, for the courier (new 8) | `/admin/orders?sort=OLDEST&status=PACKED` | "Packed and not shipped yet. The oldest first." |
| N delivered orders whose cash has not come (new 9) | `/admin/orders?paymentStatus=COD_PENDING&sort=OLDEST&status=DELIVERED` | "₹1,749 that the courier collected at the door. The oldest first." |
| N reviews to check | `/admin/reviews` | "The oldest waits since 27 December 2026." |
| N versions run low | `/admin/low-stock` | "2 versions are out of stock, and 2 more run low. A version runs low when 3 or fewer can still be sold." |

- **Three parts come on their own,** as before (#163): the orders (the first three lines), the reviews and the stock.
  Each waits in a line of grey boxes of its own height, and a part that failed says so in its line, with the reference and "Try again".
- **"Orders placed": today and the last 7 days,** beside each other on a laptop and below each other on a phone, each with its number, its value and the table by where they stand now, and the sentence that says what the value counts.
  No number is called revenue.
- **"Everything in the admin area" is gone,** with the sentence of each area: the menu names every area.

### The orders

- **The title and its line:** "Orders", "Open an order to see whom it goes to and what to pack."
- **Tabs, "Orders by where they stand":** All, To pack (with its number), Packed, Shipped, Waiting for payment and Returns.
  Each is the list with one status: "To pack" is the confirmed orders, the oldest first, as the link of the start page; "Returns" is the returns that wait for an answer.
  The tab of the list shown has `aria-current="page"`, and on a phone the tabs scroll sideways inside their row.
- **The search:** the order number and "Search" always; the way to pay, the payment, the status, from, until and the order of the list beside them on a laptop, and behind "Filters" in a side panel on a phone, which ends with "Show the orders".
  The status stays a field, because the tabs name six of twelve statuses.
- **A table on a laptop:** Order, Placed, What (the first line's picture of 40 pixels, its name and how many more), Payment, Where it stands, and the total at the right with its units.
- **Cards on a phone,** one link each: the picture of 48 pixels, the number and the status, what, the payment and the total, and when it was placed.
- **The shopper's filter, the count, the pages and the four states stay as before** (#147).

### One order

- **Where you are:** Orders, then the number. The title "Order PK2612-00042" with its status, and the quiet line "Placed 30 December 2026 at 10:42 · Online · ₹64,489".
- **Five bars, "Where the order stands":** Placed, Paid, Packed, Shipped and Delivered; done in `primary-dark` with a tick, the next one in `primary`.
  Each bar is at least as wide as its word.
  On a phone the tick stands above the word, because five words with their ticks in one row are wider than a phone of 360 pixels: the heavy checks found "Delivered" 4 pixels past the edge of the screen.
  An order in cash is paid at the door, so its bars are Placed, Packed, Shipped, Delivered and Paid.
  A cancelled order and one back with us have no bars: they left the way, and the status says where they stand.
  A screen reader hears "Packed, done" and "Shipped, next".
- **Two columns on a laptop,** two thirds and one third, and one column on a phone, the left one first.
- **At the left:**
  - **"Next step",** with `border-2 border-primary-dark`: what to do in `text-2xl`, what will happen, and the button.
  - **"Other steps",** when there are any: the parcel came back, ask for a return, decline a return.
  - **"What was ordered"** with the sums, the return and what came back, and **"What happened"** with "Everything done to this order".
- **At the right:** "Deliver to", "Shopper", "Payment", "Refunds", "GST invoice", "Parcel", "Promised", and last **"If it must stop"** with the money sentence of a cancel and "Cancel this order".
- **The next step comes from one rule,** `nextStepOf` in `steps.ts`, from the same answers of the API that show each button:

| When the API allows | Next step |
|---|---|
| packing | Pack it |
| shipping | Give it to the courier, and ship it |
| delivering a shipped order | Mark it as delivered, once the courier says so |
| shipping the replacement | Ship the replacement |
| delivering the replacement | Mark the replacement as delivered |
| recording the cash | Record the cash from the courier |
| accepting a return | Decide about the return |
| recording the cash paid back | Pay the cash back to the shopper |
| none of these | No box |

- **Every button keeps its place,** so its sentence after a press stays in sight when the page loads again: the box "Next step" holds the eight steps that move an order on, each showing itself only when the API allows it, and its title comes from the rule.
  A step that is not allowed shows nothing, as before.
- **No loading boxes** (#147).

### The invoices

- **The title and its line,** and "Numbers for your accountant" as a box on `bg-secondary` beside the title on a laptop and below it on a phone: "A month or a quarter, in one file, for GSTR-1."
- **The search:** the number, and the days beside it on a laptop, behind "Days" in a side panel on a phone.
- **A table on a laptop:** Invoice, Issued, Order, Place of supply, Total, GST, and the PDFs.
  A credit note stands under its invoice with "Taken back", and a challan with "Sent again", with their sentences.
- **Cards on a phone,** with the same buttons.

### The API

- **The summary counts two more numbers,** in its one query: the orders packed and not shipped, and the delivered orders in cash whose cash has not come, with what they are worth.
  The query reads the confirmed, packed and delivered orders, besides those of the last 7 days, and still one row for each status.
- **Each order of the list of admins brings the first line's picture,** as the shopper's list does (#136), from the same column, in the same one query.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A shopper opens `/admin` | The shop's page "not found", without the frame |
| The counts of the menu fail | The menu shows without pills, and the page as always |
| A count is 0 | No pill; the start page says "0 orders to pack" |
| An order allows two steps that move it on, such as a return with its replacement | Both buttons stand in the box, the second one plain |
| An admin presses a step | Its sentence stays in the box; the box's title says the step after it |
| No step moves the order on | No box; a sentence of a step pressed just before stands alone |
| A phone without JavaScript | The menu, "Filters" and "Days" open; the steps say that they need JavaScript, as before |

## Questions on the ticket, and how they were settled

As delegated choices (2026-12-31) in [decisions.md](../../platform/decisions.md), "The admin's frame and its four pages".

## The new parts that the owner said yes to

8 and 9 are built here. Each other one has its own ticket, linked from #424:

| Part | Ticket |
|---|---|
| 1. Correct a mistyped tracking number | #453 |
| 3. A packing slip to print | #454 |
| 4. The day of delivery, typed by the admin | #455 |
| 11. Find an order by the shopper's phone or email | #456 |
| 13. Private notes on an order | #457 |
| 14. "Refund again" when a refund failed | #458 |

## What later tickets must do

- **#426 and #428** give their pages `PageTitle` and the boxes of the look.
- **A new admin page** stands in `AdminFrame`, and its area joins one group of `AREAS` in `areas.ts`.

## What is cut

Nothing of the pick.
The drawing put the order of the list beside the count; it stays a field of the search, because without JavaScript a choice takes effect only with a press of "Search".
