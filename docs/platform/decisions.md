# Decisions

Parent: [platform/](README.md) | Index: [docs/](../README.md)

Every product and design choice, and why, written in plain language.
See [glossary.md](glossary.md) for any term you do not recognize.

## How to read this log (owner rule, 2026-09-13)

- **Every entry has a date and a status.** The status is one of:
  - **Owner decision:** the owner chose this. The entry says when and how (for example, answering a question with options).
  - **Delegated choice:** made by an agent on the owner's 2026-12-19 instruction to settle smaller questions without asking. It may be built on, and the owner can change it.
  - **Proposed:** written into the plan or the docs, but not yet explicitly chosen by the owner. It is confirmed, changed or rejected in its GitHub ticket before anything is built on it.
  - **Superseded:** replaced by a later entry, kept for the record.
- **The latest dated entry on a topic is the one that holds.** When a decision changes, a new dated entry is added and the old one is marked superseded, never deleted.
- **Nothing is assumed silently.** If a ticket needs a choice that is not recorded here, a very important one is asked, and a smaller one is settled with the recommended option and recorded here as a delegated choice (owner decisions, 2026-12-19 and 2026-12-20).
- **Revised 2026-09-13 (later the same day):** earlier entries in this file were written as flat "Decision" statements. They are now marked "Owner decision" or "Proposed" so it is clear which ones the owner actually chose.

The process that uses this log is in [development-process.md](development-process.md).

---

## The day of delivery, typed by the admin (2027-01-02)

**Status: Delegated choice, 2027-01-02, while building E14-17 (#455).**
The owner said yes on 2026-12-30, answering #423, new part 4: "Yes: the 7 days of a return count from it".
The ticket asked two questions.
Neither moves money, touches the law or the owner's accounts, so both are settled with the recommended option.

- **The day changes only the days of a return, not the cash that the courier owes.** The cash that the courier owes, with shortfalls, is new part 5 of #423, not at launch; until then cash is recorded when the courier pays the shop (#150), whatever the day. Also possible: counting the courier's debt from the day of delivery, which needs part 5 first.
- **A delivery that a courier's own message records later uses the same field,** when such messages come (E20-02): the move already carries the day, and the message will give it from its own time. Also possible: a second field for the courier's day, which would leave two days for one delivery.

Settled while building it:

- **The day is kept on the move itself,** as `delivered_on` of the delivery's row in `orders.order_status_history`, beside the moment of the press, which stays. Also possible: a table of its own, which would need a join for each window and history.
- **The API requires the day, and never picks it.** So a press repeated with its key after midnight is the same delivery, on the day that it was given, and the same key with another day is refused. Also possible: today when the day is left out, which would make a repeat after midnight another delivery.
- **The days offered are from the day it left to today, both days of India,** checked by the window, by the order's move under the order's lock, and by the database. The earliest is the day of the newest move into `SHIPPED`, or `REPLACEMENT_SHIPPED` for a replacement; the latest is the day of the move's own moment.
- **A day before it left is `delivered_before_shipping`, a day after today `delivered_in_the_future`,** both `400`, said under the field, and the window stays open for another day. A day before it left is checked first.
- **Only a plain day is taken, never a full moment,** which the JSON reader would otherwise cut to its day in UTC.
- **The window of a return, both emails, both histories, the history of changes and the shopper's copy of their data say the day given.** The parcel's `delivered_at` and the right to review (#160) keep the moment of the press, when the shop learnt of it.
- **The replacement gets the same field,** from the day the replacement left. Its hint says nothing of returns, because a replaced order has no return window.
- **The admin's answer of an order offers `deliveryDays`,** earliest and latest, while a move that delivers is allowed, so the page never works out the days itself.
- **Every delivery before this change gets the day in India of its moment,** which is what the window counted from until then.

This supersedes item 1 of "Delivered and cash collected (2026-12-25)".
Design: [../design/low-level/issue-455-day-of-delivery.md](../design/low-level/issue-455-day-of-delivery.md).

## The packing slip (2027-01-02)

**Status: Delegated choice, 2027-01-02, while building E14-16 (#454).**
The owner said yes to the slip on 2026-12-30, answering #423, new part 3: "one page with the address and what goes in the box, without prices".
The ticket asked two questions, and neither moves money, touches the law or the owner's accounts, so both are settled with the recommended option.

- **A page to print from the browser, not a PDF from the API.** A slip holds no tax and needs no number of its own, so nothing is kept or numbered, and the API needs nothing new: the page reads the admin's answer of the order, which admins alone get. Also possible: a PDF made by the API as the invoice is (#156), which adds a template and a download for a paper that nobody keeps.
- **A replacement gets a slip of its own:** the same page titled "Packing slip of the replacement", while the replacement is due, on its way or delivered. Its lines are the sale's, because a replacement is every unit of every line again (#403).

Settled while building it:

- **The link "Print the packing slip" stands in the box "Next step"** while the step is packing, shipping, or shipping the replacement, under the step's sentence. The ticket also proposed the box "The parcel" once the order is packed; that box shows only once a parcel left the shop, so the link stays where the parcel is made up. It is a link, not a button, because it leads to another page.
- **The slip shows** the logo in its one colour and the shop's name, "Packing slip", the order's number and the day it was placed, the address with the phone, and each line with a square to tick, its brand, its name with its choices, and how many; how many items there are in all; and, once admins typed in who sells, the customer care's email and phone for something missing.
- **The slip never shows** a price, a total, a tax, a discount or coupon, a fee, the way to pay, the number of an invoice, credit note or challan, the shopper's email address, the courier or a picture. No picture, because it costs ink and room, and the brand, name and choices say what to take from the shelf.
- **What the packer does stands on the screen, not on the slip:** "tick each line, and put the slip in the box", and "print the invoice, or for a replacement the delivery challan, when you ship it, and put it with the parcel". The drawing of #423 put the second sentence on the slip; the shopper, who reads the slip, needs neither.
- **An order that waits for its payment, or was cancelled, has no slip,** and the page says why. Every other order has one, also after it left, to print again what went out.
- **On paper only the slip prints, on A4 with a margin of 12 mm:** the admin's menu and everything above the slip stay off paper, a line never breaks across two sheets, and an order of 10 lines fits one sheet even when every name takes two lines.

Design: [../design/low-level/issue-454-packing-slip.md](../design/low-level/issue-454-packing-slip.md).

## Correcting a tracking number (2027-01-02)

**Status: Delegated choice, 2027-01-02, while building E14-15 (#453).**
The owner's answer of 2026-12-30 on #423 holds: the shopper gets an email with the right link, and the history keeps both numbers.
None of the choices below is about money, the law or the owner's accounts, so none was asked.

- **Only the number is corrected, not the courier.** A parcel given to another courier is another parcel. Also possible: correcting both, which the ticket keeps out of scope.
- **The e-way bill does not change.** Part A of Form GST EWB-01, which the seller fills in, names no tracking number; the courier's document number stands in part B, which the courier fills in, and the shop keeps only the twelve digits (#431).
- **Only while the parcel is on its way:** the sale's while the order is `SHIPPED`, the replacement's while it is `REPLACEMENT_SHIPPED`. A delivered parcel, and one that came back, keeps its number, and the database refuses a correction of either.
- **The page sends the number that it showed,** and a second press that finds the right number already there changes nothing and sends no email. Another admin's third number meanwhile is refused with `tracking_number_changed`, and the page loads again.
- **The parcel keeps the number that it left with, and each correction is a row of its own,** in the order service and in the shipping service, never changed. The parcel is shown with the newest number everywhere: the admin's page, the shopper's page, the shopper's copy of their data and every later email. Also possible: changing the number in the parcel's row, which would break the check that a repeat of the ship press is the same parcel.
- **The email never names the wrong number,** which may be another shopper's parcel: it says that the earlier email's number was wrong, and gives the courier, the right number and its link. An older correction's email is skipped once a newer one exists.
- **A correction of a correction is allowed,** from the number now.
- **The API says which parcel may be corrected now,** as `correctableParcel`, so the page never works out the rule itself.
- **"What happened" lists each correction among the moves, by time,** with both numbers, the admin and the moment.
- **The new refusals:** `tracking_not_correctable`, `tracking_number_unchanged`, `tracking_number_changed` and `correction_key_reused`.

Design: [../design/low-level/issue-453-correct-tracking-number.md](../design/low-level/issue-453-correct-tracking-number.md).

## The look of admin's settings pages: the rule in words, then questions (2026-12-30)

**Status: Owner decision, 2026-12-30, answering #427: "go with the rule in words, all as recommended".**
The owner picked option B of three drawn ones.
The answer, with the sizes, is the comment "The owner's pick" on #427.

- **The look: B, the rule in words, then questions.** The delivery fee and Cash on Delivery begin with the rule as it stands, in one sentence and a few tiles, on `bg-secondary`; every form asks one question in each numbered box; and what shoppers will read stands beside it, on `bg-secondary` too. Delivery areas begin with "What does a shopper read?"; reviews come one at a time with "Are the words all right?"; the history of changes has one table for each day. #428 builds it, inside the frame of #424.
- **New parts, yes:** 5, the history of one value, with one more field, "What changed", in the search of the history; 9, tracking pages where the shopper types the number, for which the shopper gets the link to the courier's page and the number with a button to copy it.
- **New parts, no:** 1, making or removing an admin on a page, which stays a command on the server; 2, a shopper's phone and addresses on the page of their account; 6, the history as a spreadsheet; 8, deleting a courier, which stays hidden, as today.
- **New parts, not at launch:** 3, a shopper's choice about offers on the page of their account; 4, a page for requests about personal data; 7, a map to draw a delivery circle, so the two numbers and the radius stay.
- **The colours, the fonts and the theme stay as they are** (owner decision, 2026-09-13).

Design: [../design/low-level/issue-428-admin-settings-look.md](../design/low-level/issue-428-admin-settings-look.md).

## The admin's settings pages in look B (2027-01-01)

**Status: Delegated choice, 2027-01-01, while building E16-14 (#428).**

- **New parts 5 and 9 have tickets of their own,** #464 and #465, because each needs something new in the API; both are linked from #428. Until #465, "Where do shoppers follow a parcel?" has two answers, the address with the number in it or no such page, and nothing stands in the place of the third.
- **"What shoppers read at checkout" beside the delivery fee shows checkout's own line for each case of the rule,** such as "Goods below ₹499" and "Delivery ₹49", with the rule's own amounts and no sum. The pick asked for examples with amounts from the API; lines that only repeat the rule need no sum, so the API did not change. Also possible: examples of whole orders, which the API would have to price.
- **A field, a quiet hint or a red mistake never stands on `bg-secondary`.** Beside a form, "Try it" of a courier and "What does a shopper read?" of the delivery areas put their field and their answer on a white slip inside the sage box, because `muted-foreground` and `destructive` are too faint on sage.
- **The page of Cash on Delivery counts the areas that offer it** from the list of delivery areas that exists, and still stands, without the count, when that list does not answer.
- **Each part of the tax settings shows what is there now, with "Change", and opens in place,** with a border of `primary-dark` while it is open and "Close" beside "Save". A part that has nothing yet starts open and has no "Close". Also possible: a page of its own for each part, one more page to find.
- **The four ways that an area covers pincodes are four tiles,** "Whole states", "Districts", "Pincodes" and "A circle", each with how many are chosen. A tile opens its part, several may be open, and a part with a mistake opens itself when "Save" finds it.
- **"What shoppers will read" of an area names the first place that it answers for,** and "the district of their pincode" before it answers for any.
- **"What changes" of an area stands at the right, with "Show what changes" first and then "Save",** from the preview that exists, so nothing is saved before an admin has seen which pincodes move.
- **A new coupon asks its code first,** as question 1, and then the four questions of the pick. The labels of its fields are shortened as drawn: "Most off one order, in rupees (optional)", "All shoppers together (optional)" and "One shopper".
- **The reviews that wait are one page, `/admin/reviews`, and every review another, `/admin/reviews/every`,** with the status and the order of the old list. An old address of the list with filters opens "Every review" with the same filters, so no link breaks.
- **The review at the head of the queue is decided on the page,** with the four reasons as choices below "Publish, and show the next", and no window in between: the reason is chosen before the button, which is what the window asked for. One review's own page keeps its buttons and its window, for taking a review down, changing the reason, or publishing one that was not published.
- **Beside the review, the next five that wait,** each a link to its own page, and "See every review that waits" when more wait.
- **One account's title is the person's name, and its email address stands below it,** with the state beside the title. An account without a name has its email address as its title. The way back ends with the title, as on every page of #424.
- **The history's days are days in India,** the day of today named "Today, 30 December 2026". "More" at the end of a row opens in place, without JavaScript, with "Everything done to it" and the reference for support; a phone shows both on each card. A screen reader hears "from ₹18,999 to ₹17,999" where the eye sees an arrow, and an entry that changed no value says "Nothing".
- **The shared parts of look B stand in `web/src/app/admin/Look.tsx`** beside those of #426: `Question`, `RuleNow`, `Reads`, `Slip`, `Deciding`, `ChoiceTile`, `Columns` and `Way`, and `SaveRow` in its own file. The loading pages of reviews, accounts and the history show the same title as their page, so nothing jumps.

Design: [../design/low-level/issue-428-admin-settings-look.md](../design/low-level/issue-428-admin-settings-look.md).

## The look of admin's catalog pages: step by step (2026-12-30)

**Status: Owner decision, 2026-12-30, answering #425: "go with step by step, all as recommended".**
The owner picked option B of three drawn ones.
The answer, with the sizes, is the comment "The owner's pick, 2026-12-30" on #425.

- **The look: B, step by step.** A new product is entered in five steps, "About it", "Versions and prices", "Pictures", "Specifications" and "Check and sell", one page each, and it is a draft from the first step on. The lists are tables on a laptop and cards on a phone; the products have tabs by state; the stock asks "What happened?" first and its button says the number. #426 builds it, inside the frame of #424.
- **New parts, yes:** 1, many products at once from a spreadsheet, as drafts only, one line for each version, and a file with a mistake adds nothing and names each line that is wrong; 4, a form for a whole delivery, with one supplier and one bill number for all its versions, each version keeping its own line in its history; 6, a low-stock limit for each version, optional, a version without one keeping the limit of the shop.
- **New parts, no:** 2, links in a product's description; 3, tables in a product's description.
- **New parts, not at launch:** 5, serial or IMEI numbers of each unit; 7, an email when a version runs low.
- **The colours, the fonts and the theme stay as they are** (owner decision, 2026-09-13).

Design: [../design/low-level/issue-426-admin-catalog-look.md](../design/low-level/issue-426-admin-catalog-look.md).

## The admin's catalog pages in look B (2027-01-01)

**Status: Delegated choice, 2027-01-01, while building E16-13 (#426).**

- **The draft's own page is step 5, "Check and sell".** A draft has nothing to show yet but what it still needs, so its page names each part and the next step. Also possible: a sixth page of its own, one more page to find.
- **A step is done by what the product has, not by a visit.** A draft may be left with its pictures and no version, and its steps say so. Also possible: steps done in their order, which would say "done" of a step left half empty.
- **"Save and stop here" leads to the drafts,** where the draft waits for another day.
- **Step 2 ends with "Go on to the pictures" and "Stop here", without "Save",** because each version is saved when it is added. It shows the versions as a table with their stock, and deleting a version stays on the version's own page.
- **The tabs of the products are shortcuts of the state, and keep the search.** No count stands on a tab, as drawn.
- **The card as shoppers will see it is cut from step 5.** A second drawing of the shop's card would have to follow every change of the shop's; once on sale, "See it in the shop" opens the real one.
- **The pictures move with "Earlier" and "Later",** each beside its picture, in place of "Move up", because they stand in a grid and not in a column.
- **"From ₹9,999" is the lowest price that the API gives,** never computed on the website.
- **The number of products on sale in a category comes from the shop's own list** (`GET /api/v1/categories`, #436), in which a category at the top counts those inside it. No change of the API was needed. When that list does not answer, the page says "Not known" and still stands.
- **The specifications stand under a row of their heading wherever the heading changes,** so a heading may stand twice: "Move up" swaps a specification with the one above it across the whole category, and the order is the one that shoppers see.
- **Deleting a specification stands on its own page,** in "If it must go", and no longer in the list, so that a press beside "Change" deletes nothing.
- **A brand is added in a box above the list,** and the page of its own for adding (`/admin/brands/new`) is gone. It is deleted from the list, after a question, as from its own page.
- **The stock page asks "What happened?" first,** with "New units arrived" and "The number is wrong", and shows only the form of the choice.
- **"6 in the shop become 16." is the page's number and the typed one,** a sentence to read before pressing. What the page shows after is the API's answer.
- **The low-stock limit stands behind "Change this number",** the browser's own `<details>`, because it is changed rarely and the list is what the page is for.
- **The pictures of the two lists come with one call to media for each page,** never one for each line.
- **The products' list and the low stock show boxes while they load,** and a product's own pages none, so that a mistyped address answers "not found" at once. The list moves into the group `(list)` for that.
- **New parts 1, 4 and 6 have tickets of their own,** #460, #461 and #462, because each needs something new in the API; each is linked from #426.

Design: [../design/low-level/issue-426-admin-catalog-look.md](../design/low-level/issue-426-admin-catalog-look.md).

## The look of admin: side menu and next step (2026-12-30)

**Status: Owner decision, 2026-12-30, answering #423: "go with side menu and next step, all as recommended".**
The owner picked option B of three drawn ones.
The whole answer, with the sizes, is the comment "The owner's pick, 2026-12-30" on #423.

- **The look: B, side menu and next step.** A menu at the left in four groups on a laptop, which opens from the left on a phone; a start page with one list of what waits; the orders as a table with tabs by where they stand; and each order with its next step in a box of its own with one button, and cancelling apart from it. #424 builds it, and the pages of #425 and #427 stand inside its frame.
- **New parts, yes:** 1, correct a mistyped tracking number, with an email to the shopper and both numbers in the history; 3, a packing slip to print, without prices; 4, the day of delivery, typed by the admin, from which the 7 days of a return count; 8, the orders packed for the courier on the start page; 9, the cash not come yet on the start page; 11, find an order by the shopper's phone or email, each search kept in the history of changes; 13, private notes on an order, which only admins read, each with who wrote it and when; 14, "Refund again" when a refund failed, asking first and naming the amount.
- **New parts, not at launch:** 2, ship several orders at once; 5, the cash that the courier owes, with shortfalls; 6, a chart of orders for each day; 10, filters by state or pincode; 12, the orders as a file.
- **New part 7, a number for revenue: no,** until the accountant says which number is revenue.
- **The colours, the fonts and the theme stay as they are** (owner decision, 2026-09-13).

Design: [../design/low-level/issue-424-admin-orders-look.md](../design/low-level/issue-424-admin-orders-look.md).

## The admin's frame and its four pages (2026-12-31)

**Status: Delegated choice, 2026-12-31, while building E16-12 (#424).**

- **The frame is a layout of Next.js,** so the menu stays when an admin moves between pages and reads its numbers once for each page that loads. It shows only to an admin; anybody else gets the page alone, which answers "not found" or leads to signing in, as before. `AdminFrame` stays in every page as its `<main>`. Also possible: the menu inside every page, as before, where each of 45 pages would read the numbers itself.
- **Pills for the orders to pack and the reviews to check, and none for low stock.** The number of low stock needs every version on sale, read 100 at a time (#120), which is too much for every page. The start page shows it. No pill when a number is 0.
- **The numbers of the menu are read on the server and come on their own,** so a slow count never holds a page back. Moving by the menu keeps them until the next page that loads, and every step on an order loads the page again. Also possible: the browser asks after every move, two more calls for each page.
- **"News bar" (#438) joins the group "The shop",** being newer than the drawing.
- **The start page is titled "Start", as in the menu,** and its tab still says "Admin". "Everything in the admin area" and the sentence of each area are gone, because the menu names every area.
- **Parts 8 and 9 are two more numbers of the summary's one query.** "Packed, for the courier" lists the packed orders, the oldest first; "cash not come" lists the delivered orders whose cash is still to collect, the oldest first, with their worth.
- **The tabs of the orders are shortcuts of the status filter.** "To pack" is the confirmed orders, the oldest first, as the start page's link; "Returns" is the returns that wait for an answer. The status stays a field of the search, so that the other six statuses can still be listed. The order of the list stays a field too, because without JavaScript a choice takes effect only with "Search".
- **On a phone the filters and the days of the invoices are in a side panel,** behind "Filters" and "Days", as the shop's filters are.
- **The next step is one rule from the API's answers,** in the order: pack, ship, deliver, ship the replacement, deliver the replacement, record the cash, decide about the return, pay the cash back. The box holds every step that moves an order on in a fixed place, so that the sentence of a step just pressed stays in sight when the page loads again.
- **"Other steps" holds what is not the next step:** the parcel came back, ask for a return, decline a return. "If it must stop" holds only the cancel, last on the page.
- **The bars of an order in cash end with "Paid",** because the courier collects at the door. A cancelled order and one back with us have no bars, because they left the way; their status says where they stand.
- **On a phone the left column comes first, then the right one,** so the next step is first and cancelling last.
- **Where you are stands only on a page inside an area,** such as one order: the menu says it on the others.
- **The page beside the menu is up to 1,280 pixels wide,** in the middle of the room left, with 32 pixels at each side and 16 on a phone.
- **The pages of #426 and #428 keep their titles inside the new frame** until their own builds.
- **Parts 1, 3, 4, 11, 13 and 14 have tickets of their own,** each too large to build with the frame in one session, each linked from #424.

Design: [../design/low-level/issue-424-admin-orders-look.md](../design/low-level/issue-424-admin-orders-look.md).

## The bar with news above the header (2026-12-31)

**Status: Delegated choice, 2026-12-31, while building E09-21 (#438).**
The owner's pick of 2026-12-29 holds: one sentence that an admin writes, only for real news, no bar without one, and never "Hurry" or a countdown.
How it is built was settled here.

- **Catalog keeps the sentence,** in a table of one row, because only catalog tells the website about a change. Also possible: a service of its own for the shop's settings, which would hold one sentence.
- **At most 120 letters, plain text on one line.** The example of the pick has 71. Also possible: no limit, and then the bar is no longer thin on a phone.
- **An empty field takes the bar away,** with the same button "Save". Also possible: a second button, for something that an admin does a few times in a year.
- **No question before a save.** Nothing is lost: the history keeps the sentence before, and a second save puts it right on every page within seconds.
- **The bar is dark with white text and a megaphone, as drawn for the pick,** `background` on `foreground`, two colours of the theme at 14.89 to 1. The pair is new in the contrast test.
- **It scrolls away with the page,** and on a laptop the header stays, as before. Also possible: a bar that stays too, which would take 44 pixels from every page all day.
- **Shoppers cannot close it.** Closing would have to be remembered for each visitor, on pages that are the same for everybody.
- **The website keeps the sentence under a tag of its own, `news-bar`,** so a new sentence shows on the next page and makes no list of products old.
- **The history of changes shows the sentence before and after,** because every page showed it.

Design: [../design/low-level/issue-438-news-bar.md](../design/low-level/issue-438-news-bar.md).

---

## The tiles and the menu with each category's face (2026-12-30)

**Status: Delegated choice, 2026-12-30, while building E09-20 (#437).**
The owner's pick of 2026-12-29 holds for the tiles and the menu, word for word in the ticket.
How it is built was settled here.

- **While the page loads, the sage box of the final size is the grey box,** for the pictures, the only part that arrives after the page. The front page gets no page of grey boxes (`loading.tsx`): the tiles come with the header, from the one kept answer that every page reads, and Next.js would send visitors without a script nothing but the grey boxes. Also possible: such a page, which would flash for a moment on every visit.
- **The button that opens the categories inside is the browser's own `<details>` and `<summary>`,** closed at first, so it works without our script, as the rest of the menu does. Also possible: a button of our own, which needs the script.
- **A tablet keeps the phone's picture height of 136 pixels until 1,024 pixels,** because its three tiles in a row are no wider than a phone's two. The categories inside start there too, as since #408.
- **The pictures of the first row load at once, and the first one before anything else,** because they stand on the first screen; the new products below are no longer first.
- **The number stands in words under the name, "1 product" and "14 products", as India writes numbers.** The menu's list of categories inside shows the bare number, as the pick draws it, and a screen reader hears its word too.
- **The speed test counts the middle value of each number among its three runs of Lighthouse,** as its comment always said ("one run can be unlucky, so the middle one of three counts"). It took Lighthouse's middle run, which is the middle one by other timings, so its blocking time could be the worst of the three: 190, 102 and 56 milliseconds on `development`'s front page on 2026-12-30, 10 short of the limit. The limits are unchanged.
- **The menu is 340 pixels wide on a phone and 400 on a laptop, but at most eleven twelfths of the screen,** so a strip to press beside it always stays.

Design: [../design/low-level/issue-437-category-tiles.md](../design/low-level/issue-437-category-tiles.md).

---

## E-way bills (2026-12-30)

**Status: Delegated choice, 2026-12-30, while building E14-12 (#431).**
The owner's answer of 2026-12-29 on #403 holds: the shop has no chartered accountant, and a question of GST is settled by what is correct and what the market accepts.
Rule 138 of the CGST Rules asks for an e-way bill before goods of more than ₹50,000 move, for a sale and for a replacement alike, so the shop refuses to ship such a parcel without its number.
None of the choices below changes what the shop is, and each errs on the side of the law, so none was asked.
The design, with its sources, is [issue-431-e-way-bills.md](../design/low-level/issue-431-e-way-bills.md).

- **The limit inside the shop's state is ₹50,000, the same as for a parcel to another state,** as published tables of the states' limits give it. The state's notification itself could not be read, and the choice does not depend on it: no state asks below ₹50,000.
- **One setting for every parcel,** one row of `orders.eway_bill_rule`, which the code and the database's rules both read, from ₹1 to ₹50,000 and changed only by a migration. Also possible: a setting of the API's configuration, which the database cannot read; an admin's form, which nobody needs while the law's number stands; two limits, inside and outside the state, which today are the same.
- **From ₹50,000 itself, not from one paisa more,** though the rule says "more than": an e-way bill below the limit breaks no law, and a parcel held on the road costs far more.
- **The value of a sale is the order's total, fees included;** the value of a replacement is its goods with the GST that the invoice charged, though its challan prints them without GST. Both err on the safe side.
- **The number is twelve digits, spaces and dashes taken out,** checked and kept also below the limit, and one number names one parcel of one order. Also possible: refusing one below the limit, which the law allows.
- **The e-way bill number is part of the parcel:** the same courier, tracking number and number continue a shipping, another number is another parcel, and the limit is not asked again once the request is written.
- **The admin types it in the ship dialog, which offers the field only when the parcel needs it,** and the admin's page shows it under the parcel. Nothing is printed on the invoice or the challan, and the shopper never sees it.

## A category's icon, picture and number (2026-12-30)

**Status: Delegated choice, 2026-12-30, while building E09-19 (#436).**
The owner's pick of 2026-12-29 holds: an uploaded picture, and an icon from a fixed set of 24 until there is one; the real number of products on sale; a parcel when no icon is chosen.
How it is built was settled here.

- **The picture is kept as a product's pictures are:** the media service keeps it in three sizes, and the catalog keeps only its id. Also possible: a store of its own for categories, which would repeat everything of #108.
- **The 24 icons are named by what they show, such as `PHONE`,** and the website draws each with one of Lucide's drawings. Also possible: Lucide's own names, which Lucide changes now and then. The list, with the reason for each, is in the design.
- **Only a category at the top has a picture and an icon at launch,** because only it has a tile. The database checks it too.
- **A category with a picture or an icon cannot move into another one;** the admin takes them away first. Also possible: dropping them without a word.
- **The picture wins over the icon, and both are kept:** removing the picture brings back the icon chosen before.
- **The number counts the products on sale in the category and in those inside it, each once,** the same number as its own list without a filter (#112).
- **A change tells the website the tags of the category, `home` and `search`.** `home` is the kept list of categories that every page shares.
- **The picture has no text for people who cannot see it,** because the category's name stands beside it and says the same.
- **The look has a form and an address of its own on the category's page** (`PUT .../categories/{id}/look`), like a product's pictures beside its details. Both count up the category's one version, so neither undoes the other.

Design: [../design/low-level/issue-436-category-picture.md](../design/low-level/issue-436-category-picture.md).

## Shipping and delivering a replacement (2026-12-29)

**Status: Delegated choice, 2026-12-29, while building E14-14 (#435).**
"The GST papers of a replacement" and "The delivery challan of a replacement" below hold: nothing is charged, refunded or invoiced again, and the replacement leaves with the challan of the order's invoice.
None of these choices is about money, the law or the owner's accounts, so none was asked.
The design is [issue-435-ship-replacement.md](../design/low-level/issue-435-ship-replacement.md).

- **Two new statuses, `REPLACEMENT_SHIPPED` ("Replacement shipped") and `REPLACED` ("Replaced"),** each moved to by an admin with no note, and `REPLACED` is the end. An order whose replacement is on its way is under way, so its shopper keeps the account until it arrives (#167). Also possible: moving the order back to `SHIPPED` and `DELIVERED`, which would open a second window for a return and mix the sale's parcel with the replacement's.
- **A ship request of its own, in a table of its own,** `orders.replacement_ship_requests`, written first under the order's lock, as a sale's (#149). Also possible: a second row in `orders.ship_requests`, whose key is the order, so it allows one.
- **The challan is checked before the request and issued after it.** `InvoiceApi.requireChallanIssuable` answers `invoice_taken_back` or `invoice_settings_incomplete` while the order can still wait, and no challan exists for goods that never left. Also possible: issuing first, which leaves a challan behind when a later step is refused.
- **Units that the sweeper gave back are held again by the ship step,** with a key made from the reservation given back, so two presses at once share one, at most three times; when too few are free, `replacement_out_of_stock` and nothing is written. Also possible: refusing always, which leaves an accepted replacement that nobody can ship.
- **Each parcel of an order is marked delivered by the key that recorded it** (`ShippingApi.markDelivered(order, key, at)`), so a late listener of the sale never marks the replacement's parcel. Pages pick a parcel by its place: the sale's first, the replacement's second. Also possible: a column that says which parcel is which, which the place already says, because no order has a third.
- **The ship step marks the sale's parcel delivered first** when its listener is late, because one order has one parcel on its way at a time (`shipments_one_active_for_an_order`).
- **A credit note may still follow a challan,** in the database as #434 left it. Nothing in #435 asks for one, but a later ticket that turns a replacement into a refund, or takes back one that came back undelivered, will.
- **Marking the replacement delivered asks for no cash:** the cash of an order in cash was recorded before its return was accepted, and the replacement costs nothing.
- **Two emails, "Your replacement for order .. is on its way" and "The replacement for order .. was delivered".** The first names the courier, the tracking number, the link and the challan's number, and says that nothing is to be paid.
- **The shopper downloads the challan by their order,** `GET /api/v1/orders/{number}/delivery-challan`, as the invoice and the credit note. The shopper's copy of their data has `deliveryChallans`, each with its number, its order, its invoice, its moment and its value, and the challan rows stay when the account is deleted, as invoices do.
- **"Ship the replacement" has its own sentence for `replacement_out_of_stock`:** "The shop has too few in stock to ship the replacement now. Once more arrive, ship it again." The sentence of the code offers a refund, which an accepted replacement no longer can.

## The look of the shop: the shop window (2026-12-29)

**Status: Owner decision, 2026-12-29, answering #407: "go with the shop window, all as recommended".**
The owner found the pages plain, asked for designs first, and picked option B of three drawn ones.
The whole answer is the comment "The owner's pick, 2026-12-29" on #407.

- **The look: B, the shop window.** Large tiles of the categories on a soft gradient, a header of two rows on a laptop, and a sage footer with who sells on a white card. #408 builds the shared look, and the designs of #409 to #427 follow it.
- **The four faint pairs,** each with a colour that the theme already has. This replaces "Text that is hard to read" (2026-12-20) for all four.
  - Links in a text: `secondary-foreground` with a line under them (7.93 on white).
  - A second line on a `muted` panel: `foreground` (13.72).
  - Success: a word in `foreground` beside a `success` sign (14.89 for the word).
  - The focus ring: `primary-dark`, with the gap that it has today (3.49 on white).
- **A picture or an icon for each category: yes,** an uploaded picture, and an icon from a fixed set of 24 until there is one.
- **A thin bar with news above the header: yes,** one sentence that an admin writes, and no bar without one.
- **A large banner, and products picked by an admin: not at launch.**
- **Real facts about the shop: yes, once the owner gives them,** and nothing is shown until then.
- **WhatsApp in the header:** only if somebody answers it every day, and not shown until the owner says so and gives the number.
- **Social media in the footer:** only pages that are really kept, and not shown until the owner names them.
- **A dark look: no.**
- **The width:** pages are 1,280 pixels wide on a laptop, with 32 at each side, and have 16 at each side on a phone.
- **The colours, the fonts and the theme stay as they are** (owner decision, 2026-09-13). Every answer above uses colours that the theme has.

Design: [../design/low-level/issue-408-category-look.md](../design/low-level/issue-408-category-look.md).

## Building the shop window (2026-12-29)

**Status: Delegated choice, 2026-12-29, while building E09-16 (#408).**

- **#408 is split, because the whole look is more than one session.** #408 builds the width, the four pairs, the header, the footer, the cards of products and the front page's first part, in the website alone. #436 gives a category its icon, its picture and its number of products on sale in the API and admin, #437 shows them in the tiles and the side menu, and #438 builds the bar with news.
- **32 pixels at each side begin at 640 pixels wide,** where a tablet has the room. Below that, 16.
- **Every page that was 1,024 pixels wide takes the new width.** Pages that are narrow for reading (the orders, the confirmation, the page that pays) stay narrow until their own designs, and admin keeps its frame until #423 and #425.
- **A product's picture stays on white,** and not on sage as drawn. Every picture is a JPEG without see-through parts, so on sage it would show as a white box.
- **The discount on a card comes after the price in the page,** so a screen reader says the price first, and only its place on the screen is the picture's corner. A press on it opens the product, as anywhere else on the card.
- **"Wishlist" in the header on a laptop only;** on a phone it stays in the footer, as the pick drew it.
- **When the categories do not fit the header's second row, the row scrolls sideways inside itself,** and the page never gets wider. Also possible: a "More" button, which hides categories behind one more press.
- **The whole header stays in sight on a laptop,** as since #118. Also possible: only its first row, which would split the header into two landmarks.
- **The quiet words of who sells stay `muted-foreground`,** on the white card (4.67), because the pick changed only a second line on a `muted` panel.
- **The icon in the round sign of a message and of the order's confirmation takes `foreground`,** because it stood as `muted-foreground` on `muted`, a refused pair, and the pick draws dark text on every quiet panel.
- **The browser tests let only the teal half of the shop's name in the logo through axe's check of contrast,** because WCAG asks no contrast of a logo. Nothing else is let through.
- **`--ring` keeps its value in the theme, and nothing uses it any more.** No value of the theme changes.

Design: [../design/low-level/issue-408-category-look.md](../design/low-level/issue-408-category-look.md).

## The delivery challan of a replacement (2026-12-29)

**Status: Delegated choice, 2026-12-29, while building E14-13 (#434).**
"The GST papers of a replacement" below holds: a challan of the shop's own series, with what Rule 55 lists and no GST.
How it is built was settled here, with Rule 55 of the CGST Rules read in full on CBIC's site on 2026-12-29.
None of it is about money, because a challan charges nothing.

- **The consigner is the shop as its tax settings stand when the challan is issued,** with their signature, copied into the challan. A challan records goods that leave now. Also possible: the seller and the signature of the first invoice, which a shop that moved to another state would no longer be.
- **Only the lines of goods of the first invoice, at their taxable value.** The delivery fee and the fee for cash are services, and no service travels. Also possible: every line of the invoice.
- **One copy, with no mark.** Rule 55(2) asks for three marked copies "in case of supply of goods", and a replacement is no supply. Also possible: three copies marked as for a supply.
- **The place of supply always stands on it,** as on an invoice. Rule 55(1)(viii) asks for it only between states, and it does no harm within one. Also possible: only between states.
- **An invoice that a credit note took back gets no challan** (`409 invoice_taken_back`), also in the database. Nothing stands that a replacement could replace. A credit note after a challan is not refused, because a replacement parcel that comes back may still need one (#435).
- **One challan for each invoice,** which is one for each replacement, because a replacement of a replacement is cut (#403).
- **`DC` is reserved,** as `CN` is: no invoice prefix may be `DC`, and the database refuses an invoice whose number begins with it.
- **In GSTR-1, the challans are read in a query of their own,** in one read-only transaction with the invoices and credit notes at REPEATABLE READ, so the export still shows one moment. They stand only in table 13, as "Delivery Challan in cases other than by way of supply (excluding at S no. 9 to 11)", the words of row 12 of that table in the form. `summary.csv` counts them in a row of their own. They are not in `documents.csv`, which lists papers with their GST rates.
- **The admin's list of invoices names each invoice's challan,** with a button for its PDF, as it names a credit note, and the search finds its number. No page of its own.
- **What the shopper gets of a challan moves to #435:** the download at `GET /api/v1/orders/{number}/delivery-challan`, its number in the order's answers and pages, and the part `deliveryChallans` of the shopper's copy of their data (#166). No challan can exist before #435 issues it, and #435 builds the shopper's page of a replacement. Also possible: building them here, tested without a real replacement.
- **Whether an order is replaced is checked by `order`,** in #435's ship step, because `invoice` cannot ask (Rule 7). `InvoiceApi.issueChallan` issues for the order that its caller names, as `issueCreditNote` does.

## The GST papers of a replacement (2026-12-29)

**Status: Delegated choice, 2026-12-29, for E14-11 (#403).**
The owner has no chartered accountant, and said on 2026-12-29: "you do what is correct and market accepts it".
So the answer comes from the law's own texts, read in full, and from what sellers already do.
It stands with its sources on the ticket: https://github.com/Softogram/polluxkart/issues/403#issuecomment-8175134410

- **The first invoice stays: no credit note, no new invoice, no GST and no reversal of input tax credit** (the GST that the shop paid on its stock).
  CBIC Circular 195/07/2023-GST, S. No. 1 and 2: the value of the first sale "includes the likely cost of replacement", so a replacement "without separately charging any consideration" bears "no further GST", and the input tax credit stays. Circular 216/10/2024-GST, paragraphs 3.2 and 3.3: the same "where the goods as such are replaced".
  Also possible: a credit note and a new invoice at the same price (B), or a new invoice at no charge (C), each with papers that the law does not ask for.
- **Only the same item at no charge:** the same product, HSN code and tax rate. Another item, or any extra money, is a new sale with an invoice of its own, and stays out.
- **The replacement unit travels with a delivery challan** (Rule 55(1)(c) of the CGST Rules: goods that move "for reasons other than by way of supply"), **from a number series of the shop's own for each financial year, at most 16 characters,** carrying what Rule 55 lists, the first invoice's number and the reason.
  Accounting software made for Indian sellers does the same (Zoho, "Replace damaged items using delivery challans").
- **The challans are counted in table 13 of the GSTR-1 export (#158),** as delivery challans for reasons other than a sale.
- **The unit that comes back is no sales return for GST, so no credit note.** It is checked as any return is (#401): back on sale if it passes, written off with a note if not.
- **A challan worth more than ₹50,000 needs an e-way bill** (Rule 138), as a sale does: #431.

The circulars speak of a warranty from the maker or the supplier.
The shop's promise, a replacement of an item that arrived damaged, faulty or wrong, is the seller's own promise made with the first sale, and the price already paid covers it in the same way.

## A replacement in place of a refund (2026-12-29)

**Status: Delegated choice, 2026-12-29, while designing E14-11 (#403).**
The owner decided on 2026-12-22 (on #169) that the shopper chooses a replacement of the same item or a full refund.
How it is built was settled here.

- **Three tickets:** #403 accepts the return with a replacement and holds its stock, #434 (E14-13) is the delivery challan, and #435 (E14-14) ships and delivers the replacement and issues its challan in the same step. So nothing ships a replacement without its challan. Also possible: one ticket of three sessions, or a split that ships before the challan exists.
- **A second parcel of the same order,** not a new order. The challan names this order's invoice, and an order of ₹0 would break the rules of an order and stand in the shopper's list as an order that they never placed. Also possible: a new order with its own number, which the ticket asked about.
- **The admin records the shopper's choice when accepting the return,** with "Send a replacement" beside "Accept the return". At launch the shopper asks by phone or email (#151), and may change their mind until the item is back. Also possible: the choice recorded when the return is asked for, which a later call would make stale.
- **A status of its own, `REPLACEMENT_DUE`,** reached from `RETURN_REQUESTED` by an admin. `RETURNED` stays an end whose rules say that the money goes back. #435 adds `REPLACEMENT_SHIPPED` and `REPLACED`.
- **A replacement of a cash order waits for its cash to be recorded,** as a refund does (#401), so the shop sends a second unit only for money it holds. The cash stays collected, and the database keeps it so.
- **The replacement's units are held when the admin presses,** for every unit of every line, and committed by a listener after the move. So an admin learns at once that the shop has none to send, while a refund can still be offered (`409 replacement_out_of_stock`). Also possible: holding them when it ships, which could leave an accepted replacement with nothing to send.
- **The replacement's stock is a second reservation of the same order,** and the rule of one reservation at a time now counts only reservations that hold stock (`ACTIVE`, `COMMITTED`). A consumed reservation holds nothing. Also possible: a reservation under an id of its own, which would put an id that is no order where inventory keeps an order's.
- **Two admins at once:** the second hold of the same order is refused while the first holds, as `409 replacement_in_progress`, and a press that lost gives back what it held.
- **The record of the check is #401's, `orders.returned_lines`,** for both choices, and the replacement has a table of its own, `orders.replacements`, with its move and its reservation.
- **A separate address, `POST /api/v1/admin/orders/{number}/return-replacement`,** because it is another move with other refusals.
- **One email, keyed by the order,** that says the same item comes again at no charge and nothing is refunded. #435 sends the emails of the parcel.

Design: [../design/low-level/issue-403-replacement.md](../design/low-level/issue-403-replacement.md).

## Paying back the cash of a returned order (2026-12-29)

**Status: Owner decision, 2026-12-29, for how the shopper gives the details (answer A on #402); Delegated choice, 2026-12-29, for the rest, while building E14-10 (#402).**
A returned order paid in cash owes its whole total (#401).
An admin sends it from the shop's bank and records it once.

- **The shopper gives the UPI ID or bank account by phone or by email, and the admin types it into the record of the payback** (owner decision, 2026-12-29, answer A on #402). Also possible: a form on the shopper's order page (B), or both (C).
- **One step, after the money left:** the admin records what was sent, how, where and the bank's reference, once. Also possible: two steps, the details first and the payment later, which keeps the details in the shop for longer and adds a state that can be left half done.
- **The admin types the amount, and it must be the whole total,** so that a mistake on the bank's receipt is caught before the books hold it. Also possible: the amount filled in by the page, which no admin would check.
- **Two ways, UPI and bank transfer, and only what each needs:** a UPI ID, or an account number and an IFSC. No name of the account's holder is kept. Also possible: the holder's name too, which is personal data that the bank's reference makes unneeded.
- **The form of each field is checked by the page, the API and the database,** and a field of the other way is refused rather than ignored.
- **The details stand only in the record of the payback,** shown to admins and in the shopper's copy of their data, never in the email, an event, the audit log or a log line.
- **They are forgotten when the shopper deletes the account,** and the amount, the way, the bank's reference, the admin and the moment stay with the order for its 8 years. The question for the lawyer, whether the details may go sooner than the books, is asked on #402, and nobody waits for it. Also possible: keeping them with the order for 8 years.
- **The account's row and the forgetting take one moment, that of the event `AccountDeleted`,** so the two never differ by the milliseconds between two readings of the clock.
- **The email names the amount, the way and the bank's reference,** keyed by the order, because an order is paid back once at most.
- **The record has a table of its own,** `orders.cash_paybacks`, beside `orders.cash_collections` of #150.

Design: [../design/low-level/issue-402-cash-paid-back.md](../design/low-level/issue-402-cash-paid-back.md).

## Seller details in the footer (2026-12-29)

**Status: Delegated choice, 2026-12-29, while building E17-03 (#171).**
The owner decided on 2026-09-17 what shoppers see: the legal name beside the brand, a support email and phone without opening hours, and the owner as the grievance officer with the printed name and designation of the GST certificate.
How it is built was settled here.
Two questions about the law are asked on #171 for the owner's lawyer (#173), and nobody waits for them: whether a footer on every page is "clear and accessible" enough under rule 4(2) of the Consumer Protection (E-Commerce) Rules, 2020, and whether one email and one mobile number are enough contact details for customer care and the grievance officer.

- **The footer reads the legal name, the GSTIN, the registered address and its state from the tax settings of #154,** so the footer and the invoices never disagree.
- **Customer care and the grievance officer are typed in beside them, in a table of one row with a version of its own.**
  So a form of the details that does not know these fields never empties them, also on an old website during a release, and neither form makes the other look old.
  Also possible: more columns in the table of the tax settings, which an old form of the details would have emptied.
- **All four fields or none, and a page shows all of the seller or nothing,** never half of it. The database refuses half a contact.
- **One email and one mobile number serve customer care and the grievance officer,** because the owner is both. The public answer still names the officer's own email and phone, so another officer later changes the settings and not the website.
- **The phone is a mobile number of India, as in the address book.** `+91`, a `0`, spaces and hyphens are put right, and the page writes it as "98765 43210". A landline or a toll-free number is refused until the shop needs one.
- **The grievance officer stands in the footer directly,** with the name, the designation, the email and the phone, because rule 4(4) says "display". Also possible: a link to `/grievance`, which comes with #170.
- **A tap on the email opens the email app, and a tap on the phone calls it** (`mailto:` and `tel:+91...`).
- **No page of admin shows the footer details.** Admin has a frame of its own, and nobody buys there.
- **`GET /api/v1/seller` answers everybody, with 200 and `{"seller": null}` until all of it is there.** It never names the invoice prefix, the signature or what is missing.
- **The website keeps the answer for all visitors under the tag `seller`, and hears of a change at once,** as #72 settled for every page.
  invoice publishes `SellerChanged`, the program passes it on as catalog's `SellerOutdated`, and catalog tells the website, because invoice may not depend on catalog (Rule 7 of the service boundaries) and changing that is the owner's.
  A new invoice prefix or signature changes no page, and tells nobody.
- **The changes of the contact are in the history of changes, with their values,** as the legal name and the GSTIN are, because every page shows them.
- **The ticket's "a missing value stops the build or the start" became "a page shows nothing half, and `/admin/tax-settings` says what is missing".** The values are typed in on a running shop, after it started. The launch checklist (#186) gets a line that the real shop's footer shows the seller before it opens.

Design: [../design/low-level/issue-171-seller-details-footer.md](../design/low-level/issue-171-seller-details-footer.md).

## Accepting a return (2026-12-28)

**Status: Delegated choice, 2026-12-28, while building E14-09 (#401).**
Accepting a return is the step after an item that a shopper sent back is with the shop and checked (#151).
The ticket asked no new question: #151's answers hold, and the owner's answers on #169 decide the refunds.
It proposed three things, built with the recommended option, and the rest was settled while building it.

- **The refund is the whole total, delivery included,** as a parcel that came back is refunded (#152), because the owner decided a full refund (#169). Also possible: the goods without the delivery fee, which the owner's "full refund" does not say.
- **A unit that fails the check is written off, and the return is still accepted, with a note why** (asked on #151). Also possible: declining a return whose item fails the check, which leaves the shopper without their money for an item that arrived damaged.
- **An order paid in cash is accepted only once its cash is recorded,** and the request is refused with `cash_not_recorded` until then, while the page says that the cash must be recorded first. Also possible: accepting it at once and owing cash that the courier may not have paid yet.
- **The cash of a returned cash order is owed in the move's transaction** (`REFUND_PENDING`), so a returned cash order never stands without its debt; #402 pays it. Also possible: a listener after the move, which could leave the order returned and owing nothing until it ran.
- **The item and its check are one step, in one dialog,** as for a parcel that came back.
- **The dialog's fields of units back start empty,** so the admin types what they found. Also possible: every unit, as #152's dialog starts, which could put a damaged unit back on sale with one press.
- **The reservation of the order gets a status of its own, `RETURNED`, and the units back the movement `RETURN`,** so the history of stock tells a return from a parcel that came back undelivered. Also possible: the status `SENT_BACK` of #152 for both.
- **What came back of each line has a table of its own,** `orders.returned_lines`, beside `orders.sent_back_lines`, and the check of each line is one type for both, `UnitsCheck`.
- **The keys of the refund and the email are made from the order,** because an order is returned once at most.
- **The email in cash promises the cash back to a UPI ID or bank account within 7 working days, and that the shop gets in touch to ask which one,** as the owner decided on #169. How the shopper gives them is asked on #402.

Design: [../design/low-level/issue-401-accept-returns.md](../design/low-level/issue-401-accept-returns.md).

## The GSTR-1 export (2026-12-28)

**Status: Delegated choice, 2026-12-28, while building E15-05 (#158).**
GSTR-1 is the regular return in which the shop's accountant tells the tax office what the shop sold.
Five questions touch the law, so they are asked on #158 with a recommendation, for the owner and the chartered accountant.
Nobody waits for the answers: the recommended option is built, and the accountant looks at the first real export before anything is filed (#159).

- **Asked: an admin chooses a month or a quarter,** because a small shop may file either way.
- **Asked: one ZIP with CSV files,** named and laid out like those of the government's offline tool, with a list of all papers and a summary beside them.
  Also possible: one spreadsheet file, or the JSON file that the portal reads.
- **Asked: a sale is listed one by one above ₹1 lakh,** GST included, and only to another state, as the law says since 1 August 2024. It is a setting, `POLLUXKART_GSTR1_LARGE_SALE_ABOVE_RUPEES`.
- **Asked: a credit note counts in the month in which it was issued.** It may bring a sum below zero. One after the law's deadline stands in no table and is marked.
  Also possible: taking it off the month of its invoice, which was filed already.
- **Asked: the fees for delivery and for cash have rows of their own without an HSN code,** which the accountant fills in.

Settled while building it:

- **An export that does not add up fails.** Also possible: a file with a warning, which somebody would file one day.
- **It leaves out the buyers and the names of products.** The return wants neither.
- **It is a `POST`, and each one is in the history of changes,** because it takes the shop's sales out of the shop.
- **The file is made anew each time and kept nowhere.** The papers never change, so an export of a month that is over always holds the same numbers.
- **The page offers this financial year and the one before.** The API takes every month since 2000.
- **Two GSTINs in one period get a folder each.** Also possible: an error, which would leave the accountant without the numbers of the month in which the shop moved.

Design: [../design/low-level/issue-158-gstr1-export.md](../design/low-level/issue-158-gstr1-export.md).

## Stars on product cards (2026-12-28)

**Status: Delegated choice, 2026-12-28, while building #396.**
Neither of the ticket's questions is about money, the owner's accounts or something that cannot be undone, so each is settled by an agent, as the owner said on 2026-12-19 and 2026-12-20.

- **The website asks review once for the stars of all products of a page, at most 100.** Also possible: catalog's answer for a list carries them, which would need a copy of the sums in catalog, because catalog may not ask review.
- **A list's stars are kept under the tag of every product in it,** so the news that a review of a product was published or went reaches exactly the lists that show it. Also possible, and what the ticket recommended first: that news also names the category, the brand and the front page, which would make the website ask again for whole lists of products that did not change.
- **A card without a published review shows nothing about reviews:** no grey stars, no 0 and no "No reviews yet". Also possible: those words on every card, which in a new shop would stand everywhere and say nothing.
- **When review does not answer, a list opens without stars.** Also possible: an error page, which would keep shoppers from the products.
- **The wishlist and the comparison show no stars yet.** The ticket names lists, the search and the front page.

Design: [../design/low-level/issue-396-stars-on-cards.md](../design/low-level/issue-396-stars-on-cards.md).

## A return asked for and declined (2026-12-28)

**Status: Delegated choice, 2026-12-28, while building E14-06 (#151).**
A return is a delivered order that the shopper sends back because something is wrong with it.
The ticket asked ten questions. The owner answered five on #169 ("Returns (2026-12-22)" below).
Three of the others touch money or the consumer law, so they were asked on #151 the same day with the recommended option, which is built or planned; nobody waits for the answer.
The rest are settled with the recommended option.

- **The shop arranges the item's way back and pays for it** (asked on #151). Also possible: the shopper sends it at their own cost, a charge that would have to stand in the returns policy before the order is placed.
- **The 7 days are counted in days of India, to the end of the seventh day after the day of delivery** (asked on #151): delivered on 2 January, a return may be asked for until 23:59:59 on 9 January, IST. Also possible: exactly 168 hours from the moment of delivery, which no shopper can work out from a date.
- **An item that the shopper damaged is declined with the reason, and goes back to them; a unit of an accepted return that fails the check is written off** (asked on #151, built with #401). Also possible: accepting every return and writing off what fails.
- **At launch an admin records the return** after the shopper contacts the shop, because self-service returns are cut from the launch. The table of moves says that an admin makes the move from `DELIVERED` to `RETURN_REQUESTED`, until E20-05 brings the shopper's own button. Also possible: a button in the shopper's account now, as the order service's document said.
- **The reasons are the owner's three:** it arrived damaged, it does not work, it is not what was ordered. No photos, which need uploads. Also possible: a longer list with a change of mind, which the owner ruled out.
- **Whole-order returns only.** Also possible: some lines of an order, which the launch table of the commerce skill leaves out.
- **A decline's reason is typed by the admin, and the shopper reads it in the email.** Also possible: a short list of reasons, which cannot say what the admin found.
- **A declined return may be asked for again while the window is open,** counted from the delivery still.

Settled while building it:

- **The number of days is a setting of the server** (`polluxkart.returns.days`, 7), not an admin page, because the returns policy promises it and it changes with that text. Also possible: a page like the delivery fee's, which could make the site and the policy disagree.
- **The window starts at the order's own move to `DELIVERED`,** which is the parcel's moment of delivery (#150), so order asks no other service. **Since 2027-01-02** the window counts from the day that the admin gave with that move (#455).
- **The reason has a table of its own,** `orders.return_requests`, one row for each request, because the history's reason is an admin's cancel reason.
- **#151 was split in four:** the request and the decline (#151), accepting (#401), paying back cash (#402) and replacements (#403), because the whole return is more than one session.

Design: [../design/low-level/issue-151-returns.md](../design/low-level/issue-151-returns.md).

## Returns (2026-12-22)

**Status: Owner decision, 2026-12-22, in a Claude Code session, recorded on #169 ("Owner's answers, 2026-12-22").**
Quoted from there:

- "**Return window:** 7 days from delivery, only for an item that arrived damaged or faulty, or the wrong item. No returns for a change of mind."
- "**A faulty, damaged or wrong item:** the shopper chooses a replacement of the same item or a full refund."
- "**Exchanges:** only as that replacement. There is no exchange for a different item."

The refunds of returns are in "Refunds (2026-12-22)". Built from #151 on; the replacement is #403.

## Admins publish or reject reviews (2026-12-27)

**Status: Delegated choice, 2026-12-27, while building E16-02 (#161).**
None of the ticket's questions is about money, the owner's accounts or something that cannot be undone, so each is settled with the recommended option, as the owner said on 2026-12-19 and 2026-12-20.
The law is the reason for the first two: the consumer rules and the CCPA's guidelines forbid manipulated reviews (compliance.md, section 2), and BIS IS 19000:2022 asks that good and bad reviews are moderated alike, by rules written down in advance, and that the author learns why.

- **An admin who does not publish a review chooses one of four fixed reasons, all about the words: abusive, hateful or obscene words; personal details; not about this product; advertising or a link.** Also possible: a reason typed by the admin, which could quote the review or say "negative". Few stars, a complaint, or a bad word about the shop, the delivery or the price are never a reason, and the dialog says so.
- **The shopper's form says before they write which reviews are not published.** Also possible: a page of rules of its own, which #171 may still add.
- **The shopper reads "Not published" and the reason beside their review, and in the copy of their data. No email.** Also possible: an email, which would be the shop's first about reviews and waits for the review of every email (#174).
- **An admin never changes the words of a review.** Also possible: editing, which would put the shop's words under the shopper's name.
- **A published review can be taken down, with a reason from the same list, and one that was not published can be published after all, or get another reason.** Also possible: decisions that cannot be undone, which would let an admin's mistake hide an honest review.
- **A decision names the status and the revision that the admin read, and is refused when another admin decided first or the shopper changed the words meanwhile.** The same decision twice writes nothing the second time.
- **Who decided and when are kept with the review, besides the history of changes.**
- **The dashboard counts the reviews that wait, with the day of the oldest.**
- **No event `ReviewPublished`.** Catalog hears `ProductPageOutdated`, and nothing else needs to know.

Design: [../design/low-level/issue-161-review-moderation.md](../design/low-level/issue-161-review-moderation.md).

## A parcel that comes back (2026-12-27)

**Status: Delegated choice, 2026-12-27, while building E14-07 (#152).**
RTO (return to origin) is a parcel that the courier could not deliver and brought back to the shop.
The ticket asked five questions.
Three touch money, consumer law or what the shop is, so they were asked on #152 the same day with the recommended option, which is built; nobody waits for the answer.
The other two do not move money, and are settled with the recommended option.

- **A prepaid order is refunded in full as soon as an admin records the parcel back** (asked on #152), with the same refund as a cancel (#145). Also possible: a second step after an admin spoke to the courier and the shopper, which can be forgotten while the shop holds money for goods that the shopper never got.
- **The delivery fee goes back too, and the shop charges nothing for the courier's way back** (asked on #152): the refund is the order's whole total. Also possible: a fee for a failed delivery, which would have to be shown before the order is placed.
- **No reshipping at launch** (asked on #152): the order ends at "Back with us", and a shopper who still wants the item places a new order. Also possible: sending the same order again, which needs a second invoice for one order.
- **An admin says, for each line, how many units passed the check and go back on sale.** The others are written off with a note that says why, and never go back on sale. Also possible: every unit back without a check, which puts damaged goods on sale.
- **The email says that the parcel came back undelivered,** for a prepaid order that the whole amount is being refunded and when banks usually show it, for a cash order that there is nothing to pay, and that the shopper may place a new order. The review of #174 reads it before launch.

Settled while building it:

- **The parcel and its check are one step, in one dialog.** Also possible: "came back" first and "checked" later, which leaves units off sale until somebody remembers the second step.
- **Units are counted per line of the order, with one note for the parcel.** Also possible: a reason for each unit, which a parcel of a few units does not need.
- **A unit that is written off writes no stock movement.** It left the shop's count when the parcel was shipped, and the order's record of the check keeps it. Also possible: putting every unit back and writing the failed ones off at once, two movements that cancel out and can raise a false "low stock" alarm.
- **The move comes first, and five listeners follow it:** the parcel, the credit note, the units, the refund and the email, each once and each tried again after a failure. So the move decides between "came back" and "delivered".
- **The note of the check is the note of the move,** so the order's history in admin shows it, and the shopper never sees it.

Design: [../design/low-level/issue-152-returned-to-origin.md](../design/low-level/issue-152-returned-to-origin.md).

## Reviews from shoppers who received the product (2026-12-27)

**Status: Delegated choice, 2026-12-27, while building E16-01 (#160).**
The ticket asked the owner eight questions. None is about money, the owner's accounts, the law or something that cannot be undone, so each is settled with the recommended option, as the owner said on 2026-12-19 and 2026-12-20.

- **Bought means that an order with the product was marked delivered.** Also possible: paid or shipped, which lets somebody review what never reached them.
- **A return keeps the right and the review.** Also possible: to take the review away, which loses the reviews of the worst products.
- **A review can be written any time after the delivery.** Also possible: a window of days.
- **A review is stars from 1 to 5, a title of up to 100 letters and a text of up to 2,000, all needed. No photos.** Shoppers may not upload files (E09-04).
- **A shopper may change or delete their review at any time. A change waits for an admin again, and is hidden meanwhile,** also when it was published.
- **The name shown is what the shopper writes into "Shown as", up to 40 letters, filled in with the first word of their account's name.** Review may not ask identity (Rule 7), and a surname need not stand on a page.
- **The newest published review comes first.** Also possible: by stars, which hides one side.
- **One review per product for all its versions, and it names the version bought.**
- **No email asks for a review.** It would be marketing, which needs the consent of #168.
- **Admins write no reviews,** because a review by the shop of its own goods is not independent.
- **Review's addresses are under `/api/v1/reviews`, not `/api/v1/products/{slug}/reviews`,** because no two services share a prefix, and they name the product by its id.
- **The summary is counted from the published reviews with each question, and there is no `rating_summaries` table.** A table can be wrong after two admins publish at once (#161), and counting a few rows of one product takes a moment.
- **Review publishes catalog's event `ProductPageOutdated`, and catalog tells the website,** as audit's `AuditEntry` belongs to audit. Rule 7 allows it, because review may depend on catalog.
- **`app` hears identity's `AccountDeleted` and asks review to forget the account,** because review may not depend on identity (Rule 7).
- **Stars on product cards wait for #396.** Until #161 they would show nothing.

Design: [../design/low-level/issue-160-verified-reviews.md](../design/low-level/issue-160-verified-reviews.md).

## A shopper deletes their account (2026-12-27)

**Status: Delegated choice, 2026-12-27, while building E16-08 (#167).**
The owner decided on 2026-12-22 (#169) that accounts are kept until the shopper deletes them, and orders and invoices for 8 years, also after that.
Two questions about the law are asked on #167 with what is built, for the owner and the chartered accountant, and nobody waits for them: whether the phone number on an order may go sooner than its invoice, and whether something of the account must be kept for a year.

- **The account goes at once.** Also possible: a week in which the shopper can change their mind. That keeps the data of somebody who asked for the opposite, and the last email reaches whoever did not do it themselves.
- **The order stays whole, with its name, address and phone number,** because it is the record behind the invoice.
  Also possible: to wipe what stands on no invoice.
- **Nothing is deleted while an order, a return or money is under way.** The page names each order and what ends it. A delivered order does not count, also while it could still be returned: the page asks to settle first whatever is wrong with one.
  Also possible: to wait for the end of the days for a return. Somebody who wants to leave would then wait for a right that they do not want.
- **The row of the account stays with its number and nothing personal,** because orders, invoices and the audit log name that number.
- **The database itself deletes what hangs on the account and refuses anything new for it,** so no code can forget a table. The shop's own login still may not delete a record of consent.
- **Records of consent go. The record that a deletion was asked and done stays,** and names nobody.
- **It takes the password, and for somebody who only uses Google a sign-in of the last ten minutes.** Wrong passwords count with those of the page of the password.
- **An admin's account cannot be deleted here,** as it cannot be changed here. The right is taken away on the server first.
- **A payment that comes late for a cancelled order of a deleted account is refunded,** although the shop would bring such an order back otherwise (#144). Nobody would hear of the parcel.
- **The same email address may begin again with an empty account.** A coupon that works once for each shopper then works once more. Also possible: to remember a fingerprint of each deleted address, which would be personal data kept for a few rupees.
- **The address leaves the list of those that get no email,** because it is personal data.

Design: [../design/low-level/issue-167-account-deletion.md](../design/low-level/issue-167-account-deletion.md).

## Reports of errors, sent to Sentry (2026-12-22 and 2026-12-26)

**Status: Owner decision, 2026-12-22, in the owner's answers on E18-04 (#178).**
Sentry is a company that collects reports of errors and writes to us when a new one comes.

- **Sentry, on its free plan only.** The reports are kept in the EU, and the privacy policy names Sentry (#169).
- **Personal data is taken out of every report before it leaves the shop.**
- **When the free plan's limit for a month is reached, reports pause until the next month.** No paid plan.
- **Errors in shoppers' browsers are reported too.**

**Status: Delegated choice, 2026-12-22.** Only the owner has access to the account, and gets its messages.

**Status: Delegated choice, 2026-12-26, while building it.**

- **One setting says whether reports are on,** `POLLUXKART_SENTRY_SEND`, and it has no default. On without a right address, the shop does not start. Off, nothing is sent.
- **A report is a list of what is allowed, and the message of an exception is not on it,** because a message can repeat what somebody typed. The report has the request id, which leads to the message in our own log.
  Also possible: to send the message and take out what looks like an email. That finds no names.
- **We send reports with a small piece of our own code, and not with Sentry's library,** which collects what its newest version finds useful. Its Java library is in the tests only.
- **Browsers and the website's server tell our API, and only the API talks to Sentry.** So Sentry never sees a shopper's internet address, and no page may talk to another company for it.
- **Every line at the level `ERROR` in the API's log is a report,** so nobody has to remember both.
- **The same failure once an hour, at most 100 reports a day of the API and 50 of the website.** That stays below the 5,000 a month of the free plan.
- **The website's source maps are public.** They say which line of our code a report means. Our code is public on GitHub already.

Sentry keeps the reports in the EU, and the names and emails of its own users in the USA. The only user is the owner.

Design: [../design/low-level/issue-178-error-monitoring.md](../design/low-level/issue-178-error-monitoring.md).

## Delivered and cash collected (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E14-05 (#150).**
The ticket asked four questions.
Two touch money, so they were asked on #150 the same day with the recommended option, which is built; nobody waits for the answer.
The other two do not move money, and are settled with the recommended option.

- **The moment of delivery is when an admin presses "Mark as delivered",** from the shop's clock. A date typed in from the courier's website is a wish for later; courier updates (E20-02) will bring the courier's own time. A return (#151) counts its days from this moment. **Superseded on 2026-12-30** by the owner's answer on #423, new part 4: the admin types the day of delivery, and the 7 days of a return count from it (see "The day of delivery, typed by the admin (2027-01-02)").
- **Cash is "collected" when the courier pays it to the shop, recorded by an admin as its own step after the delivery** (asked on #150). The order's page in admin shows the amount still to come from the courier until then. Also possible: marking the cash collected together with the delivery, which puts money into the books that the courier still holds.
- **The admin records no amount** (asked on #150). The amount is the order's total, which the courier collected at the door; a shortfall is the shop's matter with its courier. Matching each remittance (the courier's transfer of the cash it collected) against its orders is a wish for a later ticket.
- **The delivered email says that the order arrived, and invites no review yet.** Reviews come with #160 and #161, returns with #151, and the review of #174 reads every email before launch.

Settled while building it:

- **The move to delivered comes first, and a listener of it marks the parcel delivered,** so the move decides, and a parcel never says delivered for an order that came back. Also possible: marking the parcel first, as shipping records its parcel before its move.
- **The cash of an order is one record of its own, written once under the order's lock,** with the admin and the moment, and the payment status follows it. Another key after it is refused with `cash_collected_already`, so a second admin learns that somebody else recorded it. Also possible: answering the second admin as the first, which hides who did it.
- **Cash may be recorded for an order that reached its shopper:** delivered, or with a return asked for or accepted. A parcel sent back by the courier has no cash.
- **The shopper's page says "Paid in cash on delivery." from the delivery on,** because the shopper paid at the door; when the courier pays the shop is the shop's own matter.

Design: [../design/low-level/issue-150-mark-delivered-and-cash-collected.md](../design/low-level/issue-150-mark-delivered-and-cash-collected.md).

## The credit note as a PDF (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E15-07 (#388).**
A credit note is the paper of GST that takes an issued invoice back.
Two questions about the law are asked on #388 with a recommendation, for the owner and the chartered accountant, and nobody waits for them: whether it shows the shop as it stands on the invoice, and whether what stands on it is everything.
That the shopper gets it at all is question 5 on #157.

- **The two reasons in words:** "The parcel came back undelivered" and "Goods returned by the buyer".
- **It says nothing about money given back,** because a cash order that came back gets a credit note too, and nobody paid for it.
- **The shopper downloads it at `/api/v1/orders/{number}/credit-note`,** beside the invoice.
- **Admins use the address of the invoices' PDFs for both papers.** No invoice begins with `CN`, so a number names its kind.
  Also possible: an address of its own, which would do the same thing twice.
- **The two papers share the parts of their template,** and one service keeps both. Nine invoices printed before and after that change are the same, byte for byte.
  Also possible: a copy of the template, where a correction of one paper would miss the other.
- **Admins find it in the list of invoices only.** The tickets that bring orders back (#151, #152) may put it on the admin's page of an order.

Design: [../design/low-level/issue-388-credit-note-pdf.md](../design/low-level/issue-388-credit-note-pdf.md).

## Credit notes (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E15-04 (#157).**
A credit note is the paper of GST that takes an issued invoice back.
Five questions about the law, or about what the shop is, are asked on #157 with a recommendation, for the owner and the chartered accountant, and nobody waits for them: the format `CN/26-27/000012`, no return of a part of an order at launch, a credit note also for a cash order that nobody paid, one after the law's deadline, and a PDF for the shopper (#388).

- **Two reasons, as fixed words:** the parcel came back (`SENT_BACK`), and a return was accepted (`RETURNED`). They are the words of the refunds.
  Also possible: a free text beside them, which would stand on a legal paper for ever.
- **`CN` stands in the code, and no invoice may begin with it.** The tax settings refuse it as a prefix, and so does the database.
  Also possible: a second prefix that an admin types in, which is one more thing to get wrong for no gain.
- **Asked again, an order gets the same credit note,** also when the second one names another reason.
- **The same lock as for invoices.** All papers of the shop are issued one after another.
- **It copies the sums and the lines of the invoice,** and the database compares every one of them. The seller, the buyer and the signature are those of the invoice, so a shop that moved can still take an old invoice back.
- **Admins see it in the list of invoices,** under the invoice that it takes back, and the search finds its number.
  Also possible: a page of its own, which would show the same rows once more.

Design: [../design/low-level/issue-157-credit-notes.md](../design/low-level/issue-157-credit-notes.md).

## Packing and shipping an order (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E14-04 (#149).**
The ticket asked seven questions; none moves money or touches the law, so each is settled with the recommended option.
When an invoice is issued was asked on #155 already (when the order is shipped), and is not asked again.

- **"Packed" is its own step before "shipped",** as the table of moves has it since #146. An admin can still cancel a packed order, and its units go back as they lie on the shelf. Also possible: one step from confirmed to shipped, which leaves the shopper able to cancel while the parcel is being packed.
- **An admin types only the courier, from the couriers that the shop offers, and the tracking number.** Weight, boxes and a ship date belong to an aggregator such as Shiprocket later (E20-02).
- **The shipped email names the invoice and leads to the order's page, where the shopper downloads it; it attaches nothing.** An attachment would put a person's name and address into every mailbox that the email passes. #156's choice "The invoice as a PDF (2026-12-25)" says the same.
- **The email says that the order is on its way, with the courier, the tracking number, the link to follow it, the invoice's number, and for an order in cash the amount to keep ready.** The review of #174 reads it before launch.
- **A mistyped tracking number is not corrected in this ticket.** A correction changes the shopper's link and needs its own history; it is a wish for a later ticket.
- **No packing or shipping of several orders at once, and no packing slip,** unless the owner asks. **The packing slip is superseded on 2026-12-30** by the owner's answer on #423, new part 3: "one page with the address and what goes in the box, without prices", which #454 builds (see "The packing slip (2027-01-02)"). Several orders at once still wait for the owner.

Settled while building it:

- **The order service writes its ship request before it asks for the invoice,** under the same lock as every move, and from then on the order moves only to shipped. So of a ship and a cancel at the same moment exactly one wins, and a cancelled order never has an invoice. Also possible: the invoice first, and a credit note when a cancel wins, which gives the tax office an invoice for an order that never left.
- **The settings of the invoice, the courier and the tracking number are checked before the ship request,** so that a refusal there leaves an order that can still be cancelled.
- **"Finish shipping" sends the same courier and number with a new key, and the same parcel continues the ship request.** Two admins who typed the same parcel both see it shipped once; two parcels for one order are refused. Also possible: the page keeps the first key, which a closed tab loses.
- **A fee stands on the invoice as one line for each GST rate of the goods, split again exactly as the quote split it,** and checked to the paisa against what the order stored. Also possible: storing each fee's parts by rate when the order is placed, which changes every order of the shop.
- **A daily job names every invoice whose order did not leave the shop,** an hour after it was issued, for the alarm of #177.

Design: [../design/low-level/issue-149-pack-and-ship.md](../design/low-level/issue-149-pack-and-ship.md).

## Heavy tests run on GitHub Actions (2026-12-25)

**Status: Owner decision, 2026-12-25, stated by the owner in a Claude Code session:** "can you run these kind of heavy tests on GHA?", then "yes turn it on for polluxkart and merge #156 if it passes", answering "Should I turn GitHub Actions on for the PolluxKart repository, for the API tests and the browser tests only, and merge #156 if they and the other 23 checks pass?", and "also save in project rule that all heavy tests will run on GHA".
GHA is GitHub Actions, GitHub's machines that run checks.
The reason: these tests made the owner's laptop hot. For a public repository GitHub's machines cost nothing.

- **Heavy tests never run on the laptop.** Heavy is the whole test suite of the backend (`api`), and the browser tests of the whole shop in containers (`e2e`).
- **Nothing on GitHub starts by itself.** Somebody starts the two with `make ci-heavy`.
- **The other six workflows stay switched off:** `board-sync`, `codeql`, `docs`, `rulesets-drift`, `tooling-tests` and `web`.

This replaces "GitHub Actions is off" (2026-12-20) for these two workflows, and "Checks run on the laptop only" (2026-12-20).

**Delegated choices, 2026-12-25, while building E00-19 (#385):**

- **`make ci` keeps its name and runs the 22 light checks,** in about three minutes, so every habit and the pre-push hook go on working and stop heating the laptop. Also possible: a new name for the light ones, which everybody would have to learn.
- **`make pr-check` refuses a pull request whose files have not passed both heavy parts.** It compares the files, so a merge of `development` that changed nothing needs no second run. Pull requests that change only Markdown need none. Also possible: GitHub itself requires the checks, but then GitHub would also hold back a pull request of documents.
- **The search for known holes in the backend's libraries goes along,** because it reads what the build of the backend writes. So three of the 25 checks run on GitHub.

Design: [../design/low-level/issue-385-heavy-tests-on-github.md](../design/low-level/issue-385-heavy-tests-on-github.md).

## The invoice as a PDF (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E15-03 (#156).**
One question about the law, in four parts, is asked on #156 with a recommendation, for the owner and the chartered accountant, and nobody waits for it: what the invoice says beyond the law (the order's number and day, how it is paid, the total in words), the sentences "Original for recipient" and "Tax is not payable on reverse charge", fees without an HSN code, and the unit "PCS".

- **The shipped email leads to the order's page and attaches no invoice.** So nobody's address lies in an inbox for years, and whoever wants the file signs in first.
  Also possible: the PDF attached to the email, which is one step less.
- **The logo stands on it in one dark colour, the paper is A4, and its words are English.**
- **Shipping never waits for the PDF.** It is made right after the invoice, tried again for about two hours, and at the latest made when somebody asks for it.
- **An issued invoice keeps its PDF for ever,** also when the template gets better. A file that is missing or was changed is never made anew: the download says that it cannot be fetched, and the log says which invoice, so that a person looks.
- **What people typed in Hindi or another script of India stands there as a picture,** with its text for programs that read aloud. The library that makes the PDF cannot join the letters of these scripts, and a wrong name on a legal paper is worse than one that cannot be copied.
  Also possible: another library, which costs money or needs a whole browser on the server.
- **The invoice copies the day of the order and the way to pay too,** so that the PDF asks no other service.
- **A column for the discount stands there only when there is one.**
- **The files lie in a store of their own,** `POLLUXKART_INVOICE_STORE`, and never in the one with the pictures of products, which everybody may read.
- **Only a real transaction keeps a connection to the database,** in the whole API. Before, each listener kept one while it waited for Amazon or Razorpay, and ten of them would have stopped the shop.
- **Admins download by the number of the invoice,** shoppers by the number of their order. Both press a button, because a link would show a page of code when the file cannot be fetched.

Design: [../design/low-level/issue-156-invoice-pdf-download.md](../design/low-level/issue-156-invoice-pdf-download.md).

## An admin cancels an order (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E14-08 (#153).**
Three of the ticket's questions touch money or what the shop is, so they were asked on #153 on 2026-12-25 with the recommended option of each, which is built; nobody waits for the answers: always a full refund, any admin, and no admin's cancel of an order that waits for its payment.
Until when an admin may cancel was settled on #146 ("The states of an order (2026-12-22)"), and whether a coupon's use comes back on #162.

- **An admin picks a reason from a short list and writes a note.** The list: out of stock or damaged, the shopper asked, the address cannot be reached, suspected fraud, and other. The note was required of an admin's cancel since #146. Also possible: free text only, which the shopper's email could not show safely.
- **The shopper is told the reason in their own words, and never the note,** because a note may name a suspicion. For suspected fraud the email says only that the shop could not confirm the order. Also possible: no reason in the email, which leaves a shopper who did nothing wrong guessing.
- **The email of an admin's cancel says who cancelled and why in its first line,** and then what becomes of the money, as the shopper's own does. The review of #174 reads it before launch.

Settled while building it:

- **The page sends the status that it showed,** as the shopper's does, so a repeat with the same key gets the first answer, and an admin never cancels an order that moved on since their page showed it.
- **The listeners of a shopper's cancel act on an admin's cancel too,** with their ids kept, rather than three new listeners: a waiting event names its listener, and one release, refund and email for a person's cancel is one rule. Also possible: listeners of their own for an admin's cancel, which would repeat the same steps.
- **The reason is a column of the order's history, written by the move,** so a repeat with another reason is refused like one with another note. Also possible: the reason as a part of the note, which a shopper's email could not tell apart from the admin's own words.
- **The answer of one order for admins says which moves an admin may make now** (`allowedMoves`), from the table of moves, and what a cancel now would give back. The page decides nothing from rules of its own, and #149 uses the same list.

Design: [../design/low-level/issue-153-admin-cancels-with-refund.md](../design/low-level/issue-153-admin-cancels-with-refund.md).

## Invoices with numbers that have no gap (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E15-02 (#155).**
Five questions about the law are asked on #155 with a recommendation, for the owner and the chartered accountant, and nobody waits for them: when an invoice is issued (when the order is shipped), its format (`PK/26-27/000123`), whether the numbers begin at 1 on each 1 April (yes), how many digits of the HSN code it prints (as the product has them), and what happens to an order when the shop moves to another state before it is shipped (no invoice, and a person decides).

- **Invoices are issued one after another,** each while it holds the row of the tax settings. Numbers without a gap cannot be given any other way.
  Also possible: a counter of PostgreSQL, which is faster and loses the number of every invoice that fails.
- **The database refuses a gap, a second prefix in a year and any change of an invoice,** also from whoever owns the tables. So a mistake in the code cannot do it either.
- **An invoice copies everything that it prints:** the seller, the signature, the buyer, each product and each amount. Nothing that changes later reaches it.
- **An order that has its invoice gets that one again,** also when the settings changed since, so a lost answer never makes a second one.
- **A fee over goods with two GST rates stands on the invoice as one line for each rate,** because every line names its rate.
- **Once the numbers of a year have reached 16 signs, no more invoices are issued,** with a sentence that says why. With the prefix `PK` that is after 9,999,999 in one year.
- **The list for admins names no person.** Whoever needs the buyer opens the order.
- **The shopper's copy of their data has a part `invoices`,** and says that the shop keeps them also after the account is deleted.
- **The event `InvoiceIssued` carries the order, the number and the moment,** and no name or amount.

Design: [../design/low-level/issue-155-issue-invoices-gapless-numbering.md](../design/low-level/issue-155-issue-invoices-gapless-numbering.md).

## The shop's tax settings (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E15-01 (#154).**
Three questions about the law or the owner's to choose are asked on #154 with a recommendation, and nobody waits for them: whether the invoice prefix may change once invoices exist, whether it is `PK`, and whether the shop refuses to ship while the settings are incomplete.

- **A GSTIN is checked when it is saved:** its form, its last character, which is worked out from the others, and its first two digits, which must be those of the shop's state.
  So a mistyped number never reaches an invoice, which nobody may edit once it is issued.
- **A shop in one of the five union territories that charge UTGST is refused,** because the tax engine does not work UTGST out. The shop is in Uttar Pradesh (owner decision, 2026-09-17).
- **The typed details are saved all together or not at all.** So nothing ever meets half a seller. Only the state is always there, because the checkout needs it.
- **The invoice prefix has 1 to 3 letters or digits,** because an invoice number has at most 16 signs.
- **The signature lies in the database and never gets a public address,** because whoever has its picture can sign as the shop.
  Also possible: the private store for files that the invoices' PDFs will need (#156), which does not exist yet and would be a second thing to protect.
- **The signature is painted anew as a JPEG with 200 to 600 pixels on its longer side,** and it has a version of its own, so a new picture and a changed address never get into each other's way.
- **The history of changes holds the shop's legal name, GSTIN and registered address,** which every invoice prints. Of the signature it holds only a fingerprint.
- **An order names the state that its quote was taxed with,** never one that is read again a moment later.
- **The footer of the website (#171) reads the details from these settings,** so there is one place to change them.

Design: [../design/low-level/issue-154-store-tax-settings.md](../design/low-level/issue-154-store-tax-settings.md).

## Payments that come late (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E13-07 (#144).**
The four questions that touch money were asked on #144 on 2026-12-25, with the recommended option of each built; nobody waits for the answers.
They are listed here as built, and an "Owner decision" entry replaces them when the owner answers.

- **Asked on #144, built as recommended: a payment that comes after the shop cancelled the order when its time to pay ran out brings the order back,** with new stock and at the amount that was paid, when the stock is there. Also possible: always refund, and the shopper orders again.
- **Asked on #144, built as recommended: with no stock left, the payment goes back in full at once, by itself,** with an email that says why. Also possible: a person who contacts the shopper first.
- **Asked on #144, built as recommended: a second payment of one order goes back in full at once, by itself,** and the order stays as it is.
- **Asked on #144, built as recommended: the price of a revived order is the amount that was paid,** the order exactly as it was placed, because an order's amounts never change after placing.
- **An order that its shopper or an admin cancelled is never brought back,** and its late payment goes back in full: bringing it back would send what they said they did not want.
- **An order that took a coupon is never brought back from a cancel,** because the cancel gave the coupon's use back and it may be used up since. Its late payment goes back in full.
- **The emails:** a payment that is kept gets "We have your payment", with one sentence that it came after the time to pay ran out when the order came back from a cancel; a payment that goes back gets one email that says why, in one of four sentences. The email of a cancel when the time ran out now says that a late payment either confirms the order or goes back in full. The review of #174 reads them.
- **The owner is not emailed for a late payment.** The order's history and its page in admin show it. Also possible: an email to the owner each time.

Settled while building it:

- **The listener of `PaymentCaptured` settles a late payment, and only it,** so each payment is settled once; the shopper's request and the expiry job leave it to the listener.
- **Each late payment has one row in `orders.late_payments`, with its decision written once under the order's lock,** and a claim of 5 minutes for one delivery at a time, so that two deliveries of one event never hold stock twice.
- **A waiting order whose stock went back and finds none is cancelled by the shop,** with its payment `CAPTURED`, so that it never waits for ever.
- **No time limit for bringing an order back.** Also possible: a refund for a payment that comes more than a day after the cancel.

Design: [../design/low-level/issue-144-late-payment-capture.md](../design/low-level/issue-144-late-payment-capture.md).

## The logo in Razorpay's window (2026-12-25)

**Status: Delegated choice, 2026-12-25, while building E02-11 (#378).**
The three questions of the ticket touch neither money nor the law, so each took the recommended option.

- **Razorpay's payment window shows the power p on its tile, beside the shop's name.**
  The tile brings its own dark ground, so it can be seen on whatever colour Razorpay puts behind it.
  Also possible: the form for white, whose dark p would vanish on a dark window; or the square without round corners.
- **The picture travels inside the window's options,** as a data address (`data:image/png;base64,...`), an address that holds the picture itself.
  So the window asks the shop's server for nothing, and looks the same on a laptop, on staging and on the shop's real address.
  Razorpay's documentation allows base64, and its script shows how it must begin.
  Also possible: the address of a file on the shop's server, which the shopper's browser would fetch from inside Razorpay's page for each window.
- **The shop's rules for what its pages may load (CSP) stay as they are,** because the picture is shown inside Razorpay's page and never on ours.
- **Only the page that pays brings the picture,** about 4 KB.

Nobody has seen it in Razorpay's real window yet, which needs the owner's test keys: E18-08 looks at it.
This finishes what "The power p is the logo" below left to a ticket of its own.

Design: [../design/low-level/issue-378-razorpay-logo.md](../design/low-level/issue-378-razorpay-logo.md).

## The power p is the logo (2026-12-24)

**Status: Owner decision, 2026-12-24, picking one of the designs of #354 in a Claude Code session: "i like option A".**
It is option A of the second round, which the owner asked for after the first round, for more unusual designs.

- **The logo is the power p:** the letter p drawn as a power button, an open ring with a stem down its left side, and a dot in the ring's gap, which is the star Pollux, switched on.
- **On its tile, the tile is `--foreground`, the p `--primary` and the dot `--accent`.** On white without the tile, the p is `--foreground` and the dot `--primary`. In one colour, for the invoice and print, all is `--foreground`. On a dark band, the p is `--primary` and the dot `--accent`. No colour is added.
- **The words beside it stay:** the shop's name in Space Grotesk bold, "Pollux" in `--foreground` and "Kart" in `--primary`.
- **It stands in the header, the browser tab, the icon of a phone, the emails, the invoice and the preview of a link.**

This replaces the drawing of "The logo and the icons (2026-12-20)".

**Delegated choice, 2026-12-24, while building it (#354):**

- **The header, the footer and admin show the tile,** as the owner's sheet did.
- **An email carries the logo inside itself,** as an inline picture of about 3 KB that its HTML names as `cid:logo`. So an email still loads nothing, nobody learns when it was opened, and apps that block pictures from the internet show it too.
  Also possible: a picture on the shop's server, which tells the shop when an email was opened and is blocked by many apps; or the name alone, as before.
- **The icon of an iPhone is painted while the website is built,** from the drawing, as a square without round corners, because an iPhone rounds them itself and paints what is see-through black.
  Also possible: a picture file in the repository.
- **Every copy that cannot draw the logo itself is made from the one drawing in `Logo.tsx` by `make logo`,** and `make ci` refuses a copy that differs: the tab's icon, the email's picture, the four forms in `docs/design/brand/` and the maintenance page.
- **Razorpay's payment window gets the logo in a ticket of its own,** because that changes the page that pays.
  **Done 2026-12-25** in #378. See "The logo in Razorpay's window" above.

Design: [../design/low-level/issue-354-logo.md](../design/low-level/issue-354-logo.md).

## A shopper cancels an order (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building E12-08 (#137).**
Until when a shopper may cancel was settled on #146 ("The states of an order (2026-12-22)"), whether a coupon's use comes back on #162, and the owner's answer of 2026-12-22 on #169 says that a refund starts within 2 working days.
None of the other questions touches money beyond that, so nothing was asked.

- **The refund starts at once, by itself,** for each captured payment of the order, in full. That keeps the owner's promise of 2 working days without anybody pressing a button. Also possible: an admin who approves each refund first, who would have to do so within 2 working days.
- **No reason is asked.** The shopper cancels with one question, and the shop keeps no free text about a person. Also possible: a short list of reasons, as the move's note.
- **The page and the email promise Razorpay's time:** the bank shows the refund within 7 working days, the same as the email of a processed refund (#145).
- **The shop is not told by email.** The order shows as cancelled in the list and on the dashboard for admins, and the history of changes has the entry. Also possible: an email to the owner for each cancel.
- **The email says one of three things:** the refund of the amount paid online has started, money that left for an unpaid order goes back, or there is nothing to pay for a cash order. The review of #174 reads it before launch.

Settled while building it:

- **The page sends the status that it showed,** and the cancel succeeds only from it: a repeat with the same key gets the first answer, and a shopper who saw an unpaid order never cancels a paid one without seeing it first.
- **No cancel while a payment of a waiting order is being checked** (`409 payment_being_checked`), so a cancel does not race a payment that is about to be taken.
- **An unpaid order's payment becomes `FAILED` when the shopper cancels it,** as when its time to pay runs out, so a refund of money taken a moment before is followed truly to `REFUNDED`. Also possible: keeping `AWAITING`, which would show a cancelled order as "not paid yet".
- **What follows a cancel (the stock, the refund, the email) acts on the shopper's own cancel only.** The shop's cancel of an unpaid order has its own (#142), and an admin's cancel is #153's. **Superseded on 2026-12-25** by "An admin cancels an order": the same listeners act on an admin's cancel too.
- **The emails of a placed cash order and of a confirmed payment say that it can be cancelled on its page until it is packed.**

Design: [../design/low-level/issue-137-shopper-cancels-before-packing.md](../design/low-level/issue-137-shopper-cancels-before-packing.md).

## Refunds of online payments (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building E13-08 (#145).**
The ticket's seven questions are the callers' (the tickets that cancel, return, or take a late payment), or follow from the owner's answer of 2026-12-22 below.
Only instant refunds cost money; that question is asked on #145, and nobody waits for it.

- **A refund names one captured attempt and an amount,** never more than the attempt's amount less its refunds that are not failed or refused. The callers ask for the full amount until the owner says otherwise. Also possible: a refund of a whole order, which cannot tell apart the two captured attempts of an order paid twice (#144).
- **When a refund starts is the callers' question** (#137, #144, #151, #152, #153), and so is whether the delivery fee goes back. #145 builds the method that they call.
- **Normal refunds only,** with no fee, until the owner answers on #145. Also possible: instant refunds, which arrive within minutes and may cost a fee each.
- **One email, when Razorpay has processed the refund,** promising what Razorpay documents: 5 to 7 working days. The callers' own emails say that a refund starts. Also possible: a second email when the refund is asked, which would arrive in the same minutes as the first. The review of #174 reads it.
- **Admins see refunds on the order's page in admin, and nobody presses a button to refund at launch.** Staff roles are E20-11.
- **A refund of cash on delivery is not recorded on the site.** It needs a form for admins and keeps a shopper's bank details; the owner's rule below says how it is paid.

Settled while building it:

- **The refund's row is written before Razorpay is asked, under a lock of its attempt, and the database refuses refunds of more than was captured** (the trigger `refunds_within_the_capture`), as a second door.
- **The refund's id is Razorpay's receipt and its idempotency key.** Before asking Razorpay again about a refund whose answer never came, the shop looks for its receipt among the payment's refunds, because nobody documents how long Razorpay keeps a key.
- **Only the request that wrote the row asks Razorpay.** Every later look is the job `refund_reconciliation`'s, every 5 minutes, so a caller never needs to ask twice.
- **A failed or refused refund is not tried again by itself,** and its order stays `REFUND_PENDING`: the shop still owes the money, and a person sees `refund_failed` or `refund_refused`. A new refund with a new key may be asked.
- **The order's payment status follows payment's events:** `REFUND_PENDING` when a refund of a cancelled, returned or sent-back order is requested, `REFUNDED` once every refund of the order is processed. A refund of an order that goes on, such as the second payment of a paid order, leaves it `CAPTURED`.
- **Order keeps its own record of the refunds it heard of** (`orders.refunds_heard`), and works out the payment status from it under a hold of the order's row, so the events may arrive in any order, twice or at the same moment. Also possible: a flag in `RefundProcessed` that says whether every refund of the order is processed, which payment would have to work out under a lock of its own, and which an event that arrives late could undo.

Design: [../design/low-level/issue-145-refunds.md](../design/low-level/issue-145-refunds.md).

## Refunds (2026-12-22)

**Status: Owner decision, 2026-12-22, in a Claude Code session, recorded on #169 ("Owner's answers, 2026-12-22").**
Quoted from there:

- "**Refunds:** online payments go back to the original payment method through Razorpay, started within 2 working days of receiving the returned item, or of cancelling an order paid online. Cash on delivery orders are refunded to a UPI ID or bank account the shopper gives, within 7 working days."

The other answers of that day on #169 (the return window, replacements, warranty, data kept, outside services) are recorded with the legal texts (#169, #170).

## A browser test gets a second try only when the computer's network changed (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building #370.**

- **Playwright may try a failed browser test once more (`retries: 1`), and `web/e2e/second-try.ts` lets that second try run only when Chrome dropped a request with exactly `net::ERR_NETWORK_CHANGED` during the first.**
Chrome closes every connection, also those to `localhost`, when the computer's addresses change, and no switch turns that off ([issue-370-network-change.md](../design/low-level/issue-370-network-change.md)).
- **Every other failure fails at once,** with a message that says it earned no second try, so a test that passes only sometimes still shows.
- **A test that did not run because the setup of its group failed may run in the second try;** the test that ran the setup carries the verdict.
- Other options: a switch of Chrome (none exists), turning HTTP/2 off in the tests, the browsers in a Linux container, the browser's requests through Playwright's own client, leaving the error out of the check, and a second try for every failure, which the ticket refuses.

This revises rule 3 of [testing.md](testing.md), "Flaky tests get fixed, not retried", which was proposed on 2026-09-13 with zero retries.

## Dependabot pull requests are not checked on GitHub (2026-12-23)

**Status: Owner decision, 2026-12-23, in a Claude Code session.**

- **#245 is closed as not planned.** It would have run `make ci` on Dependabot pull requests with GitHub Actions, which is switched off for the whole repository ("GitHub Actions is off", 2026-12-20).
- **Whoever merges a Dependabot pull request runs `make ci` on its branch, on the laptop, for good.** No workflow will take this over.

This revises the lines of "Who merges a Dependabot pull request" (2026-09-23) and "A Dependabot pull request runs `make ci` before merge" (2026-09-29) that waited for the Dependabot-only workflow.

## The old polluxkart-client repository is archived (2026-12-23)

**Status: Owner decision, 2026-12-23, in a Claude Code session.**

- **The first version's `polluxkart-client` repository is archived** (#47). Archived means that GitHub keeps it readable and refuses any change to it.

## The other Dependabot pull requests for legacy/ are closed too (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building #368.**

- **#250, #251 and #254 to #258 are closed, not merged,** as the owner decided for #243 and #244 ("How the `legacy/` alerts are actually stopped", 2026-10-01). They too change only `legacy/backend/`. The other option was to merge them after running `make ci` on each.

Where "How the `legacy/` alerts are actually stopped" speaks of one rule, there are two since 2026-12-23, one for each file, because one rule cannot name two files. See [security.md](security.md), "Alerts from `legacy/`".

## The name stays PolluxKart, at polluxkart.com, in a new AWS account (2026-12-23)

**Status: Owner decision, 2026-12-23, answering questions in a Claude Code session.**

- **The shop keeps the name PolluxKart.** The new name of 2026-12-22 is off.
- **The address stays `polluxkart.com`.** The owner renews it, and buys `polluxkart.in` too, which forwards to it (#353).
- **The hosting is new:** everything is built in a new AWS account in Mumbai (#42). Its main login is an address in the shop's Gmail, not one on `polluxkart.com`.
- **The logo still gets new designs,** for the name PolluxKart (#354). The colours, fonts, theme and layout stay.

This replaces the name and the address of "A new name, a new address and a new AWS account (2026-12-22)". The new AWS account of that entry stays.

## A new name, a new address and a new AWS account (2026-12-22)

**Status: Owner decision, 2026-12-22, answering questions in a Claude Code session.**

**Revised 2026-12-23:** the name stays PolluxKart and the address `polluxkart.com`. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above. The new AWS account stays.

- **A new AWS account,** still in Mumbai, with a completely new setup. Nothing is carried over from the old account.
- **The old AWS account is left as it is for now,** and is decided later.
- **A new domain,** bought through Route 53, Amazon's service for web addresses, in the new account.
- **`polluxkart.com` is left to run out,** with no redirect to the new address.
- **A new name for the shop,** not chosen yet (#353).
- **Only the name and the logo change.** The colours, fonts, theme and layout stay exactly as they are.
- **Claude designs a few logos for the new name in a session of their own, and the owner picks one** (#354).
- **Names that shoppers never see keep "polluxkart":** the repository, Java packages, settings, databases and containers. Only what shoppers and admins see gets the new name.

**Delegated choice, 2026-12-22:** GST invoices, the footer and the legal pages show the registered legal name from the GST certificate, as the law requires, and the pages show the new shop name as the brand.

**Revised 2026-12-23:** it holds with the name PolluxKart as the brand.

## One setting for the shop's name and one for its address (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E02-09 (#352).**

- **Both stand in `shop.json`,** and `make shop` brings them into the API and the website. Until the owner chooses, the name is "PolluxKart".
  Also possible: a setting of each server, which can be forgotten on one of them.
- **The address is `https://polluxkart.example` until the new one is bought.**
  Nobody can ever own an address that ends in `.example`, while anybody can buy `polluxkart.com` once it has run out.

**Superseded 2026-12-23:** `shop.json` holds `https://polluxkart.com`, which the owner keeps. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.
  Also possible: the address of a laptop, which would let search engines list any laptop's copy.
- **`make ci` refuses a file that writes the name or the address itself,** and the first ones for ever.
- **A name has at most 16 characters:** words of letters and digits, with a space, `&` or `-` between them. A longer one may not fit into the preview picture of a link.
- **The logo writes the name in two colours,** and the second begins at the last capital letter. A name without one has one colour. A new logo may change this (#354).
  **Revised 2026-12-24:** the power p keeps the words beside it as they are, and holds no letter of the name. See "The power p is the logo" above.
- **Order numbers begin with two letters of the name,** so `PK` becomes others with the new name. Numbers that exist stay as they are.
- **The preview picture of a link is painted from the setting,** and is no longer a file. A program cannot read a name in a picture.
- **The app that shows an admin's codes keeps showing the address that the admin typed,** so the entries of staging and of the real shop differ.
- **`OurShop` joins `shared-kernel`.** Emails, error answers, order numbers and a shopper's copy of their data need the name or the address, and they stand in different modules.

Design: [../design/low-level/issue-352-name-and-address.md](../design/low-level/issue-352-name-and-address.md).

## Nothing is implemented without the owner's approval (2026-09-13)

**Status: Owner decision, 2026-09-13, stated by the owner, then four setup questions answered the same day.**

- The owner (GitHub `CosmicSaaurabh`) is responsible for every product and design decision. The other 2 to 3 people work only on tickets the owner has approved.
- All work is split into epics, and each epic into tickets. Every ticket is a GitHub issue with its details and links to its design documents.
- Every ticket owns five parts: feature planning, test planning, feature implementation, test implementation, and a verified test run.
- Feature implementation and its tests go in one pull request. Planning and documentation may use separate pull requests.
- Each ticket's design and product decisions are discussed with the owner; nothing is assumed or invented.
- Answers the owner chose on 2026-09-13:
  - **Stages:** six: planning, awaiting approval, implementation ready, in progress, in review, done.
  - **Enforcement:** an automated gate plus the written rule. A check blocks implementation pull requests unless the owner applied the approval label, and a bot removes that label if anyone else applies it.
  - **Board:** a GitHub Project board with a column per stage.
  - **Creation:** every epic and ticket created at once, all starting in planning.

Details: [development-process.md](development-process.md).

**Revised 2026-12-19:** waiting for the owner before building. See "Work goes ahead without waiting for approval" below.

**Revised 2026-12-20:** the enforcement. No label is needed to merge, and the automated gate and the bot that guarded the label are gone. See "Finished work is merged without a label" below.
What stays: tickets and epics, the five parts of a ticket, tests in the same pull request, and the log of decisions.

## Work goes ahead without waiting for approval (2026-12-19)

**Status: Owner decision, 2026-12-19, stated by the owner in a Claude Code session:** "please dn't wait for me for any approval, work completely by yourself, if there is somewhere i needed very importantly then only ask".

- An agent asked to complete the planned tickets builds them without stopping for approval first.
- The owner is asked only about something very important. Smaller product and design questions are settled with the recommended option.
- **A choice settled this way is marked "Delegated choice", never "Owner decision"**, so it stays clear which answers the owner gave. The owner can change any of them with a later dated entry.

What the owner's message did not mention, and so stays as it was:

- The `stage: implementation-ready` label is still applied only by the owner, by hand.
- The approval gate still runs. An implementation pull request can be opened without the label, but GitHub does not let it merge until the owner has applied it. **Superseded 2026-12-20** by the next entry.

## Finished work is merged without a label (2026-12-20)

**Status: Owner decision, 2026-12-20, stated by the owner in a Claude Code session:** "lets not rely on labels once it is done, merge and move forward is it possible right?", and, after the plan and its risks were explained, "yes merge all of them and continue on next task with rules for sessions".

- **Finished work is merged into `development` once `make ci` has passed on the laptop.** That is the only gate. No label is needed, and nobody waits for the owner.
- **Work goes in small sessions.** Each holds one ticket or a small group, merges it, hands over, and the next one starts fresh.

What stays:

- Changes reach `development` only through a pull request, merged with squash. No force push, and no deletion of the branch. GitHub enforces these.
- Every ticket has its design and its test plan, and its tests arrive in the same pull request.
- The owner is asked when something is very important: money, the law, the owner's accounts, something that cannot be undone, or a choice that changes what the shop is.
- **Releases into `main` stay with the owner alone.**
- Agents still never apply the label `stage: implementation-ready`, and the agent guard still refuses it. The label means nothing for merging any more.

This supersedes the enforcement part of "Nothing is implemented without the owner's approval" (2026-09-13) and the point about the approval gate in "Work goes ahead without waiting for approval" (2026-12-19).
It also takes the required check, and with it the enforced "up to date" rule, off `development` in "Branch rules for `development` and `main`" (2026-09-14).
GitHub no longer refuses a branch that is behind, so whoever merges first brings `development` into the branch and runs `make ci` on the result.

Design: [../design/low-level/issue-305-merge-rules.md](../design/low-level/issue-305-merge-rules.md).

## Checks run on the laptop only (2026-12-20)

**Superseded 2026-12-25** by "Heavy tests run on GitHub Actions": the light checks stay on the laptop.

**Status: Owner decision, 2026-12-20, stated by the owner in a Claude Code session:** "please dont run CI on GHA, run in local only like we do for spicecraft". GHA is GitHub Actions, GitHub's machines that run checks.

- **No check starts by itself on GitHub for a pull request or on a timetable.** It starts there only at a release, which is a push to `main`, or when a person starts it by hand. **Revised later that day:** nothing starts there at all, see "GitHub Actions is off".
- **CodeQL no longer runs every Monday,** and the comparison of the branch rules no longer runs every night. Both run at release and by hand.
- **The approval gate and the label guard are deleted.** The gate's rules about tickets and tests moved to `make pr-check PR=<number>`, which runs on the laptop before a merge.
- **`board-sync` stays as it is.** It checks nothing, it moves the cards on the project board. **Superseded later that day** by "GitHub Actions is off".

This goes one step further than "Local `make ci` is the pull-request gate" (2026-09-16), which kept the gate, the label guard and the weekly CodeQL run.
It supersedes the Dependabot workflow of "A Dependabot pull request runs `make ci` before merge" (2026-09-29): whoever merges such a pull request runs `make ci` on its branch by hand first.

Design: [../design/low-level/issue-305-merge-rules.md](../design/low-level/issue-305-merge-rules.md).

## GitHub Actions is off (2026-12-20)

**Superseded in part 2026-12-25** by "Heavy tests run on GitHub Actions": the workflows `api` and `e2e` run there, started by somebody. The others stay off.

**Status: Owner decision, 2026-12-20, stated by the owner in a Claude Code session:** "I HAVE SAID THAT PLEASE DON'T RUN CI ON GHA FOR POLLUXKART [...] CAN YOU PLEASE STOP RUNNING IT AND MAKE SURE THE AGENTS RUNNING SHOULD FOLLOW IT", then "YES" to "Should I turn GitHub Actions off completely for the Softogram/polluxkart repository, accepting that Dependabot updates may stop?".
The reason: the runs there failed, and the owner wants local checks only.

- **Nothing runs on GitHub Actions.** It is switched off for the whole repository: nothing starts for a pull request, on a timetable, at a release or by hand.
- **`make ci` on the laptop is the only check,** also before a release into `main`.
- **The cards on the project board do not move by themselves,** because `board-sync` is off too. `make board-check` may report differences, and that is expected. A replacement is the owner's choice.
- **CodeQL, the nightly or release comparison of branch rules, and the second secret scan at a release do not run.** `make rulesets-check` on the laptop still compares the rules.
- **Dependabot's updates may stop,** which the owner accepted. Its settings file stays.
- **The workflow files stay,** so that the owner can switch them on again. No agent switches one on, starts one or adds one unless the owner asks.

This replaces the point about a release and the point about `board-sync` in "Checks run on the laptop only", and the points of "Local `make ci` is the pull-request gate" (2026-09-16) that start CI and CodeQL on GitHub.

Design: [../design/low-level/issue-309-actions-off.md](../design/low-level/issue-309-actions-off.md).

## `main` is protected on GitHub (2026-12-20)

**Status: Owner decision, 2026-12-20, stated by the owner in a Claude Code session:** "yes switch on the protection for main", answering "Shall I switch on the protection for `main` that is already written in the repository, so that only a pull request from `development`, merged by you, can change it?"

- GitHub now refuses a direct push to `main`, a force push and its deletion. It takes only a pull request with a merge commit, and only the owner can merge it. These are the rules of 2026-09-14, switched on the same day.
- **`main` requires no check on GitHub,** like `development`, because the required one, `approval-gate`, is deleted. So "up to date" is not enforced there either.

**A limit, stated plainly:** GitHub itself does not refuse a pull request into `main` that comes from another branch than `development`.
Only that check did. `make pr-check` refuses it on the laptop, and the owner, who alone can merge there, is the guard.

Design: [../design/low-level/issue-305-merge-rules.md](../design/low-level/issue-305-merge-rules.md).

---

## Rebuild instead of patching (2026-09-13)

**Status: Owner decision, 2026-09-13, by approving the rebuild plan.**

Rebuild the store from scratch and keep the first version only as reference in `legacy/`.

An audit of the first version found an unauthenticated password reset that could take over any account, admin actions open to every signed-in user, stock that could be sold twice, float money, mock data shown to shoppers, and no tests of any of it.
The full list is in [../legacy/audit-2026-09.md](../legacy/audit-2026-09.md).
The plan's phases are in [../design/high-level/road-to-launch.md](../design/high-level/road-to-launch.md); approving the plan approved its direction, and each ticket's details are still confirmed before implementation.

---

## Nothing is carried over from the old database (2026-09-13)

**Status: Owner decision, 2026-09-13, answering "Is there real data to carry over?" with "Nothing to keep".**

Start with a clean database and enter the real catalog through admin.

---

## Backend language and framework: Java with Spring Boot (2026-09-13)

**Status: Owner decision, 2026-09-13.** Offered Go, Python FastAPI with PostgreSQL, or FastAPI with MongoDB, the owner asked for Java Spring Boot instead.

## Database: PostgreSQL (2026-09-13)

**Status: Owner decision, confirmed 2026-09-27** while planning E03-01 (#55). Was Proposed from 2026-09-13.
The owner chose Spring Boot on 2026-09-13 but did not separately choose the database.
PostgreSQL was proposed because transactions and database constraints (unique emails, stock that cannot go negative, exact integer money) prevent the classes of bugs the first version had.
Also offered: choosing a different database.
Nothing is carried over from the old database, so there was no migration constraint on the choice.

---

## Versions: the latest Java, Spring Boot and PostgreSQL (2026-09-13)

**Status: Owner decision, 2026-09-13:** "use latest java and springboot and postgresql versions".

## Which "latest": Java 25 LTS, Spring Boot 4.1.x, PostgreSQL 18 (2026-09-13)

**Status: Owner decision, confirmed 2026-09-27** while planning E03-01 (#55). Was Proposed from 2026-09-13.
**The Spring Boot line is superseded 2026-12-19** by "Spring Boot 4.2.x". Java 25 LTS and PostgreSQL 18 stand.

The versions were checked again on 2026-09-27 before the owner confirmed them, because "the latest" had moved since 2026-09-13:

- **Java 25 LTS**, not the newer Java 27. Java 27 was released on 15 September 2026, but it is a six-month release that stops getting security fixes after six months, so choosing it would mean a forced upgrade twice a year. The next long-term support release is Java 29, expected September 2027. Also offered: always take the newest release and upgrade every six months.
- **Spring Boot 4.1.x**, moving to 4.2 once its first patch release is out. 4.1.1 was released on 20 August 2026 and 4.2 is not released.
- **PostgreSQL 18**, moving to 19 only once it is released, available on AWS RDS, and a restore drill has passed on staging. PostgreSQL 19 was still at Beta 4 on 24 September 2026.

Version sources and upgrade policy: [stack.md](stack.md).
Design: [../design/low-level/issue-55-backend-versions-spike.md](../design/low-level/issue-55-backend-versions-spike.md).

## Spring Boot 4.2.x (2026-12-19)

**Status: Owner decision, 2026-12-19,** answering a question while starting E03-01 (#55).

- **The backend starts on Spring Boot 4.2.x.** Also offered: staying on 4.1.x and upgrading later.

The September entry said to move to 4.2 once its first patch release was out.
4.2.1 is out, and no backend code existed yet, so starting on 4.2 avoids an upgrade straight after the first code is written.
Java 25 LTS and PostgreSQL 18 do not change.
The E03-01 spike ran the same day, and every planned library works on 4.2.1. The exact versions are in [stack.md](stack.md), "Confirmed backend versions".
PostgreSQL 19 was released on 19 November 2026, but the owner's rule for it also asks for AWS RDS support and a passing restore drill on staging, and there is no staging yet.

---

## Frontend: Next.js with TypeScript, server-rendered (2026-09-13)

**Status: Owner decision, 2026-09-13, answering the frontend question** (options were Next.js with TypeScript, Vite with React and TypeScript, or keeping Create React App).

Storefront rendered on the server so search engines and WhatsApp link previews see product names, prices and photos; admin in the same app.

---

## Catalog: mainly electronics (2026-09-13)

**Status: Owner decision, 2026-09-13, answering "What does the shop sell?"**

---

## Services are independent, live in one codebase, and run together at launch (2026-09-13)

**Status: Owner decision, 2026-09-13, reached in three messages.**

1. The owner asked whether to follow a microservices architecture while living in one codebase.
2. The owner rejected describing it as a "modular monolith": services must be genuinely independent, called through their interfaces in-process now and replaceable by gRPC calls later.
3. Asked how services should run at launch, the owner chose "run together at launch, split per service later" over separate programs from day one or a few grouped programs.

The rules proposed to make this real are in [../design/high-level/service-boundaries.md](../design/high-level/service-boundaries.md) and are confirmed in their tickets.

## One repository for frontend and backend (2026-09-13)

**Status: Owner decision, 2026-09-13:** the owner stated the services "live in same codebase". `api/` and `web/` share the repository and deploy as two separate images.

## Service dependencies point one way (2026-09-13)

**Status: Owner decision, confirmed 2026-12-19** while starting E03-02 (#56). Was Proposed from 2026-09-13 (by Claude, while drafting the backend skills).
Also offered: discussing the table service by service first.
A fixed table of which service may depend on which: notification and audit depend on no other service, order orchestrates, payment never calls order.
It avoids module loops that Maven refuses to build and that would stop services moving to their own servers.
Rule 7 in [../design/high-level/service-boundaries.md](../design/high-level/service-boundaries.md).

## The backend modules (2026-12-19)

**Status: Owner decision, 2026-12-19, answering questions while starting E03-02 (#56).**

- **Thirteen services, with these names:** identity, catalog, media, inventory, cart, order, payment, invoice, shipping, promotion, review, notification, audit. Also offered: eleven, with media inside catalog and promotion inside order.
- **All of them are created now as empty modules.** Also offered: creating only the first few and adding the rest with their first feature.

**Delegated choices, 2026-12-19, for the same ticket:**

- **Adding a type to `shared-kernel` needs a dated entry in this file**, because all thirteen services depend on it.
- **`shared-kernel` starts with exactly these types:** `Money`, the ids `UserId`, `SkuId` and `OrderId`, `ErrorCode`, `ErrorCategory` and `ServiceException`.
An id goes in `shared-kernel` only when a service needs it but is not allowed to depend on the id's owner. Every other id lives in its owner's `api` package.
- **`Money` is never negative.** A refund or a discount is a positive amount with its own name, which matches the data model.

Design: [../design/low-level/issue-56-maven-module-skeleton.md](../design/low-level/issue-56-maven-module-skeleton.md).

## Service boundary checks (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-03 (#57).**

- **Code that crosses a service boundary fails the build.** The other option was a warning for a reviewer to read.
- **Calling another service while a database transaction is open is refused in the running shop too, not only in tests.** That one request fails, which is better than wrong data nobody notices. The other option was tests only.

Design: [../design/low-level/issue-57-service-boundary-checks.md](../design/low-level/issue-57-service-boundary-checks.md).

## Checking that contracts can cross a network (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-04 (#58).**

- **No gRPC code is written until a service really moves to its own server.** Until then, a trip through JSON and back proves that a contract would survive one.
- **A contract that cannot make that trip fails the build.** Samples are built automatically, so most new methods need no extra work. A record whose own rules refuse the automatic value needs one written by hand.

Design: [../design/low-level/issue-58-contract-round-trip-harness.md](../design/low-level/issue-58-contract-round-trip-harness.md).

## Settings that stop the program when they are wrong (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-05 (#59).**

- **There are no profiles (named sets of settings).** Every environment gives the program the same list of environment variables, and only the values differ. Staging therefore enforces exactly what production does, and no switch can make a server laxer. The other options were one profile per environment, or one shared by staging and production.
- **No setting has a default.** A missing one stops the program, and the message names it without printing any value.
- **`Secret` joins `shared-kernel`,** which now holds eight types. Several services will hold keys for outside companies, and a type that prints as a mask cannot be forgotten the way a rule can.
- **The public address must use https,** except on a developer's own machine (`http://localhost`).

Where servers keep their secrets is not settled here. The program reads environment variables, whichever store fills them.

Design: [../design/low-level/issue-59-validated-configuration.md](../design/low-level/issue-59-validated-configuration.md).

## Database changes and the two database roles (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-06 (#60).**

- **The rules in "Data rules live in the database" are followed as written:** one schema per service, money as whole paise, time with its time zone, UUIDv7 ids, and a database constraint for every rule that must always hold.
- **Four kinds of records cannot be rewritten by the running shop:** the audit log, stock movements, order status history, and received payment messages. A payment message may still be marked as processed or failed, and what was received stays as it came. The documents had named only the first two.
- **Database changes only go forward.** A mistake is corrected by a new change. If a release fails, the previous version runs against the already changed database, so every change must work with both.
- **The running shop never gets the password of the role that can change tables.** Only the migrate command does, so someone who breaks into the shop cannot drop or alter tables.

Design: [../design/low-level/issue-60-flyway-and-roles.md](../design/low-level/issue-60-flyway-and-roles.md).

## What an error tells a shopper (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-07 (#61).**

- **Asking for someone else's order, invoice or address answers "not found",** exactly as if it did not exist. "Not allowed" would tell a stranger that it exists.
- **A failed sign-in always gives the same answer,** whether the email is unknown or the password is wrong. The cost is that a shopper who mistyped their email is not told so. The gain is that nobody can check which emails have accounts.
- **The API sends codes and never sentences.** Every message a shopper reads is written in the website, so a new error needs its wording before it ships.

Design: [../design/low-level/issue-61-problem-details.md](../design/low-level/issue-61-problem-details.md).

## What may be written in the logs (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-08 (#62).**

- **Never logged:** emails, phone numbers, names, addresses, passwords, tokens, cookies, sign-in codes, payment signatures, private download links, and the bodies of requests, responses and payment messages.
- **A shopper's IP address (the network address their device connects from) may be logged for a security event only,** such as repeated failed sign-ins or a forged payment message. Without it, nobody could tell one attacker from a thousand shoppers.
- **A signed-in shopper's account id may be on their log lines.** It is a random id that says nothing about the person on its own, and without it one shopper's problem cannot be followed.
- **Every refused request leaves one line,** so the reference number on an error screen always leads somewhere. The cost is more log lines when robots try addresses that do not exist.

Design: [../design/low-level/issue-62-request-id-and-json-logs.md](../design/low-level/issue-62-request-id-and-json-logs.md).

## The store's health checks (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-09 (#63).**

- **Anyone on the internet may ask whether the store is up.** An uptime checker outside AWS needs that, and a visitor can see it anyway.
- **The public answer is only "up" or "down".** It never says which part failed or which version runs, because that helps nobody but an attacker. The reason is in our logs.
- **The internal checks can be reached only from the same machine.** The plan was to rely on the port never being published. Now a mistake there does no harm either.
- **A shopper waits at most 3 seconds for a free database connection,** and is then told to try again. The library's own limit is 30 seconds, and few people would wait that long.

Design: [../design/low-level/issue-63-health-endpoints.md](../design/low-level/issue-63-health-endpoints.md).

## What the API accepts, and from whom (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-10 (#64).**

- **A request may be at most 128 KB.** The largest honest one is a long product description. 40,000 characters of Hindi text need about 120 KB, and pictures have a limit of their own (#108).
- **Browsers are told to use only HTTPS for 30 days,** counted again from each visit (the header is called HSTS). It covers this one address, not `staging` or `media`, and the domain is not put on the browsers' built-in list. Those steps are hard to undo, so they are left to the owner. A year is usual once HTTPS has worked for a while after launch.
- **Every address is closed unless it is named as open,** also outside `/api`. The plan covered only `/api`.
- **The cookie that protects changes is called `__Host-XSRF-TOKEN`.** The plan had no prefix, and any subdomain could then have planted a value of its own.

Design: [../design/low-level/issue-64-http-filter-chain.md](../design/low-level/issue-64-http-filter-chain.md).

## How often is too often (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-11 (#65).** The numbers are in [security.md](security.md), "How often is too often".

- **600 requests a minute from one connection.** Mobile networks in India put many phones behind one address, so this stops floods and not shoppers.
- **Sign-in: 10 tries in 15 minutes for one email, 100 from one connection.** Ten is more than anyone needs who forgot a password, and far too few to guess one.
- **Emails that a stranger can make us send: 3 an hour to one address, 20 an hour from one connection.** It protects the person's inbox, and our good name as a sender.
- **Authenticator app codes: 5 in 15 minutes.** A code has a million possibilities.
- **Orders: 10 an hour for one account.** Counted per account only. The documents disagreed, and a second count per address would hit an office or a mobile network.
- **An account is never locked.** Attempts come back with time. The price: someone who keeps trying one email can keep its owner from signing in with a password for as long as they go on. Google sign-in and the reset link still work then.
- **Whoever is refused is told how long to wait.**
- **The address of a connection that goes over the 600 is written in the log,** once a minute at most, because it is a security event. Without it, nobody could block an attacker.
- **`Limit` and `RateLimiter` join `shared-kernel`,** which now holds ten types. Several services limit something, and none of them should know how the counting works.

Design: [../design/low-level/issue-65-rate-limiting.md](../design/low-level/issue-65-rate-limiting.md).

## The API's description (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-12 (#66).**

- **The running program has no page that shows the API, in any environment.** The tests write the description into a file, which any OpenAPI viewer can open. The plan was a web page (Swagger UI) on developers' machines. Something that is not there cannot be left open by mistake, as it was in the first version.
- **A change that breaks the old website is reported and not refused.** Website and API change together in one pull request, and the website's code no longer builds when it uses something that is gone. What remains is somebody with a page open during a release, and a person judges that better than a tool.
- **The file is public, with the addresses of the admin area.** The whole code is public, so hiding the file would hide nothing. Sign-in and the two-step check protect the admin area, and not secrecy.

Design: [../design/low-level/issue-66-openapi.md](../design/low-level/issue-66-openapi.md).

## Jobs that the program runs by itself (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-13 (#67).**

- **How each run went is kept in the logs only.** A table could feed an admin screen, but nobody has asked for one, and the alarms (E18-03) read the logs.
- **A failed run is not repeated sooner.** The next one is never far away, and it looks for everything that is still to do. Sending an email again after a pause is a matter of that email, and not of the job (E08-01).
- **`Job` joins `shared-kernel`,** which now holds eleven types. A service says what to do and how often, and the program does the locking and logging, so no service can forget them.

Design: [../design/low-level/issue-67-scheduled-jobs.md](../design/low-level/issue-67-scheduled-jobs.md).

## What happens to an event between services (2026-12-19)

**Status: Delegated choice, 2026-12-19, while building E03-14 (#68).**

- **No message broker at launch** (a separate program that carries messages between others). Events wait in our own database until a service really moves to its own server.
- **A finished event is kept for 30 days,** as long as the logs, because one explains the other. Also possible: deleting it at once, or keeping it for ever.
- **A listener that fails is tried eight times in about two hours,** with a pause that doubles from one minute. Then the program gives up and writes an ERROR line, so that a person hears of it on the same day. Trying for ever would hide the problem. The event is never deleted until somebody has dealt with it.

Design: [../design/low-level/issue-68-durable-events.md](../design/low-level/issue-68-durable-events.md).

## The website's addresses, language and versions (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-01 (#69).**

- **Short addresses:** `/c/<category>`, `/p/<product>`, `/brands/<brand>`, `/search`, `/compare`, `/cart`, `/checkout`, `/account`, and admin at `/admin` on the same domain. They stay short when shared on WhatsApp. Also possible: `/category/<name>` and `/product/<name>`. **This can be changed freely until the shop opens.** After that, search engines and shared links use the old ones.
- **English only at launch,** for shoppers and admin. A second language would double every sentence, email and legal page. It can be added later, but then every page is touched again, so the owner should say soon if Hindi is wanted.
- **Links to the first version's pages stop working.** They carry numbers of products that the new shop does not have, so there is nothing to lead them to. The "not found" page helps the visitor on (E04-03).
- **Node.js 26**, and not 24 as first proposed. It became the long-term version in October 2026, and gets security fixes about a year longer. This follows the owner's rule for Java.
- **TypeScript 6**, and not 7, until the lint rules support 7.

Design: [../design/low-level/issue-69-nextjs-scaffold.md](../design/low-level/issue-69-nextjs-scaffold.md).

## When the website cannot reach the API (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-02 (#70).**

- **The page says so, and offers to try again.** It never shows sample products, stand-in prices or default ratings, as the first version did.
- **It waits 10 seconds** for a page built on the server, and 20 seconds in the browser, where a payment may need longer.
- **A change is never repeated by itself.** Nobody can tell whether an order that got no answer was placed, so the shopper decides. The one exception is a change that the API refused because of an old security token, because then nothing has happened yet.

Design: [../design/low-level/issue-70-typed-api-client.md](../design/low-level/issue-70-typed-api-client.md).

## How the fixed theme is carried over (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E02-02 (#49).** No colour, font or other value changes.

- **The two fonts come from our own address,** and not from Google's. They are the same fonts. Pages show up faster, and Google does not learn who visits the shop.
- **Light colours only,** as today. The first version's dark values stay in the file, and nothing switches them on.
- **Movement stops for people whose device asks for it.** It is a setting for those who get dizzy from moving screens. Everyone else sees the same animations as today.

Design: [../design/low-level/issue-49-theme-tokens.md](../design/low-level/issue-49-theme-tokens.md).

## The logo and the icons (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E02-04 (#51).** The logo is part of the fixed theme (owner decision, 2026-09-13), so it stays exactly as it is.

**Revised 2026-12-22:** the owner picks a new logo (#354). Until then this one stays. See "A new name, a new address and a new AWS account" above.

**Revised 2026-12-23:** the new logo is for the name PolluxKart. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.

**Superseded 2026-12-24 for the drawing and the icons:** the owner chose the power p. See "The power p is the logo" above. What screen readers say stays.

- **The icon in the browser tab is the first version's file,** with its soft glow, and not a new drawing without it.
- **iPhones get a picture file of the same icon.** They never showed the first version's, because they cannot read that kind of file.
- **Screen readers say "PolluxKart home"** for a logo that leads to the home page.

Design: [../design/low-level/issue-51-logo.md](../design/low-level/issue-51-logo.md).

## Dark text on the teal buttons (2026-12-23)

**Status: Owner decision, 2026-12-23, answering #48 in a Claude Code session.**
The owner chose the recommended option.

- **Every teal button has dark text,** the theme's own `foreground`, in place of white.
  White on our teal is hard to read, above all for older shoppers and in sunlight: about 2.2 to 1, where 4.5 to 1 is the minimum.
  Dark text on it is about 6.9 to 1.
- **No colour value changes.** Only which colour of the theme stands on the teal.
- **The same goes for all other text on teal:** the teal badge and the count on the cart button.
- **The build refuses white on teal from now on,** in the code and on real pages in the browser tests.
- **The other four faint pairs stay as they were,** because the owner answered the teal buttons only: teal text on white, `muted-foreground` on `muted`, the success colour, and the teal focus ring.
  They are looked at again before launch.

**Delegated choice, 2026-12-23:** the admin pages follow the same answer, because they use the same buttons and are not a second theme. The ticket asked about this too.

Design: [../design/low-level/issue-48-dark-text-on-teal.md](../design/low-level/issue-48-dark-text-on-teal.md).

## Text that is hard to read (2026-12-20)

**Status: Superseded, 2026-12-29, by "The look of the shop: the shop window" above, which answers the four other pairs. Was: Delegated choice, 2026-12-20, while building E02-03 (#50).**

**Revised 2026-12-23, for the teal buttons only:** the owner chose dark text on them. See "Dark text on the teal buttons" above. The other four pairs stay as below.

Five colour pairs of the first version are too faint to read easily, above all white text on our teal buttons.
The owner's rule is that colours do not change, so **all five stay as they were for now.**

- **We recommend dark text on the teal buttons.** It uses a colour the theme already has, and has three times the contrast. This matters most to older customers, and to everyone in sunlight. It does change how a button looks, so only the owner can say yes.
- **A new pair must be readable.** The build fails for one that is not, or that nobody listed.
- **The five are looked at again before launch,** if #48 is still open then.

Design: [../design/low-level/issue-50-contrast-test.md](../design/low-level/issue-50-contrast-test.md).

## Buttons, links, badges and form fields (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E02-06 (#53).** Colours and fonts do not change.

- **Buttons and fields are 44 pixels high,** and were 32 to 40 in the first version. A thumb then hits them.
- **They are the browser's own form fields and dialog,** and not a library's. A phone shows the list its owner knows, and shoppers download less. A library (Radix) comes in only where the browser has nothing that fits, such as a menu.
- **Only the button styles that new pages use are carried over.** Others can follow.
- **A link inside a text is always underlined.** Teal alone is hard to notice. In the first version the line came only under the mouse pointer, which a phone does not have.
- **"Delivered" is dark text beside a green dot.** White on our green is hard to read, and the first version did not use it for this either.

Design: [../design/low-level/issue-53-base-components.md](../design/low-level/issue-53-base-components.md).

## When there is nothing to show (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E02-05 (#52).**

- **Shoppers see a reference with every error,** called "Reference". They can read it out on the phone, and support finds the exact moment in the logs. It says nothing about the shopper or the shop.
- **The page tries again only when somebody presses "Try again".** Thousands of pages that retry by themselves would keep a struggling shop down.
- **The general words are approved once, here.** A page that needs other words proposes them in its own ticket. The owner can change any sentence at any time.

Design: [../design/low-level/issue-52-list-states.md](../design/low-level/issue-52-list-states.md).

## What a shopper reads when something fails (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-03 (#71).**

- **Every sentence is in the design below,** so that the owner can read and change them in one place. They are in English, as the whole website is for now.
- **"Page not found" offers the way to the shop,** and since #118 the categories, with the search in the header above it.
- **Somebody who is not signed in goes to the sign-in page and comes back afterwards.** The way back only leads to pages of ours.

Design: [../design/low-level/issue-71-api-error-mapping-and-screens.md](../design/low-level/issue-71-api-error-mapping-and-screens.md).

## How quickly shoppers see a change (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-04 (#72).**

- **At once, for everything.** After an admin saves a price, a photo or a text, the next visitor sees it. One rule for all is easier to trust than a list of exceptions.
- **After five minutes at the latest, should the news of a change get lost.** The first visitor after that time may still see the old version while the new one is fetched. The cart always asks for the price itself, so nobody pays an old one.
- **The website keeps the answers of the API, and not finished pages.** Building a page from them takes milliseconds. In return a missing product gives a true "not found", and one strict security policy can cover every page (#73). The other option was to keep finished pages, which is a little faster and needs a weaker policy for catalog pages.
- **What is kept is in memory only.** A restart begins afresh.

Design: [../design/low-level/issue-72-catalog-page-caching.md](../design/low-level/issue-72-catalog-page-caching.md).

## What a browser may do on our pages (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-05 (#73).**

- **The strict policy is on every page.** The ticket offered a weaker one for catalog pages, as the price for keeping them ready-made. We keep the API's answers instead (see "How quickly shoppers see a change"), so there is nothing to trade.
- **No analytics script at launch.** Google Search Console needs none, and shows how people find the shop. Any later service has to join the policy and the privacy notice.
- **Nothing is reported to us when a browser stops something.** The browser tests of E05-06 will fail on it, before a release. Reports from real browsers are mostly about their own add-ons.
- **It is enforced from the first day, everywhere.** There is no real page yet that it could break.

Design: [../design/low-level/issue-73-content-security-policy.md](../design/low-level/issue-73-content-security-policy.md).

## What search engines and link previews show (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-06 (#74).**

- **Titles read "About us | PolluxKart".** The front page is "PolluxKart | Electronics online in India".
- **The front page's description:** "PolluxKart is an electronics shop run by a family business in India. Every order comes with a GST invoice."
- **The main address is `polluxkart.com`.** `www.polluxkart.com` will lead there. It is shorter, and every document uses it already. **Superseded 2026-12-22:** the shop gets a new address, and this one runs out. See "A new name, a new address and a new AWS account" above. **Revised 2026-12-23:** the address stays `polluxkart.com`. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.
- **A shared link without a product photo shows our logo** and "Electronics online in India", on white.
- **Only the real shop is listed.** Every copy, such as staging, asks search engines to stay out.
- **Account, cart, checkout, search and admin pages are not listed.**

Design: [../design/low-level/issue-74-seo-base.md](../design/low-level/issue-74-seo-base.md).

## How the website is tested (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-07 (#75).**

- **No minimum for test coverage** (the share of code lines that tests run). Such a number is easily reached with tests that check nothing. Instead, each ticket's test plan lists what must be tested.
- **A skipped test fails the checks.** It looks like a test that passed, and the first version had many.
- **A small stand-in of our own for the API, and not the library MSW.** Our website calls the API in one place only, so 70 lines are enough. In return its answers have exactly the types of the real API.

Design: [../design/low-level/issue-75-website-tests.md](../design/low-level/issue-75-website-tests.md).

## What the website's checks refuse (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E04-08 (#76).**

- **A page for shoppers brings at most 180 KB of scripts, compressed.** The plan proposed 150 KB. An empty page already measures 145 KB, because React and Next.js alone take about 130 KB, so 150 KB would have stopped the first real feature. The first version sent 775 KB. Raising the number needs a dated decision of the owner.
- **Admin has no limit.** Only the family uses it.
- **A known security hole that is high or critical stops every pull request,** also one that did not bring it. It counts only for libraries that reach the server or a shopper. A written exception with a date and a reason is possible.
- **Prettier decides how the code is laid out,** so that nobody has to talk about it.

Design: [../design/low-level/issue-76-frontend-checks-and-bundle-budget.md](../design/low-level/issue-76-frontend-checks-and-bundle-budget.md).

## The whole shop on one computer (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E05-01 (#77).**

- **Supported computers:** macOS and Linux, and Windows inside WSL (the Linux that Windows brings along). One set of commands works on all three.
- **The local database starts empty.** Sample products come with the admin screens for them (E09-03), and are entered through the API like real ones. So the shop itself never gets a command that fills in made-up data. The first version had one that anybody could call.
- **The images for our own computers and for the servers are the same.**
- **Docker images are named by their main version only,** such as `postgres:18`. Each build takes the newest repaired one.

This builds on "Frontend and API on one origin behind Caddy" (Proposed, 2026-09-13).
Design: [../design/low-level/issue-77-docker-compose-local-stack.md](../design/low-level/issue-77-docker-compose-local-stack.md).

## Short commands for the local shop (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E05-04 (#80).**

- **`make db-reset` works on this computer only.** When Docker is set to work on another computer, it refuses, and nothing switches that off.
- **Windows uses the same commands inside WSL.** There are no separate scripts for it.

Design: [../design/low-level/issue-80-make-targets.md](../design/low-level/issue-80-make-targets.md).

## The backend and the whole shop in `make ci` (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E05-05 (#81).**

- **Every pull request starts the whole shop once,** also one that changes only documents. With everything built before, it takes half a minute, and a rule about which changes may skip it would be wrong one day.
- **Docker and Java are now required** on the computer of everybody who opens a pull request. `make doctor` says so.
- **A known security hole in a library of the backend** is treated like one of the website: high or critical stops every pull request, and a written exception is possible.

When the hosted checks run is decided already: at a release, and by hand (owner decision, 2026-09-16).
Design: [../design/low-level/issue-81-ci-api-and-web.md](../design/low-level/issue-81-ci-api-and-web.md).

## The shop in real browsers (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E05-06 (#82).**

- **Three visitors:** an Android phone (360 pixels wide) and a laptop (1366 pixels) in the engine of Chrome and Edge, and an iPhone in the engine of Safari. Not Firefox, because every browser makes each test run longer.
- **Accessibility:** everything that the checker axe finds fails, and not only what it calls serious. This includes the rules of WCAG 2 AA, the usual standard. Only the faint colours that #48 asks the owner about are let through.
- **Speed, measured as a phone on a slow connection:** a score of at least 90, the full 100 for search engines, the main content within 2.5 seconds, 200 milliseconds without reaction and a jump of 0.1 at most. Raising one needs the owner's dated decision.
- **The tests live in `web/e2e/`** and not in a folder of their own, so they share the website's types, rules and libraries.
- **The steps of a failed test** are kept for 14 days on GitHub. Anybody can see them there, and they show made-up data only.

Design: [../design/low-level/issue-82-playwright-axe-lighthouse-harness.md](../design/low-level/issue-82-playwright-axe-lighthouse-harness.md).

## How the shop sends emails (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E08-01 (#101).**

- **An email that fails is tried 30 times in 24 hours,** after 1, 2, 4 and so on up to 60 minutes. Then it is given up. A person can have it sent after all within 30 days.
- **In rare cases an email arrives twice.** When Amazon does not answer, nobody knows whether it took the email. Sending again is better than losing an order email.
- **The address and the text are encrypted while an email waits, and erased once it is sent.** A link to reset a password is as good as the password, so nobody who reads the database may find one. What stays for 30 days is the kind of email, what it was about and when, without a name or an address.
- **Two things are to alert the owner:** an email that was given up, and any email that has waited for more than 15 minutes. The alarms themselves come with E18-03 (#177).
- **Amazon's mail service (SES) in staging and production, by the server's own rights.** There is no key that could be stolen. On our own computers a fake inbox, Mailpit, shows every email, and nothing leaves the computer.
- **Each kind of email has its own method in `NotificationApi`,** so no service can forget a value or write a text of its own. The first one asks a shopper to confirm their address. Its wording was settled with E08-03 (#103), see "What our emails look like and say".
- **That first email does not greet by name.** Anybody can type a stranger's address into the form, and what they type as a name would reach the stranger as a message from us.
- **`EmailAddress` joins the few types that every service shares,** because it prints as a mask and so cannot reach a log by accident.
- **The other stand-ins of E05-03 (#79) come with the feature that needs them:** the one for pictures with #108, and the one for Google sign-in with #96 (done).

Design: [../design/low-level/issue-101-email-outbox.md](../design/low-level/issue-101-email-outbox.md).

## How somebody gets an account (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-01 (#91).**

- **There is no account before the email address is confirmed.** So every account has a confirmed address, and the condition "confirmed address" for cash on delivery is always met. It costs a new shopper one step more before the first order. Looking around and filling a cart need no account.
- **The link in the email and the password together make the account.** With the link alone, a stranger could enter somebody else's address with a password of their own, and later read that person's orders.
- **The link works for 24 hours and once.** After that we delete what was entered, the address included.
- **A password has 8 to 128 characters.** About 38,000 that people use most are refused, and so is the email address itself. There is no rule about capitals or digits, because such rules lead to `Password1!`.
- **The form asks for the email address and a password only.** The name comes with the first delivery address.
- **No checkbox for terms.** The form says what we use the address for. Links to the terms and the privacy policy join it when those pages exist (E17).
  **Revised 2026-12-22:** a sentence with the links stands above the button, and the agreement is recorded. See "Consents and the marketing preference".
- **Somebody who registers an address that has an account** sees the same page as everybody. Only the email tells its owner, so nobody can find out who shops here.
- **Limits:** three emails an hour to one address, 20 an hour from one internet connection, and 10 passwords in 15 minutes for one link.
- **Passwords are stored with Argon2id,** and not with bcrypt. bcrypt ignores everything after 72 bytes, which is only 24 letters in Hindi.
- **Forms use a small helper of our own** and not react-hook-form and zod, which the plan had named. The browser checks the simple rules by itself, and shoppers download less. A large form in admin may still bring the two in.
- **The local shop has a second address with HTTPS,** because Safari keeps our cookies only there.

Design: [../design/low-level/issue-91-registration-email-verification.md](../design/low-level/issue-91-registration-email-verification.md).

## How long somebody stays signed in (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-02 (#92).**

- **30 days without a visit, and 180 days in any case.** Shoppers of the first version were signed out after one day and complained. Admins will have much shorter limits (E07-07).
- **No box "Keep me signed in".** Everybody stays signed in. Whoever uses a computer that others use too has a button to sign out.
- **An account is never locked.** Tries are only slowed down, as decided on 2026-12-19. A lock would let anybody shut a shopper out.
- **No email about a sign-in on a new device at launch.** Most of these would be about the shopper's own new phone, and people stop reading such emails. The list of devices comes with E07-03.
- **After signing in, back to the page that asked for it,** and only to pages of ours.
- **Confirming a new address signs the shopper in too.** They have entered their password just then.
- **Every failed sign-in gets the same sentence,** also for an address that was never confirmed. So nobody can find out who shops here. The sentence tells everybody to open the link in our email if the account is new.
- **We keep neither the browser nor the internet address of a session.** E07-03 then added the name of the browser.

Design: [../design/low-level/issue-92-sign-in-sessions.md](../design/low-level/issue-92-sign-in-sessions.md).

## What we show and keep about a device (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-03 (#93).**

- **The list of devices shows the browser and the system** ("Chrome on Android"), when it signed in and when it was last used.
- **We keep no internet address and no place.** The plan was to keep them. They are personal data, and they help nobody to recognise a phone, because a mobile network changes the address every day.
- **The name of the browser is deleted with the session.**
- **"Sign out everywhere else" keeps this device signed in.** Most people do it because of another device, and would only have to sign in again.
- **No email about it.** They have done it themselves just then.

Design: [../design/low-level/issue-93-sessions-list-sign-out-all.md](../design/low-level/issue-93-sessions-list-sign-out-all.md).

## How somebody gets a new password (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-04 (#94).**

- **The link works once, for 30 minutes.** That is long enough to find the email, and short for a link that is as good as a password.
- **It signs out every device, and signs in nobody.** Somebody else may have known the old password. For an admin, the password is only the first of two steps.
- **The owner of the account gets an email that the password was changed,** in case it was not they who did it.
- **An address without an account gets no email.** The page says "if this address has an account". Writing to strangers would cost us the trust of mail services, and they never asked for it.
- **Somebody who signs in with Google only can get a password this way.** The link shows that the address is theirs, as it does for everybody else.

Design: [../design/low-level/issue-94-password-reset.md](../design/low-level/issue-94-password-reset.md).

## What happens when somebody changes their password (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-05 (#95).**

- **All other devices are signed out, and this one stays signed in.** Somebody who changes their password often does it to lock somebody else out.
- **The owner gets the same email as after a reset.**
- **At most 10 tries in 15 minutes for one account,** so that nobody finds out the password at a computer that was left open.
- **Somebody who signs in with Google only gets a password with the link by email,** and not in this form. The link shows that they read the emails of that address, and the form could only ask whoever sits at the computer.

Design: [../design/low-level/issue-95-password-change.md](../design/low-level/issue-95-password-change.md).

## How somebody signs in with Google (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-06 (#96).**

- **The first time, they get an account at once,** without a password and without another page. The terms and the privacy notice are linked next to the button once they exist (E17).
  **Revised 2026-12-22:** the sentence and its links stand under the button, and the first sign-in records the agreement. See "Consents and the marketing preference".
- **An account that is there already is linked only if Google handles the emails of its address:** at `@gmail.com`, or for an organisation that uses Google's mail. For every other address Google only knows that it belonged to somebody at some time, and says so in its documentation. Then we ask for the password. The plan had been to link always.
- **A new password by email removes the link to Google.** Whoever reads the emails of the address today owns the account, and nobody else keeps a way in.
- **No button to disconnect Google at launch.** Too few people would use it, and the link by email does the same.
- **Admins sign in with email and password only,** and with the code of their app (#97).
- **We ask Google for the address only,** not for the name or a picture.
- **The button has the shop's own font.** Google's rules ask for Roboto, and the theme of the shop must not change.

Design: [../design/low-level/issue-96-google-sign-in.md](../design/low-level/issue-96-google-sign-in.md).

## What the audit log keeps (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E08-04 (#104).**

- **Ids only.** No name, email address, phone number or internet address. So an entry can stay when a shopper deletes their account, and leads to nobody then.
- **It is kept as long as the invoices.** Nothing deletes it, because nothing is old enough for years.
- **Too many wrong passwords for one address are written down** when the limit stops them, after 10 in 15 minutes, and at most once an hour.
- **A service writes an entry with one line, as an event in the transaction that makes the change.** The plan had been that each service listens to its own events and calls `audit`. Which service may depend on which stays as the owner confirmed it.
- **Every later feature adds its own actions.** The page for reading the log comes with E16-06.
  Revised 2026-12-21: it came, see "The history of changes".

Design: [../design/low-level/issue-104-audit-log.md](../design/low-level/issue-104-audit-log.md).

## How somebody becomes an admin (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-08 (#98).**

- **They create an account on the website first, and a command on the server then gives them the right.** The proposal was that the command creates the account and sends a link to choose a password. With that, a typing mistake would give a stranger the admin area.
- **The command works at any time,** also when there is an admin already, because it is the way back in when all are locked out. It works on staging too.
- **Whoever becomes an admin is signed out everywhere.**
- **The audit log says that somebody on the server did it,** and not who, because the command cannot know.
- **Revised 2026-12-21:** admins are made and removed by a command on the server only, never on a page. See "Accounts in admin".

Who the admins at launch are is for the owner to say, and never stands in this repository.
Design: [../design/low-level/issue-98-first-admin.md](../design/low-level/issue-98-first-admin.md).

## How admins sign in (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-07 (#97).**

- **Every admin needs an authenticator app,** an app on a phone that shows six new digits every 30 seconds. The code is asked each time they sign in, also on their own device.
- **With the password alone, an admin can do nothing,** not even see their own account. The proposal closed only the admin area.
- **An admin is signed out after 30 minutes without a visit, and after 12 hours in any case.**
- **5 tries for a code in 15 minutes.** This was settled with the other limits on 2026-12-19.
- **A lost phone needs a command on the server,** and later another admin (E16-05). There are no backup codes. **Revised 2026-12-21:** only the command, see "Accounts in admin".
- **No code is asked again before a refund or another important action.**
- **An admin gets an email when an app was set up for their account.**
- **`EncryptionKey` joins the shared kernel,** because notification and identity both encrypt secrets that they have to read again.

Design: [../design/low-level/issue-97-admin-codes.md](../design/low-level/issue-97-admin-codes.md).

## What a shopper tells us about themselves (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-09 (#99).**

- **A name, if they like.** The phone number stands with each address, because the courier needs the one of whoever takes the parcel. A second one in the profile would have no use, and we keep only what we need.
- **The email address cannot be changed at launch.** It is the key to the account, so a change needs its own safe way.
- **An address has a name, an Indian mobile number, house, street, landmark, pincode, city and state.** Street and landmark are optional. There is no second phone number, and no label such as "Home" or "Work".
- **Up to 20 addresses.** The one that was chosen last is the default, and before that the oldest one.
- **The shopper types city and state** until the list of pincodes exists (E10-04).
- **`IndianState` joins the shared kernel,** with the number that GST uses. Identity, order and invoice need the same list.

Design: [../design/low-level/issue-99-address-book.md](../design/low-level/issue-99-address-book.md).

## What somebody reads where they may not go (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E07-10 (#100).**

- **The API says "not allowed" (403)** to a shopper at an address for admins, and not "not found". The code is public, so the addresses are no secret.
- **The website says "We could not find this page".** A shopper who comes there by chance needs no lesson about admins.
- **For every address, somebody writes down who may call it.** An address for admins begins with `/api/v1/admin/`, and all others stand in a list. One that is in neither place fails the build.

Design: [../design/low-level/issue-100-admin-authorization-sweep.md](../design/low-level/issue-100-admin-authorization-sweep.md).

## How the catalog is arranged (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-01 (#105).**

- **Nothing is put in by us.** Which categories the shop opens with, and what is known about the products in each, is entered in the admin area. The design has a suggestion for phones.
- **A category can stand inside another one, and not deeper.** Such as Chargers inside Accessories. Shoppers see categories in alphabetical order.
- **A web address never changes.** It is made from the first name. Another name later changes only what people read, so links on other websites and in search engines go on working.
- **A category can be deleted only when nothing belongs to it.** There is no switch to hide one. From E09-03 on, shoppers see only categories with a product on sale.
- **A category can have an HSN code and a GST rate.** New products begin with them. Both are optional, and a chartered accountant must confirm the values.
- **No picture and no icon** for a category at launch.
- **A specification is a text, a number, "yes or no", or one of a list.** This never changes afterwards, because the values of the products would not fit. Only a list can make versions of a product, such as colours, and a text cannot be a filter.
- **Two admins cannot undo each other by accident.** Whoever saves from a page that is older than the newest change is told so, and nothing is saved. They load the page again and repeat their change.
- **Another order of the specifications is not in the audit log.** Every other change is. An order is seen at once, says nothing about money, and moving one to the top would make an entry for each place.
- **Admin pages are built on the server,** like the pages of an account. The plan had named TanStack Query and Table, two libraries that fetch and show data in the browser. They come when a page needs them, such as a large table that changes while somebody looks at it.
- **`Tidy` joins the shared kernel.** Every form needs the same: spaces at the ends, line breaks and invisible signs go away.

Design: [../design/low-level/issue-105-categories-spec-fields.md](../design/low-level/issue-105-categories-spec-fields.md).

---

## What a brand is (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-02 (#106).**

- **A name and a web address.** No logo and no description at launch. A logo belongs to the brand, and showing it can need their permission.
- **The web address never changes,** as for a category. The name is shown exactly as typed, such as "boAt".
- **The same name in other letters is refused,** for a new brand and for a new name of an old one, so one brand cannot stand in the shop twice.
- **Two admins cannot undo each other by accident,** as for a category.
- **From E09-03 on, shoppers see only brands with a product on sale,** and a brand that a product has cannot be deleted.

Design: [../design/low-level/issue-106-brands.md](../design/low-level/issue-106-brands.md).

---

## How products are entered (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-03 (#107).**

- **The description** has paragraphs, lists, headings and bold words, typed with a few plain signs, and a preview while typing. No links and no tables.
- **One category for each product.** It can change as long as no specification is filled in.
- **On sale** needs an HSN code, a GST rate, the country where it was made, the manufacturer or importer, and one version with a price. A picture joins them with E09-04. The warranty and the specifications may be missing.
- **The country of origin is chosen from a list,** and stored as two letters such as `IN`. Since 2026-07-01 the law wants shoppers to filter imported goods by country, and typed names would not fit together. Details: [compliance.md](../product/compliance.md), section 3.
- **A brand has each product name once,** in any letters. Two brands may have a product with the same name.
- **What shoppers have seen is never deleted,** only taken off sale, because an order may name it.
- **The code of a version is typed by the admin,** because it is the shop's own number. Each code exists once in the shop.
- **The warranty** is a number of months, or nothing.
- **A new price counts at once.** When shoppers see the product already, a question names the old and the new price first.
- **Two admins at once:** the second one is told that somebody else was quicker, and nothing is overwritten. A save that changes nothing leaves no trace.
- **No import from a spreadsheet at launch.**

Design: [../design/low-level/issue-107-products-skus-admin.md](../design/low-level/issue-107-products-skus-admin.md).

## Pictures of products (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-04 (#108).**

- **A picture goes through our API, and not straight to Amazon's storage as first proposed.** The admin's browser makes it small before it sends it, so the API can take it easily, and nothing unchecked is ever stored. Also possible: a permission for the browser to write to Amazon's storage, a waiting area there, and a check afterwards.
- **JPEG, PNG, WebP and AVIF are taken,** and stored as JPEG. Never SVG, because it can hold a program.
- **We store our own painting of every picture,** in 320, 640 and 1280 pixels. So neither a hidden program nor the place where a photo was taken reaches a shopper.
- **The longer side needs at least 640 pixels.** Any shape is fine, and each picture is shown whole and on white. The API takes files of up to 4 MB, and a photo of any size can be chosen.
- **A product has up to twelve pictures,** and needs one before it goes on sale. The first one stands in lists.
- **Each picture needs a text** for people who cannot see it. It begins as the name of the product.
- **A picture can belong to one choice,** such as the colour "Blue", and not to one single version. So a blue picture fits the blue versions with 128 GB and with 256 GB.
- **Files are never deleted,** because an old email or page may still show them. A thousand pictures need less than 1 GB.

Design: [../design/low-level/issue-108-product-image-upload.md](../design/low-level/issue-108-product-image-upload.md).

## Lists of products (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-05 (#109).**

- **A page has 24 products,** which fills rows of two, three and four.
- **The newest stand first.** Shoppers can also sort by price and by country of origin. There is no order by popularity, because we have no sales to count yet.
- **A card shows the lowest price that fits the filters,** with "from" when other versions cost more. Also possible: the price of one version that an admin picks, or a range.
- **Two brands and one size mean "either brand, with that size",** and one and the same version must have all that was chosen.
- **The number beside a choice is what a shopper sees after choosing it.** A choice that leads to nothing is left out, unless it is chosen.
- **A category also lists what stands in the categories inside it.**
- **What is out of stock stays in the list,** and is marked as soon as the shop counts its stock (#119).
- **A link with a filter that nobody fits any more opens an empty list** and not an error.

Design: [../design/low-level/issue-109-product-listing-api.md](../design/low-level/issue-109-product-listing-api.md).

## Search (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-06 (#110).**

- **Results come after pressing "Search".** Suggestions while typing can follow when shoppers miss them.
- **The search looks at the name, brand, model number, category, and the codes and choices of versions,** and not at the description.
- **Every word that was typed must fit.** It does not matter where somebody writes a space, a hyphen or an accent.
- **The best match comes first,** and what stands behind "for" is not the name of a product. So a phone comes before its cases.
- **Spelling is forgiven only when nothing fits,** the page says so, and numbers are never repaired.
- **Results have the filters by brand, category, price and country, and the orders of every list.** Not the specifications.
- **Nothing found leads to the categories.**
- **English only at launch,** because every name in the shop is in English.
- **A comparison of our own instead of PostgreSQL's search for texts,** which the plan of September named. That one finds nothing for "sma566b", "128gb" or "one plus", and takes an A56 for a misspelled A57. No other program is added.
- **The website does not keep results for other visitors.** What people type has no end, and the API's limit for each visitor must hold.

Design: [../design/low-level/issue-110-product-search.md](../design/low-level/issue-110-product-search.md).

## Header and footer (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-14 (#118).**

- **The menu has every category with something on sale, from A to Z,** with the ones inside it. Also possible: a list that an admin arranges.
- **It is a panel at the side, on phones and on laptops.** No bar at the bottom, and no row of categories across the top.
- **The search is always in sight.** On a phone it has a row of its own.
- **The header stays while scrolling on a laptop, and not on a phone,** where it would cover a sixth of the page.
- **Signing in leads back to the page where somebody was.**
- **The header says the name of whoever is signed in,** and the browser asks for it after the page has arrived. So pages of the catalog stay the same for everybody.
- **The footer leads only to pages that exist, and says only what is true.** The seller's legal name, address, GSTIN and contact come with #171, and the pages about the law with #170. Both must be there before the shop opens.
- **No sign for a cart before there is a cart (#125), no bar with news, and no social media, phone number or WhatsApp** until the owner names some.

Design: [../design/low-level/issue-118-header-footer.md](../design/low-level/issue-118-header-footer.md).

## Front page (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-07 (#111).**

- **In this order: what the shop is, the categories, the 12 newest products, and what people can count on.** The search stands above, in the header.
- **Nobody chooses the products by hand.** The newest need no work, and cannot be out of date. Also possible: an admin picks some.
- **No large banner.** Somebody would have to make new ones, and it would slow the page down.
- **Three promises, each true for every product:** a GST invoice with every order, prices with all taxes and never above the MRP, and the country of origin. Returns, cash on delivery and the time of delivery are not decided yet, so the page is silent about them.
- **No number about the shop,** such as its customers or its years. The owner has given none.
- **With nothing on sale, the page says that the first products are coming.** It never shows made-up ones.

Design: [../design/low-level/issue-111-home-page.md](../design/low-level/issue-111-home-page.md).

## Pages of categories (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-08 (#112).**

- **Filters:** brand, two typed prices, country of origin, and the specifications that an admin marked as filters. Several choices of one kind mean "one or the other". Also possible for the price: a slider, which is hard to use by thumb and by keyboard.
- **Nothing changes before somebody presses the button,** which says how many products there will be. Also possible: the list changes with every tick, and jumps while somebody is still choosing.
- **On a phone the filters are in a panel at the side,** like the menu. Earlier documents said a panel from below.
- **What is chosen stands above the products,** and a press takes it away. It makes no new step for the back button.
- **"Previous page" and "Next page",** 24 products on each. Also possible: "Load more", but then no page has an address that somebody can send to a friend.
- **A category leads to the ones inside it at the top.** It has no text and no banner.
- **A category has no page until something in it is on sale.** It answers "not found", and the menu does not name it.
- **Search engines list a category and its further pages, but never one with a filter or another order.**
- **Open: which specifications stand on the card of a product.** None do yet. Somebody who knows the goods must choose two or three for each category.

Design: [../design/low-level/issue-112-category-listing-page.md](../design/low-level/issue-112-category-listing-page.md).

## Pages of brands (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-10 (#114).**

- **The page of a brand works like the page of a category,** with filters by category, price and country of origin.
- **Its name stands at the top, without a logo and without a text,** because a brand has neither in admin.
- **There is no page with all brands.** It can come when there are many.
- **A brand has no page until something of it is on sale.** It answers "not found".

Design: [../design/low-level/issue-114-brand-pages.md](../design/low-level/issue-114-brand-pages.md).

## Pages of products (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-09 (#113).**

- **The cheapest version on sale is shown first,** because its price stands in the lists. Also possible: the one that an admin entered first.
- **The chosen version stands in the address,** in the words of the filters, so somebody can send exactly that one to a friend. For search engines all versions are one page.
- **A card in a list leads to the version that the filters ask for.** Whoever looks for blue ones gets the blue one, with the price that stood on the card.
- **A combination that does not exist leads to the nearest one that does,** and the page says what else changes. Also possible: a grey button, which does not say why.
- **A press on a picture shows it as large as the screen.** Pictures of the chosen version come first, and no picture of another version, unless there is nothing else. Then the page says so.
- **The number of pieces in the box is a field of every product, and 1 when nobody says anything.** The law wants it on the page. Also possible: a specification of each category, which somebody can forget.
- **A specification that nobody filled in says "Not specified".** A gap could also mean "no".
- **There are no similar products.** Nothing in the shop knows yet what is similar.
- **A product that is not sold any more answers "not found",** like one that never existed. Also possible: a page that says so and leads to its category. That can come when there are old links to it.
- **The page promises only what is true today:** the warranty that an admin entered, and a GST invoice. Returns, delivery, stock and stars join it with their own tickets, and nothing holds an empty place for them.

Design: [../design/low-level/issue-113-product-page.md](../design/low-level/issue-113-product-page.md).

## What others show of a product (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E09-12 (#116).**

- **The title is the brand and the name:** "Samsung Galaxy A56 | PolluxKart". Also possible: the name first, and the brand after it.
- **A link on WhatsApp shows the photo, the name and some facts, and no price.** WhatsApp keeps a preview for weeks, and an old price would disappoint. The requirements of 2026-09-13 said "photo, name and price".
- **The photo is shown whole and on white,** in the shape that all apps want. Also possible: a designed card with our colours, which needs a design first, and shows the product smaller.
- **A link to the blue version shows the blue one.**
- **The text below the title is made of facts that the page shows.** Nobody has to write one for each product. Also possible: one more field in admin.
- **Search engines read the price of the version on the page, and nothing about stock or stars** until the page shows them.
- **Categories and brands keep the standard picture with our logo.**

Design: [../design/low-level/issue-116-product-structured-data.md](../design/low-level/issue-116-product-structured-data.md).

## Delivery areas and the delivery estimate (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-04 (#122).**
The owner's three questions on #122 were answered the same day, in "Delivery areas and cash on delivery are set in admin" below. These choices are how #122 builds within that answer, until #327 brings areas that admins add.

- **A zone is a state or union territory, from the directory.** 36 zones, one for each. Also possible later: a list of pincodes that wins over its state, for a city that is faster than the rest.
- **No days are made up.** Admins type them for each zone on `/admin/delivery-areas`, and a zone without them says "We cannot say yet how long delivery to ... takes." Every zone starts as "Not decided yet".
- **Days, not dates.** A date needs the shop's holidays and a cut-off time for orders, and nobody has given them. The admin page asks for days "from the order to the shopper's door".
- **Cash on delivery is shown nowhere yet,** not even "available in serviceable areas": the switch for each area comes with #327.
- **Any state can be "No, not yet" at any time,** and shoppers there read "We do not deliver to ... yet. Try another address."
- **The India Post directory comes in by a command that reads a downloaded file,** `import-pincodes`, when somebody runs it. Not on a timetable: the directory changes a few times a year, and a person should read the report. Nothing of it is in the repository.
- **The import compares before it writes, in one transaction, and never deletes.** The same file twice writes nothing the second time and says so. A pincode that the file leaves out stays, so a file of one state cannot empty the others.
- **A pincode whose rows name two states is refused;** two districts are settled by the most rows, on a tie the first in the alphabet.
- **Admins change a zone with its version,** and a save that changes nothing leaves no trace.
- **The address for everybody has no tighter rate limit** than the 600 a minute of every connection. The directory is public, and the days are shown to everybody anyway.
- **The pincode is kept only while the page is open,** never in a cookie or the browser's storage. The form checks when the shopper presses "Check", not while they type.

Design: [../design/low-level/issue-122-pincode-delivery-estimate.md](../design/low-level/issue-122-pincode-delivery-estimate.md).

## Delivery areas and cash on delivery are set in admin (2026-12-21)

**Status: Owner decision, 2026-12-21.** The owner gave it to the session that built #120, which posted it on #122.

> "[cash] on delivery and areas should be configurable from admin, we should have a proper way of adding an area with lat long or with area coverage in best possible way"

- **Cash on delivery is offered where admins switch it on, area by area.** The switch comes with #327 (E10-07). Until then nothing shows it.
- **The days of delivery are entered by admins in admin,** as #122 builds it.
- **Areas that are not served are set by admins in admin,** as #122 builds it.
- **Admins add areas themselves** in #327: by states, districts, lists of pincodes, or a circle around a point given by its latitude and longitude. The 36 state zones of #122 become areas without changing any answer.

This answers the open question of "Cash on delivery (2026-09-13)". Its limits, such as the largest order that may be paid in cash, stay with #134 (E12-05).

## Delivery areas that admins add (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-07 (#327).**
It builds the owner's decision "Delivery areas and cash on delivery are set in admin" above, and replaces the 36 zones of "Delivery areas and the delivery estimate".

- **An area is a name, what it covers, what shoppers read there, and a switch for cash on delivery,** with a version and an audit entry for each change.
- **An area covers states, districts, lists of pincodes and circles around a point,** mixed as needed. A circle is a middle point, which admins paste from a map app, and a radius of 1 to 500 km.
- **No shapes drawn on a map, and no PostGIS** (an add-on of PostgreSQL for maps). The directory gives points, not borders, so a drawn shape would be no more exact than circles with districts and lists. A map to pick the middle point may come later, if wanted.
- **The first area of the list that covers a pincode answers,** and "Everywhere else" comes last, fixed, starting as not decided. Admins order the list with "Move up" and "Move down", which save at once.
- **A new area goes first, unless the admin chooses last.** A new area is usually the more exact one, such as a city inside a state.
- **The edge of a circle belongs to it,** measured to the nearest metre along the Earth.
- **The point of a pincode is the median of its post offices,** without missing points and points outside India, so that one post office far away does not move it. A file without a point leaves the old one. A pincode without a point is in no circle, and the admin pages count such pincodes.
- **Nothing is saved before admins see how many pincodes move,** in a preview that makes the change and undoes it. Any change after the preview asks again. "Check a pincode" names the area that answers and why.
- **Which area answers is worked out when asked, not stored.** One query for one pincode, however many areas there are.
- **Only decided states became areas in the migration.** "Everywhere else" answers "not decided" for the others, as their zones did, so no answer changed.
- **Cash on delivery only where an area promises days,** and on the page of a product only after a pincode is checked. Its limits, such as the largest order, stay with #134.
- **Limits:** names of 60 letters, 20,000 pincodes, 1,000 districts and 20 circles in one area.
- **A request about areas may be up to 512 KB,** so that a courier's list of 20,000 pincodes fits in one save. Every other request stays at 128 KB, and pictures at 4 MB.

Design: [../design/low-level/issue-327-delivery-areas.md](../design/low-level/issue-327-delivery-areas.md).

## Comparing products (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E09-11 (#115).**

- **At most four products, all from one category.** More do not fit on a laptop, and a phone and a cable have no specification in common.
- **Whole products are compared, and not their versions.** The price is that of the cheapest one, as on the cards, and a row such as "Storage" says everything that somebody can buy. Also possible: 128 GB against 256 GB of one phone, which its own page already shows. The design of 2026-09-13 had versions in the address.
- **What is ticked is remembered as long as the tab is open,** and in the address of the comparison. Also possible: for weeks, when somebody has forgotten it.
- **Our server never hears what somebody ticks,** until they open the comparison.
- **A bar at the bottom of the screen shows how many are chosen, also on a phone.** It is one line high there.
- **A fifth product, or one of another category, changes nothing,** and a sentence says why. Also possible: the oldest one makes room, which somebody would notice too late.
- **A row that differs says so in a word and has another ground.** What nobody told us is no difference.
- **There is no button "Only differences".** It can come when a category has many specifications.
- **Only specifications that an admin marked for comparing are shown.**

Design: [../design/low-level/issue-115-compare-products.md](../design/low-level/issue-115-compare-products.md).

## The list for search engines (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E09-13 (#117).**

- **A product that is not sold any more leaves the list at once,** because its page answers "not found". Also possible: it stays for a while, and its page says what there is in its place.
- **The list names no pictures.** The page of each product names its own.
- **It names no time of the last change.** The database does not know one for products, and search engines stop believing a wrong one.
- **It is one file.** 50,000 addresses fit, and an error in the log says from 40,000 on that it must be split.
- **When the API does not answer, there is no list.** Half of one would say that the other products are gone.

Design: [../design/low-level/issue-117-catalog-sitemap.md](../design/low-level/issue-117-catalog-sitemap.md).

## Reservation expiry (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-06 (#124).**

- **The sweeper gives back an active reservation 15 minutes after its hold ended.** The order service's own expiry job, which first asks whether the shopper paid, has those 15 minutes to act first. Also possible: 5 minutes, which frees stuck stock sooner but gives back a paid order's stock more often when Razorpay is slow; or an hour, which blocks the stock of a crashed order for longer.
- **The sweeper runs every minute.** A run that finds nothing reads one small index. Also possible: every 5 minutes, which saves very little.
- **No alert when the sweeper gives stock back, only a log line** `reservations_expired` at `WARN` with the count. Each release fixes itself, and an alert for something already fixed teaches people to ignore alerts. The alarm for a sweeper that stopped comes with the alarms (E18-03). Also possible: an alarm on `reservations_expired`, one more line of Terraform in E18-03.
- **The grace period and the schedule are constants in the code, not settings,** so that two copies of the program never disagree about when a reservation has expired.
- **The job is called `reservation_expiry`,** the name that the code and the skills already gave it.

Design: [../design/low-level/issue-124-reservation-sweeper.md](../design/low-level/issue-124-reservation-sweeper.md).

## Reserving stock (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-05 (#123).**

- **Stock for a shopper who pays online is held for 30 minutes, as proposed.** The order service says how long, from 1 to 60 minutes, because only it knows how a shopper pays. Also possible: a longer hold, which blocks other buyers longer, or a shorter one, which can cancel slow payers.
- **An order that wants more units than are free is refused as a whole,** and the answer names each version that has too few, without a number. The shopper changes the cart and tries again. Also possible: hold what there is and say how many, which shows a number that may be wrong a second later.
- **No page of its own shows which orders hold stock.** The history of each version already names the order of every hold and release. Also possible: a list of active reservations for each version, which can come with the orders in admin (#147).
- **A reservation is one row with its lines in a second table,** so that it has one status, one key and one hold time. `data-model.md` had planned one row for each order and version.
- **Commit, release and consume name the reservation and need no key of their own,** because a reservation moves one way only, and a repeated move changes nothing. Reserving needs a key, and a refusal saves nothing, so the same key may try again.
- **The database refuses a status that goes backwards, a second live reservation of one order, and any change of a reservation but its status.**

Design: [../design/low-level/issue-123-stock-reservations.md](../design/low-level/issue-123-stock-reservations.md).

## The guest cart (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E11-01 (#125).** The six questions of the ticket were not very important in the sense of the owner's rule, so each took the recommended option.

- **At most 10 of one version in a cart, for every product.** Also possible: a lower limit for some products, such as phones, as a field of the product later.
- **A guest cart is kept 30 days after its last change,** and its cookie lasts as long. A job deletes older ones every hour. Also possible: 7 or 90 days.
- **The cart shows each line's amount and a subtotal before sign-in,** all worked out by the server from today's prices, with "Inclusive of all taxes." and "Delivery is worked out at checkout." The total of an order comes only from checkout (#131). Also possible: only the price of each line, and every sum at checkout.
- **After "Add to cart" the shopper stays on the page,** and a short message beside the button says "Added to your cart." with a link to the cart. Also possible: going to the cart page, or the cart drawer (#128), which may change this.
- **At most 50 different versions in one cart.** Also possible: no limit, which leaves a cart that nobody can read in one call.
- **An empty cart says "Your cart is empty" and leads to the front page.** Also possible: links to the categories.
- **Adding a version that is out of stock is refused,** and the page of that version shows a sentence in place of the button. A quantity above what is in stock is not checked when adding: #127 decides that, and placing the order checks again.
- **An add that would make more than 10 is refused,** and the cart stays as it was. Also possible: lowering it to 10 without asking.
- **A card adds its product only when exactly one version fits the list,** and says "Choose a version" when several do, because a card cannot know which one the shopper wants.
- **A line of a product that is not sold any more stays in the cart, marked "No longer sold", without a price, and out of the subtotal,** until the shopper removes it. #127 may decide more.
- **At most 100 new carts an hour for each internet connection,** so that one computer cannot fill the database with empty carts. A browser that has a cart is never counted.
- **The newest line stands first.**

Design: [../design/low-level/issue-125-guest-cart.md](../design/low-level/issue-125-guest-cart.md).

## The price and Add to cart at the bottom of a phone (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E09-15 (#341).** The three questions of the ticket were not very important in the sense of the owner's rule, so each took the recommended option.

- **The bar shows only once the price block has gone out of sight,** above or below the screen. Where the price block stands on the first screen, a bar there would say the same price twice, with two buttons of the same words on one screen. Where it begins below the first screen, as on an iPhone 15, the bar is there from the start. Also possible: always on a phone, which costs a strip of about 60 pixels of the first screen.
- **It stands above the bar of compare, in one band at the bottom of the screen.** The band is one part of the page that stays at the bottom until the footer comes, so neither bar covers the other or the footer. Also possible: one bar with both, which does not fit in one line on a phone.
- **Only on screens narrower than the laptop layout (1024 pixels).** On a laptop the price stands beside the pictures, and the header with the cart stays at the top. Also possible: on every screen.
- **For a version that is out of stock, the bar says so and has no button,** from the same answer as the line under the price. When nobody could check the stock, it has the button, as the page does.
- **The bar shows the price and the MRP,** crossed out only when the price is lower, without the percentage and "Inclusive of all taxes", which stay in the price block.
- **What the keyboard leads to never stands behind the band:** the room kept for it is the band's measured height, the bar keeps its place while it is hidden, and the page moves what has the focus above the band when the band grows over it.

Design: [../design/low-level/issue-341-product-bottom-bar.md](../design/low-level/issue-341-product-bottom-bar.md).

## The cart drawer and the count (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E11-04 (#128).** The four questions of the ticket were not very important in the sense of the owner's rule, so each took the recommended option.

- **The drawer opens only when the shopper presses the cart button.** "Add to cart" keeps its own sentence and link. Also possible: open it after every add, which takes the focus away from the page and covers it, on a phone most of all.
- **The drawer shows what the page of the cart shows:** each line's photo, name, version, price, notices, quantity with minus and plus, amount and "Remove", and the subtotal, every amount from the server. Also possible: names and quantities only, which hides a new price or a line out of stock until the cart page.
- **On a phone it comes in from the side, as on a laptop,** from the right edge where the cart button stands, so the shop has one motion for a panel. Also possible: up from the bottom on a phone.
- **"View cart" only, until checkout exists (#131).** Then the drawer can gain "Go to checkout".
  **2026-12-22:** the checkout exists, and the drawer has "Go to checkout" above "View cart" (#131).
- **The count is the number of things in the cart,** the same as "Subtotal (3 items)", with "9+" above 9 and the first version's colours, white on teal, until the owner answers #48. **Revised 2026-12-23:** dark text on teal, as the owner chose for the buttons ("Dark text on the teal buttons"). A screen reader hears "Cart, 12 items". The number stands over the corner of the icon, beside the button, so the button shows only "Cart", which its name holds word for word.
- **The count reads the whole cart from the browser,** with the request of the page of the cart, once on each page that the browser loads. Also possible: an address in the API for the number alone, which would do the same work and could differ from the drawer.
- **The answer of the request that left last wins,** in the count, the drawer and the page of the cart.
- **The drawer asks for the cart anew each time it opens,** and shows the subtotal and "View cart" above the lines.
- **The bar at the bottom of a product's page on a phone is a ticket of its own, #341,** and no longer part of #128.

Design: [../design/low-level/issue-128-mini-cart-drawer.md](../design/low-level/issue-128-mini-cart-drawer.md).

## Notices in the cart (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E11-03 (#127).** The four questions of the ticket were not very important in the sense of the owner's rule, so each took the recommended option.

- **When a price goes down, the cart says so too,** as when it goes up. Also possible: only rises. One rule for both is honest and easy to trust.
- **A notice of a new price stays until the shopper presses "OK" on it, or adds more of the version from a page that shows the new price.** Also possible: it goes after the first read that shows it. A read cannot know whether a person saw it, because the count of the cart drawer (#128) reads the cart on every page.
- **A line with more than can be bought now keeps its quantity and says so,** without the number of units. Placing the order refuses what is not there (#133). Also possible: lower the quantity by itself, which changes what the shopper chose, on a read, from a number that is old a minute later.
- **A line that is out of stock or not sold any more stays where it was, marked,** and one sentence above the lines counts the lines that changed. Also possible: a section of its own, which moves lines while the shopper looks at them.
- **The price seen is the price that the page showed,** sent by the browser with "Add to cart" and "OK". Also possible: today's price at each press, which hides a rise from a shopper whose tab is old. A wrong price sent by hand changes only the notice on that shopper's own cart, never what anybody pays.
- **A change of the quantity does not end a notice of price,** because a press of plus is no answer to it.
- **At a merge, a version that both carts held keeps the lower of the two prices seen,** so a rise above either shows. Also possible: the higher.
- **The subtotal counts what is out of stock too,** as before. Also possible: leave such lines out, which makes the subtotal jump with the stock, and leaves it unknown when inventory does not answer.
- **When inventory does not answer, the cart shows without any word about stock,** and says once that it could not check. "Add to cart" is still refused then, as since #125.

Design: [../design/low-level/issue-127-cart-notices.md](../design/low-level/issue-127-cart-notices.md).

## The signed-in cart and the merge on sign-in (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E11-02 (#126).** The four questions of the ticket were not very important in the sense of the owner's rule, so each took the recommended option.

- **A version in both carts gets both quantities added together, at most 10,** and its line on the cart says so until the shopper changes it. Also possible: keep the larger of the two. Adding loses nothing that the shopper chose, and the sentence and checkout show the number before anybody pays.
- **When the merge changes something, the cart says so:** on the line whose quantities were added, with the sum when it was over 10, and above the lines when versions did not fit. Also possible: no message.
- **After sign-out, that device shows an empty cart.** The account's cart is not copied into a new guest cart, because the computer may be shared. Also possible: keep showing the account's cart as a guest cart.
- **A new account merges the guest cart too,** as every way of signing in does.
- **The merge happens in the cart service, on the first cart request that carries both a session and a guest cookie,** and the website asks for the cart from the browser once on every page that a signed-in browser loads, so that the answer can make the browser forget the guest cookie, which a page built on the server cannot do. This replaces "Listens to identity's sign-in event", which the service docs had proposed: such an event would have to carry the token of the guest cart into the database, and identity may not call the cart. A read of the cart then writes once after a sign-in.
- **The quantities are not lowered to the stock at the merge,** which the ticket had proposed. A cart holds no stock, a number from the stock is old a minute later, a guest cart may already hold more than is in stock, #127 shows a notice on such a line, and placing an order checks again.
- **A cart holds at most 50 versions after a merge too: the 50 newest stay,** and the cart says how many did not fit. Also possible: keep every line past 50, which every later step, such as checkout, would then have to handle.
- **Every guest line arrives, also one that is not on sale any more or out of stock,** as a guest cart keeps such lines too.
- **An admin who has entered the password and not yet the code is a guest for the cart.**
- **The answer of a signed-in request forgets the guest cookie also when its cart was gone already,** for example after 30 days. Also possible: forget it only after a merge, which leaves a dead cookie that every request sends again.

Design: [../design/low-level/issue-126-signed-in-cart-merge.md](../design/low-level/issue-126-signed-in-cart-merge.md).

## The wishlist (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E11-05 (#129).** None of the questions of the ticket was very important in the sense of the owner's rule, so each took the recommended option.

- **Only a signed-in shopper has a wishlist.** It belongs to the account, so it is the same on every device. Also possible: a wishlist of the browser for guests, which would need its own cookie and its own merge.
- **A signed-out shopper who presses the heart signs in, and comes back to the same page with the product saved.** The product waits in the tab's sessionStorage for 30 minutes at most. Also possible: sign in, and press the heart again.
- **A wish is a whole product, not one version.** Also possible: one version, which needs a heart for each and a choice before saving.
- **A wishlist holds at most 100 products,** so one question to catalog answers for all of them, and the 101st is refused with `wishlist_full`. Also possible: no limit, which makes every read grow with the list.
- **A wish shows today's price, and "No longer sold" when the product is not on sale.** It shows no stock, as cards in lists do not. Also possible: stock on each wish, from inventory.
- **No sharing of a wishlist.** A link that shows it to others is a later ticket if shoppers ask.
- **The heart's name says what pressing it will do,** "Add Galaxy A56 to your wishlist" or "Remove Galaxy A56 from your wishlist", and the heart is filled while the product is in. It has no `aria-pressed`, because the ARIA Authoring Practices advise against a toggle button whose name changes. Also possible: one name and `aria-pressed`.
- **The filled heart is in the colour of the text,** so its state is told by its shape and needs no colour with a meaning of its own. Also possible: red, which the theme has only as the colour of danger.
- **"Move to cart" for a product with exactly one version on sale, which then leaves the wishlist; "Choose a version" leads to the page of a product with several.** When the cart refuses, the wish stays and says why.
- **Saving a product that is in already changes nothing, and it keeps its first place.**
- **Every answer is the whole wishlist,** as the cart's is, so every heart of a page and the page of the wishlist show it without asking again.
- **`ProductId` is a record in `catalog.api`, not in `shared-kernel`,** because only services that may use catalog need it. The answers of a product's page and of a card now name the product's `id`.

Design: [../design/low-level/issue-129-wishlist.md](../design/low-level/issue-129-wishlist.md).

## In stock on the page of a product (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-03 (#121).**

- **Shoppers see only "In stock" and "Out of stock".** No "Only 2 left": it would have to be true at the moment somebody reads it, and the law calls false urgency a dark pattern. So there is no limit below which such a message appears. Also possible: a low-stock message from live stock, which the owner can still ask for.
- **Only on the page of a product,** not on cards in lists. A card would need the stock of every product of a list. Also possible: cards later, from one call for a whole list.
- **A version that is out of stock stays a choice,** and its chip says "Out of stock". There is no cart yet (#125), so there is no button to replace.
- **When the stock cannot be read, the page says "We could not check the stock just now. Open the page again in a moment to see it.",** and never "In stock". The price and the rest of the page stay.
- **The address for everybody, `GET /api/v1/availability`, says in stock or not, never a number,** for up to 100 versions in one query.
- **The page asks for the stock anew for every visit and keeps it nowhere,** with the visitor's address so the rate limit covers it, and without a cookie. Also possible: keep it under a tag of its own that inventory reports when a version goes in or out of stock. That needs inventory to tell the website, which Rule 7 does not allow with catalog's way, and every later writer of stock to remember it.

Design: [../design/low-level/issue-121-product-availability.md](../design/low-level/issue-121-product-availability.md).

## Low stock (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-02 (#120).**

- **One limit for the whole shop, 3 at the start,** which an admin changes on the page, with an entry in the audit log. Also possible: a limit for each version or each category, which can come later beside it.
- **Low is measured on what can still be sold,** the units in the shop without those held for orders, because held units are already promised. A version at the limit is low, one unit above it is not.
- **What is out of stock stands in the same list, first,** with the word "Out of stock". A version that was never received is out of stock.
- **Nobody is told at launch.** The page is enough. `StockLow` is published once per crossing and a line goes into the log, so an email or the dashboard can listen later.
- **Only versions on sale are listed.** Drafts, products not sold any more and versions that are switched off are left out, because nobody can buy them.
- **A change of the limit publishes no event.** The list changes at once, but no movement made a version run low.
- **The website's server joins catalog and inventory, and looks at no more than 5,000 versions.** Neither service may ask the other (Rule 7), so the page asks catalog for the versions on sale and inventory for their numbers, 100 at a time, and says so when it stopped. This breaks the rule that a page's number of calls does not grow with the catalog, as the sitemap does. Also possible: inventory keeps a copy of which versions are on sale, from events of catalog, which needs the owner to change Rule 7.

Design: [../design/low-level/issue-120-low-stock-view.md](../design/low-level/issue-120-low-stock-view.md).

## Stock (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E10-01 (#119).**

- **An admin never types a stock number.** They receive units, or adjust with a cause, and each change stays in a history that nobody can change. Also possible: a field for the number, which is what let the first version sell phones it did not have.
- **A receipt holds the quantity and a note of up to 500 letters,** where a supplier or a bill number can stand. The database adds who and when. There is no cost price.
- **An adjustment names one of four causes: damaged, lost, counting correction, other.** Damage and loss only take units away, and "other" needs a note.
- **Taking units away always asks first,** and names the product, the version, the number and what is left.
- **No serial numbers or IMEI numbers.** Stock is a count for each version. The owner can still ask for them.
- **One version at a time.** A form for a whole delivery can come later.
- **A change that is sent twice counts once,** because each form sends an idempotency key, a random id for one change.
- **The database applies each change to the stock number itself,** in a trigger, and the shop's database login may not change a number. So a number always equals the sum of its history, whatever a later piece of code does.
- **The history names an admin by their name, or else their email address,** also after they stopped being an admin. The website asks identity for the names of a whole page at once.

Design: [../design/low-level/issue-119-stock-receipts-adjustments.md](../design/low-level/issue-119-stock-receipts-adjustments.md).

## Accounts in admin (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E16-05 (#164).**
Where a question changed who can be an admin, or how much personal data an admin sees, the narrower option was taken.

- **An admin sees the email address, the name, shopper or admin, active or disabled, and when they joined.** The page of one account adds whether they sign in with a password, with Google or both, and for an admin whether the app for codes is set up. Also possible: the phone numbers and addresses, which show more personal data for no task that needs it. The number of orders can join with the orders in admin.
- **An admin finds an account by a part of its email address or name,** in any letters, 50 a page, the newest first, with filters for the kind and the state. There is no phone number to search, because an account has none of its own.
- **An admin can disable and enable a shopper's account.** Disabling signs them out everywhere at once, and they cannot sign in until it is enabled. It asks first and names the address. Enabling asks nothing and signs nobody in.
- **The shopper is not told by email,** and sign-in says the same as for a wrong password. Also possible: an email, or a sentence of its own at sign-in, which would tell whoever tries the address that it exists.
- **The page changes nothing of an admin's account:** it does not make an admin, remove one, disable one, or remove an admin's lost app. One stolen admin session could otherwise shut every other admin out, or let a stranger in. Also possible: another admin does all of it on the page, as the entries of #97 and #98 had planned for later.
- **`remove-admin <address>`, a command on the server, takes the right away again.** The account becomes a shopper's, is signed out everywhere, and its app is forgotten. Before it, no way existed to take the right back.
- **Each change writes an entry in the audit log, and a change to what it is already writes nothing.** Looking at an account writes no entry, as everywhere in the admin area.
- **Two admins who change one account at once get one entry,** without a version number, because both ask for the same end state.

Design: [../design/low-level/issue-164-admin-users-list.md](../design/low-level/issue-164-admin-users-list.md).

## The history of changes (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E16-06 (#165).**
Where a question changed how much personal data an admin sees, the narrower option was taken.

- **Every admin may read the audit log, and nobody can change it,** on the page or anywhere else. There is one kind of admin, and the page shows no personal data that an admin cannot see already. Also possible: only the owner, which needs a second kind of admin first (E20-11).
- **The filters are what happened, who, one thing, and a range of days in India time.** "One thing" comes from a link on an entry or on the page of an account. Also possible: a filter for one value, such as every change of a price, which can come later beside them.
- **The newest first, 50 a page, and each page goes on from the last entry of the one before,** so an entry that arrives meanwhile never shows one twice or pushes one onto the next page.
- **Admins are named, and a shopper is "A shopper"** with a link to the page of their account. Also possible: the shopper's name or address in each entry, which shows personal data where no task needs it.
- **No internet address and no download.** The log keeps no address (#104), and a download would be one more door to the same data.
- **Entries are kept as long as the invoices,** as decided with #104. Nothing deletes one today.

Design: [../design/low-level/issue-165-audit-log-viewer.md](../design/low-level/issue-165-audit-log-viewer.md).

## The GST engine (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E12-01 (#130), until the owner and a chartered accountant confirm.**
These are questions of money and the law, so they were asked on #130 on 2026-12-21, each with this recommendation.
The engine follows the recommendations until the owner and a chartered accountant (a registered tax accountant) answer there.
Nothing is sold with it before launch, and a different answer changes a few lines and their tests.
Where the docs said nothing, the narrower option was taken.

- **Every price includes GST.**
  The tax is worked out from inside the price, never added on top, so the shopper pays exactly the price shown.
  Also possible: prices without GST, with the tax added at checkout.
  The MRP printed on a box already includes all taxes, so shoppers would then compare two different kinds of number.
- **The taxable value is rounded to the nearest paisa, and exactly half a paisa goes up.**
  The tax is the price less the taxable value, so the two always add up to the paisa.
  Half a paisa cannot happen at 5%, 18% or 40%, only at 12% and 28%.
  Also possible: always round the taxable value down, which makes the tax up to 1 paisa larger on a line.
- **Inside Uttar Pradesh, an odd paisa of tax goes to CGST.**
  Also possible: to SGST.
- **The tax is worked out on each whole line,** never on one unit and multiplied, and an order's sums are only sums of its lines.
- **A coupon's discount is split across the lines before tax,** in proportion to their amounts, rounded down, and the paise left over go one each to the largest remainders, the first line first between equals.
  A discount larger than the lines is cut to them.
  Also possible: split by the lines' taxable values, or the whole discount on one line.
- **The engine taxes any amount at any rate from 0% to 40%,** so the answer about GST on the delivery and cash on delivery fees (#132, #134) needs no change to it.
  Recommended on the ticket: taxed like the goods (a "composite supply"), split across the lines by their amounts, each part at its line's rate.
  Also possible: the highest rate of the order, or no fee at launch.
- **A change of rate between ordering and invoicing:** the order keeps the rate of the day it was placed, and the invoice prints the order's numbers.
  The chartered accountant says what to do with orders open on the day a rate changes, because the law's rule for a change of rate (section 14 of the CGST Act) can ask for the new rate.
- **No UTGST.**
  The shop is in Uttar Pradesh (owner decision, 2026-09-17).
  The engine refuses a shop in a union territory that charges UTGST, rather than print SGST there.
- **A number too large is refused, never wrapped round.**
  One line may be up to about ₹4.6 lakh crore, and an order with a discount always works up to ₹3 crore.
- **The engine is private to the order service,** in `order.internal`, because only order uses it, and the invoice prints what the order stored.

Design: [../design/low-level/issue-130-gst-tax-engine.md](../design/low-level/issue-130-gst-tax-engine.md).

## The checkout quote and the checkout page (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-02 (#131).**
The ticket asked the owner seven questions.
Cash on delivery was answered by the owner on 2026-12-21 ("Delivery areas and cash on delivery are set in admin"), and the other six are not very important in the sense of the owner's rule, so each took the recommended option.
The answers are also on #131.

- **Only a signed-in shopper checks out,** as the launch scope says, and a stranger gets 401 `unauthenticated`.
  Checkout without an account is #198, after launch.
- **The page shows, in this order: where it goes, how it is paid, what is ordered, and what it costs,** with the days of delivery beside the total.
  Also possible: steps on pages of their own, which hide the total until the end.
- **A new or corrected address during checkout goes through the address book's own form,** which then leads back to the checkout with that address chosen.
  Also possible: a second form inside the checkout, which would be one more place for the rules of an address.
- **Ways to pay: online, and cash on delivery only where the quote says that the area offers it.**
  A choice of cash stays in sight while it is chosen, also at an address without it, and the page says to pay online.
  Its limits, such as the largest order, stay with #134.
- **The days of delivery, never a date:** "Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.", in the words of the page of a product.
  Also possible: a date, which needs the shop's holidays and the time of day after which an order waits for the next day.
- **A line that is not on sale, out of stock, or short of stock stops the order** until the shopper changes the cart, and says why without saying how many units there are.
  Lines out of stock or short of stock keep their price in the sums, as in the cart; a line not on sale has none.
  Also possible: quote only what can be sent, which would charge for another order than the one in the cart.
- **The wording under the total is "Inclusive of GST: CGST ₹... and SGST ₹..."**, or "Inclusive of GST: IGST ₹..." for another state, the parts that the invoice prints.
  Also possible: "Inclusive of all taxes", which the cart says before an address is known.
- **The quote is always answered, also when the order cannot be placed,** with a list of `problems` in a fixed order, so the page can say why.
  Placing the order (#133) refuses unless the list is empty.
  Also possible: an error for each problem, which would show only the first.
- **The place of supply is the directory's state of the pincode,** and the address's own state only for a pincode that the directory does not know.
  When the two differ, the quote is taxed by the directory and says `STATE_DOES_NOT_FIT`; a pincode that the directory does not know says `UNKNOWN_PINCODE`.
  Both stop the order until the address is corrected.
- **Only an area that promises days takes orders.** An area not delivered to and one not decided yet both say `NOT_DELIVERED`.
- **The delivery fee has its line already, at zero,** and is taxed like the goods: split across the lines by their amounts, each share at its line's rate (the recommendation of #130's question 4).
  The rule of the fee is #132's, and the page shows "Free" for zero.
- **An address of another shopper and one that does not exist get the same 404 `delivery_address_not_found`,** a code of the order service's own, because identity already has `address_not_found`.
- **When inventory or catalog does not answer, the quote fails,** and the page offers to try again.
  Also possible: a quote without stock, which could let an order through that cannot be sent.
- **The choices stand in the address of the page** (`?address=<id>&pay=cash`), so a reload or the way back from the address form keeps them.
  An address that is not in the book gives way to the default one.
- **The browser reads the cart, then asks for the quote,** so the merge of a cart from before sign-in (#126) is in it, and the same cart twice leads to one quote.
  The server reads only the address book.
- **No button to place the order until #133,** which brings it with its idempotency key.
- **"Go to checkout" on the page of the cart and in the drawer, above "View cart".**
- **A lint rule refuses arithmetic on any name that ends in `Paise` or `paise`** in the website, but in `src/lib/format.ts`, so no screen can work out an amount.
- **The policies are linked from the checkout together with their pages (#170),** never before: a link to a page that does not exist would lead to "not found".

Design: [../design/low-level/issue-131-checkout-quote-and-page.md](../design/low-level/issue-131-checkout-quote-and-page.md).

## The delivery fee (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-03 (#132).**
Whether delivery costs anything at launch, whether one amount holds for all of India, and the amounts are money, so they were asked on #132 on 2026-12-22.
Nobody waits for the answers: admins type them into `/admin/delivery-fee`, and until then delivery stays free, as the checkout said before.
The other questions of the ticket took the recommended option.

- **One rule for all of India: a fee, and an order value from which delivery is free, which may be empty.**
  A new shop starts with a fee of zero and no such amount.
  Also possible: a fee for each delivery area, which would be one more column of each area of #327; or a fee by weight, which needs the weight of every version.
- **Admins change the rule in admin,** with a version and an entry in the history for each change, and a question before a change is saved, as for a new price of a product on sale.
  Also possible: an amount in the code, which only a release could change.
- **An order of exactly the amount is delivered free** ("on orders of ₹500 or more"), and one paisa less pays the fee.
  Also possible: free only above the amount.
- **The amount is compared with what the shopper pays for the goods:** GST included, after any discount of a coupon (#162), without the fee.
  Lines out of stock or short of stock count, as they count in the total.
  Also possible: before the discount, which would let a coupon take an order below the amount and still deliver it free.
- **Nothing on sale, nothing to deliver, no fee.**
- **A change counts from the next quote.** Nothing keeps the old rule, and one query reads the fee and the amount together.
  Placing an order (#133) works out a fresh quote and answers 409 `price_changed` when its total differs from the one the shopper saw, as the order service promises.
- **The checkout says "Free delivery on orders of ₹500 or more."** under the delivery line, when the rule charges a fee and has such an amount.
  The cart keeps "Delivery is worked out at checkout.".
  Also possible: the rule in the cart too, which would be a second place that shows it.
- **Limits: a fee of at most ₹10,000, and an amount from ₹0.01 to ₹10 lakh,** in the API and in the database, against a mistake of typing.
- **The fee is taxed like the goods,** as "The GST engine (2026-12-21)" says, until the chartered accountant answers #130's question 4.
  A fee for cash on delivery is #134's.

Design: [../design/low-level/issue-132-delivery-fee-rules.md](../design/low-level/issue-132-delivery-fee-rules.md).

## Placing an order (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-04 (#133).**
How long an unpaid online order holds its stock, and whether a changed price asks the shopper again, were asked on #133 on 2026-12-22, because the first holds units from other shoppers and the second touches consumer law.
Nobody waits for the answers: the recommended option of each is built.
The other questions of the ticket took the recommended option.

- **An online order holds its stock for 30 minutes,** and the sweeper gives it back 15 minutes after that (#124).
  Also possible: 15 minutes, which can cancel a slow payer, or 60, which blocks the last units for an hour.
- **A changed price asks the shopper again.**
  The order is refused with 409 `price_changed`, the page asks for a fresh quote, names the old and the new total, and the shopper presses once more.
  Also possible: ask only when the total went up.
- **`price_changed` carries no quote.**
  The documents had planned the fresh quote inside the error; the page asks for one, as after every choice, so every error keeps one shape.
- **Order numbers are `PK`, the year and month in India's time, a dash and a running number of at least five digits,** such as `PK2612-00042`.
  **Revised 2026-12-23:** the two letters come from the shop's name. See "One setting for the shop's name and one for its address" above.
  The running number never starts again, so it alone keeps numbers apart, and it may skip a number.
  It is not an invoice number, which the invoice service gives without gaps for each financial year (#155).
  Also possible: a number that starts again each month, which needs a counter row that every order waits for.
- **A past order shows the picture that it was bought with,** also after the product changes it or is archived.
  The line keeps the addresses of the picture's files, which are never changed or deleted.
- **Ordered lines leave the cart when the order is placed,** for both ways to pay.
  Also possible: for online payment only once it is paid, which leaves an unpaid order and its lines in two places.
- **The most of one version in an order is the cart's 10, and 50 lines,** because an order is made from the cart.
- **Ten attempts to order in 15 minutes for one shopper;** the eleventh is 429 with `Retry-After`.
  A new key counts, and so does the same key after a refusal; a repeat of a run that is at work or placed does not.
  The attempt is claimed before the quote, so the two requests of a double click meet at one row and count once.
- **One attempt, one order.** The page makes one `Idempotency-Key` for each address, way to pay and total, and the shop keeps one row for each shopper and key.
  A repeat answers with the order; the same key with another body is 400 `order_key_reused`; a refusal keeps no order, and the same key may try again.
- **A second request of an attempt that is still at work waits up to 10 seconds,** then answers with its order, or with 409 `order_being_placed`.
  A run that has not ended after one minute counts as dead, and the next request takes it over with the same reservation.
- **A cash order's reservation is committed by the order service's own listener of `OrderPlaced`,** right after the save, so a confirmed order keeps its stock.
  The ticket had left it to #134, which keeps the limits of cash on delivery.
- **Placing an order writes no entry into the history of admin changes.** The order's own status history says who placed it; #146 decides the audit of later moves.

Design: [../design/low-level/issue-133-order-placement.md](../design/low-level/issue-133-order-placement.md).

## Coupons (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E16-03 (#162).**
The ticket's eight questions were settled with the narrower option where the risks differ, and the answers are written on #162.
How a discount stands on the GST invoice waits for the owner's chartered accountant (#159).
The amounts, codes and days of every coupon are the owner's: admins type them in `/admin/coupons`, and a new shop has none.

- **Two kinds at launch: a share of the goods (1% to 90%, with an optional most off one order) and an amount off the goods (₹1 to ₹1 lakh).**
  Also possible: free delivery, buy one get one, or a coupon for one category or brand, each a kind of its own later.
- **One coupon for each order.** The order's id is the key of its use.
  Also possible: several, which needs an order of applying them.
- **A coupon takes off the goods only, never the delivery fee.**
  Also possible: a discount of the fee too, which would be a free-delivery kind.
- **A cancelled order gives its use back; an order sent back by the courier, or returned, keeps it.**
  A cancellation is before the goods left, so nothing was sold; a return was a sale.
  Also possible: never give a use back, which punishes a shopper for a cancellation that the shop may have made.
- **No coupon for chosen shoppers or for a first order only.** The limit for each shopper (1 to 100) is the only rule of shoppers.
  Also possible: a list of shoppers for each coupon, with a way to tell them.
- **The checkout says exactly why a code does not work:** not found, paused, not started, ended, used up, used up by this shopper, or below its smallest order, which it names.
  A code that does not work stops the order until the shopper removes it, so nobody pays a total without the discount that they asked for.
  Also possible: one sentence for every refusal, which hides from guessers whether a code exists; the limit below makes guessing slow instead.
- **The admin form asks first before a coupon of half the goods or more, or of ₹5,000 or more.**
  Also possible: ask before every coupon, which trains admins to press "Yes" without reading.
- **A code has 3 to 20 letters and digits, kept in capitals.** A code typed in small letters or with spaces is the same code, and a code never changes.
- **The goods always keep ₹1 to pay,** because Razorpay takes no payment below ₹1.
  Also possible: a total of zero, which would need an order without a payment.
- **The smallest order is compared with the goods, GST included and before the discount.**
  The delivery fee compares the goods after it (#132), so a coupon can bring back the fee.
- **The days are days in India:** a coupon starts at midnight in India of its first day and ends at midnight after its last.
- **A quote with a code counts toward a limit of 60 in 15 minutes for each account,** so that nobody guesses codes by trying them.
  A quote without a code does not count.
- **A use is held for 30 minutes while its order is placed,** as long as the stock of an online order (#133), and the sweeper gives back a use that is still held after that.
  A placement that stops after the use was taken gives it back at once, also when promotion's answer was lost.
- **Limits hold in the database:** the counter of uses changes only through triggers, a CHECK keeps it within the total, and a trigger refuses a shopper's use past their limit.
  The code takes a row lock on the coupon first, so that 50 shoppers at once never take more than the limit.
- **A coupon is paused, never deleted,** so that every order keeps the code that it was sold with.
- **A coupon's terms change from the next checkout.** Orders already placed keep their discount, and a quote older than the change is refused with `price_changed`.
- **The pages for errors say the general sentence, and bring none of the sentences of `explain.ts`.**
  Together with cash on delivery (#134), the coupon's sentences took `/checkout` and `/register` over the limit of 180 KB of scripts, by less than 1 KB.
  The bundler, Turbopack, copied the sentences into the chunk of each page for errors as well as into the page's own, so each page of the shop loaded them three times.
  In the browser Next.js hides what broke on the server, so those pages could only ever say the general sentence; now each page of the shop loads about 7 KB less.
  Also possible: raise the limit, which needs the owner; or shorten the sentences, which would only last until the next ticket.

Design: [../design/low-level/issue-162-coupons.md](../design/low-level/issue-162-coupons.md).

## The states of an order (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E14-01 (#146).**
Which orders may be cancelled, and by whom, was asked on #146 on 2026-12-22, because it touches refunds and the law of returns.
Nobody waits for the answer: the recommended option is built.
The other questions of the ticket took the recommended option of [order-lifecycle.md](../design/high-level/order-lifecycle.md).

- **The moves are those of the lifecycle document,** eleven of them.
  The shopper may cancel until the order is packed, an admin until it is shipped, and nobody after: then the way back is a return, or the courier bringing the parcel back (RTO).
  Also possible: admins may not cancel a packed order, or shoppers may cancel until shipping.
- **There are no undo moves.** A packed order is shipped or cancelled, never "unpacked".
  Also possible: undo moves for admins, which make the history and every email after them harder to trust.
- **A note is needed when an admin cancels an order or declines a return,** because the shopper is told the reason; it is optional for every other move, and at most 500 characters.
  The note stays in the order's history and out of the audit log, because a person typed it.
- **Admins mark orders delivered at launch.** Updates from couriers can join that move later, as moves by the shop.
- **Every move writes an audit entry,** also the shopper's and the shop's, with the order's number as its subject.
  #133 had left the audit of later moves to this ticket.
- **A lost race has its own answer,** 409 `order_status_changed`, apart from 409 `illegal_transition` for a move that the table never allows.
- **The database keeps a copy of the table** (`orders.status_moves`) and applies each move from a new row of the history itself, as inventory does with stock (#119).
  `pk_app` can no longer change an order's status directly.
- **A new order starts as placing makes it,** waiting for its payment or confirmed for cash, with the first row of its history in the same transaction, so that saving an order is no way around the table.
- **A refused move leaves the transaction of the action around it able to commit,** so an action may catch the refusal and do something else in the same transaction.
- **The shopper's copy of their data shows each order's history,** with the notes, because a note is data about their order.

Design: [../design/low-level/issue-146-order-state-machine.md](../design/low-level/issue-146-order-state-machine.md).

## The page after Place order, and the order emails (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-06 (#135).**
None of the six questions of the ticket changes what the shop promises, or touches money or the law, so each took the recommended option.

- **After "Place order" the shopper lands on `/orders/<number>/confirmation`,** which shows only their own order: another shopper's number and a number that does not exist both give the page "not found".
  The checkout opens it anew, so the back button does not lead to the emptied checkout.
- **A cash order gets the email "Your order PK2612-00042 is placed" when it is placed.
  An online order gets nothing while it waits for its payment, and "We have your payment for order PK2612-00042" once it is paid.**
  Also possible: an email at placement for both, and a second one after the payment.
- **The email holds the number, how to pay in cash, the promised days, each line with its price, the sums with the GST, the address and a button "See your order".**
  No photos and no greeting by name, as for every email ("What our emails look like and say").
- **While a payment is checked, the page says "Your order waits for its payment"** and that an email follows.
  E13 may change it, when the payment window exists.
- **Days, never a date,** as the checkout promised them and the order keeps them.
- **No support contacts yet.**
  The owner decided that shoppers see a support email and phone (2026-09-17, "Business details for the site, invoices and legal pages"); their values come into the shop with #171 and E17.
- **The email links to the order's page,** which asks for the sign-in.
  Today that is the confirmation page; #136 may lead it to the order's own page.
  Superseded on this point, 2026-12-22: the email leads to the order's own page ("The history of orders and the page of one order").
- **A cancelled order is not thanked for:** its page says that it is cancelled.
- **Amounts in emails are written as on the website,** `₹29,999` and `₹1,29,999.50`, in place of always two places of paise as #103 had suggested.
- **`GET /api/v1/orders/{number}` is built now,** as #136 will need it.

Design: [../design/low-level/issue-135-order-confirmation.md](../design/low-level/issue-135-order-confirmation.md).

## The dashboard for admins (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E16-04 (#163).**
None of the five questions of the ticket moves money, touches the law or the owner's accounts, or changes what the shop is, so each took the recommended option.
Where a number could mislead, the narrower and plainer option was taken.

- **The dashboard at `/admin` shows four tiles:** what waits to be packed with the cash to collect for it; the orders placed today; those placed in the last seven days; and the versions that run low.
  Also possible: the number of accounts and of products, as the first version had, which nobody needs to run a day.
- **What waits to be packed is every confirmed order, whatever its day,** because one left over from last week is the most urgent.
  Its cash line counts the confirmed orders to be paid in cash, and the sum of their totals.
- **No number is called revenue.**
  Each period shows the value of the orders placed, what their shoppers pay with GST and delivery, and the same orders by the status that each has now, each status in its own row with its value.
  So an unpaid or cancelled order is never hidden inside a total.
  Also possible: the value of orders paid, or of orders delivered, which need the payments (#139) and the deliveries (#150) that are not built; or a total without the cancelled orders, which hides them.
  What the accounts call revenue is the chartered accountant's question, asked on #163.
- **The periods are today, and today with the six days before it, in India.**
  Also possible: this month and this financial year, which belong to the accountant's export (#158).
- **No charts, and no rate.**
  Also possible: a chart of orders per day, which a later ticket can add if the owner wants one.
- **Every number links to exactly the list that it counts,** and is counted with the list's own conditions.
- **Nothing that is not built gets a tile:** payments online, refunds, shipments, invoices, returns and reviews each add theirs with their tickets.
  The cash on its way in packed and shipped orders waits for #149 and #150.
- **The low-stock tile asks as `/admin/low-stock` asks,** so its calls grow with the versions on sale, as the owner's Rule 7 requires until inventory may know what is on sale.
  It stands in a part of the page of its own, so it never holds up the orders.

Design: [../design/low-level/issue-163-admin-dashboard.md](../design/low-level/issue-163-admin-dashboard.md).

## Orders in admin (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E14-02 (#147).**
None of the seven questions of the ticket touches money, the law or the owner's accounts, or changes what the shop is, so each took the recommended option.
Where a question decided how much personal data an admin sees, the narrower option was taken, as for the accounts (#164).

- **The list of all orders at `/admin/orders` names no person:** the number, the moment, the status, the payment, the first product, the items and the total, the newest first, 50 on a page.
  Also possible: the shopper's name and phone number in each row, as the first version had.
- **Its filters are the status, the way to pay, the payment status, a day from and a day until in India, a part of the order's number, and the orders of one account.**
  Also possible: a filter by state or pincode, which no daily task needs yet.
- **No search by a shopper's name, phone number or email address.**
  An admin finds the account first (#164), and its orders with "Orders of this account".
  Also possible: a search over the personal data of every order, which would put it into the addresses of the pages.
- **"Waiting to be packed" is one link,** to confirmed orders, the oldest first.
  Also possible: a page of its own with the same rows.
- **No export to a spreadsheet at launch,** as the ticket's scope says.
- **The page of one order shows the name, the phone number and the address straight away,** because whoever packs the parcel needs them.
  Also possible: a button that shows them first.
- **No private notes on an order in #147:** they would be new personal data with rules of their own.
  The note of each move of the history (#146) is shown.
- **The page of one order has no button yet;** packing, shipping, delivering and cancelling each add theirs (#149 to #153).

Design: [../design/low-level/issue-147-admin-order-list-and-detail.md](../design/low-level/issue-147-admin-order-list-and-detail.md).

## The history of orders and the page of one order (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-07 (#136).**
None of the six questions of the ticket touches money or the law, or changes what the shop is, so each took the recommended option.

- **A shopper's orders are listed at `/account/orders`, ten on a page, the newest first, without a filter or a search.**
  Also possible: 20 or 24 on a page like the catalog, and a filter by status.
- **The list shows every order, also an online order that was never paid and is cancelled.**
  Also possible: hiding cancelled orders, which would make an order disappear without a word.
- **Each status has a short word for its badge and one sentence for the order's page**, such as "Shipped" and "It is on its way to you. It comes in 2 to 4 days from the day of the order."
  `RTO` reads "Back with us": "The courier could not deliver it and brought it back to us."
- **The order's page, `/account/orders/<number>`, shows every step of the order's history with its day**, such as "Shipped on 24 December 2026".
  Also possible: only the current status and the day of the order.
- **The GST on the order's page is the one sentence of the checkout**, "Inclusive of GST: CGST ₹X and SGST ₹Y."; the taxable value and the rate of each line belong to the GST invoice (#156).
- **Re-order from a past order is not in #136.**
  The ticket left it out unless the owner adds it, and the parity checklist drops a line only by the owner's word, so the line stays open and #356 (E12-09) builds "Buy again", or the owner drops it.
- **The email of an order leads to the order's page,** no longer to the confirmation page, because it is read later, when the history matters more than the thanks.
  This supersedes the line "The email links to the order's page ... Today that is the confirmation page" of "The page after Place order, and the order emails (2026-12-22)".
- **The page shows no action yet,** because none is built; cancelling (#137), paying (E13), returns (#151), tracking (#149) and the invoice (#156) each add their part.

Design: [../design/low-level/issue-136-shopper-order-history.md](../design/low-level/issue-136-shopper-order-history.md).

## Buying again from a past order (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E12-09 (#356).**
None of these touches money, the law or the owner's accounts, or changes what the shop is, so each took the recommended option.

- **"Buy again" is wanted at launch,** because the parity checklist needs the first version's "Re-order from a past order", and only the owner may drop a line of it in writing.
  Also possible: leaving it out until the owner says.
- **It stands on the page of every order of the shopper, whatever its status,** and nowhere else: not on the list of orders, not in an email (the ticket's scope).
- **The lines still on sale go in at today's prices,** each in its old quantity, at most 10, and the cart remembers the order's price of one as the price seen, so its notice says when today's price differs (#127).
- **A line that the cart holds already keeps the larger of the two quantities, never their sum,** and the lower of the two prices seen, as the merge of a guest cart does (#126).
  So a double press, a press in a second tab, or two at once put each line in once, without an `Idempotency-Key`.
  Also possible: adding the quantities with a key for each press, which a second tab would add again.
- **A line goes in when at least one unit can be bought, in its old quantity,** and the page says when fewer are in stock, in words and never as a number.
  Also possible: lowering the quantity to the stock, which would tell how many units the shop has.
- **Lines go in in the order of the order until the cart holds 50 versions;** each line that cannot go in is named with its reason: no longer on sale, out of stock, or the cart is full.
  A line off sale or out of stock changes nothing in the cart, also when the cart holds it.
- **The shopper stays on the order's page,** which says how many lines are in the cart and names the others, with a link to the cart; the count in the header follows at once.

Design: [../design/low-level/issue-356-buy-again.md](../design/low-level/issue-356-buy-again.md).

## Cash on delivery at checkout (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E12-05 (#134).**
The highest order value paid in cash, the most open cash orders of one shopper and a fee for cash are money, so they were asked on #134 on 2026-12-22.
Nobody waits for the answers: the recommended values are built, and admins type others into `/admin/cash-on-delivery`.
Whether to offer cash at all, and where, the owner answered on 2026-12-21 ("Delivery areas and cash on delivery are set in admin").
The other questions of the ticket took the recommended option.

- **One rule for the whole shop: a highest total in cash, a most of open cash orders for each shopper, and a fee for cash.**
  A new shop starts with ₹50,000, 2 and no fee.
  Also possible: limits by area, or by product.
- **The open orders at most times the highest total stays below ₹2 lakh,** checked by the API and by the database, because India's income tax law forbids taking ₹2 lakh or more in cash for one transaction or from one person in a day (section 269ST of the Income-tax Act, 1961).
  So the highest total is at most ₹1,99,999.99, the most of open orders 1 to 10, and the fee at most ₹1,000.
- **The fee counts in the highest total,** because the courier collects it.
  An order of exactly the highest total may be paid in cash, one paisa more may not.
- **An open cash order is one whose parcel is on its way: `CONFIRMED`, `PACKED` or `SHIPPED`.**
  A delivered, cancelled, returned or refused one frees its place at once.
- **No check of the email address,** because every account has a confirmed one since #91.
- **No rule by product:** the highest total keeps expensive phones online.
  Also possible: a switch on each product, which admins would have to keep.
- **Nothing happens yet to a shopper whose cash parcels keep coming back.**
  The shop learns of a refused parcel only with E14-07, and the most of open orders already limits the harm.
- **The quote says why cash is not possible before the shopper chooses,** in place of the choice, where the area offers cash.
  Where the area does not, the choice is simply not there, as since #131.
- **The fee for cash is its own line of the quote and of the order,** taxed like the goods and the delivery fee, until the chartered accountant answers #130's question 4.
- **Placement refuses with 409 `cod_not_available`** whenever cash was chosen and a rule of cash does not hold, also without a quote first, and before `order_not_ready`.
  The page then asks for a fresh quote, which names the reason.
- **The most of open orders is counted by the database when the order is saved,** under a lock of the shopper, so orders placed at once never pass it.
  The highest total is compared in the quote, so a change of it counts from the next quote, like the delivery fee.

Design: [../design/low-level/issue-134-cash-on-delivery.md](../design/low-level/issue-134-cash-on-delivery.md).

## Payments that hang (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building E13-06 (#143).**
None of the ticket's five questions needs the owner: the job only reads Razorpay and writes what it says, and never moves money.
Each took the recommended option.

- **A payment counts as stuck from an hour after its attempt began,** at least 30 minutes after the order's stock hold. Before that the page's check, Razorpay's message and order's job settle it.
- **The job `payment_reconciliation` runs every 5 minutes.** It asks about a stuck attempt every 15 minutes, and about one with no money at Razorpay less often as it ages, from 15 minutes to 12 hours.
- **The alarm is #177's.** The job logs `payments_stuck` with a `count` at every run while anything is stuck, and `payment_given_up` at `ERROR`.
- **Refunds that Razorpay never confirms are #145's,** because no refund exists before it.
- **The family's steps are the runbook's section "Payments stuck",** which says never to capture by hand.

Settled while building it:

- **A stuck payment is never given up while Razorpay can still capture it by itself,** which is up to 3 days after the payment was created. The job waits one day more, so 4 days, and until then the order waits.
- **The shop never captures and never refunds a stuck payment by itself.** Both move money, and a capture whose stock went back is #144's.
- **The job also watches attempts whose orders no longer wait,** until their watch ends, so that a late capture is found when Razorpay's message about it is lost.
- **Giving up is a mark in the job's own table, `payment.attempt_checks`, which `moneyOf` reads.** It is not a new status of the attempt, so a capture after it is still written, and a capture always wins.
- **Order's job looks at an order that has waited more than an hour every 15 minutes,** not every 30 seconds.
- **The shop relies on Razorpay's automatic capture, the default.** With manual capture every payment would hang until Razorpay gives it back. E18-08 and E19-02 keep it on, with its time at 3 days.

Design: [../design/low-level/issue-143-payment-reconciliation.md](../design/low-level/issue-143-payment-reconciliation.md).

## Payments that run out (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building E13-05 (#142).**
The ticket's five questions follow from what is decided already about the stock hold, the time to pay and when an order counts as paid, so each took the recommended option.

- **An unpaid online order is cancelled after its stock hold of 30 minutes, and never before.** Razorpay's window closes at 25 minutes, so a payment that began in it has 5 more minutes to reach the shop. Also possible: cancelling at 25 minutes, which frees stock sooner but cancels more orders whose payment is still on its way.
- **The job `payment_expiry` runs every minute.** Also possible: every 5 minutes, which holds unpaid stock up to 5 minutes longer for very little saved.
- **When Razorpay cannot be reached, the order is left for the next run,** with the log line `payment_expiry_unchecked` for the alarm of #177. No email to the owner from the job itself.
- **The shopper is emailed only when they had started paying,** that is when the order has an attempt. The email names the order, says that it is cancelled because its payment did not arrive in time, and that money which left the shopper's account goes back to them. The review of #174 reads it before launch.
- **A cancelled order stays in the shopper's history as "Cancelled".**

Settled while building it:

- **The job never cancels while Razorpay has a payment of exactly the order's total that is captured, authorized or still at work.** A captured one confirms the order; the others make it wait, and #143 resolves payments that stay so.
- **An order whose money was taken after the sweeper gave its stock back is never cancelled.** It waits with its money in, the line `captured_payment_without_order` names it, and #144 reserves again or refunds.
- **A payment that is not what was asked does not keep an order from being cancelled,** because it does not pay the order (#139), and a person sees it on the order's page in admin.
- **A cancelled unpaid order's payment status is `FAILED`,** as `order-lifecycle.md` has it.
- **Order does not listen to `ReservationExpired`,** which #124 proposed: an order whose reservation the sweeper gave back is due already, and the job treats it as one without stock.
- **The job claims each order with a lease of 5 minutes in a table of its own,** `orders.payment_expiry_checks`, because Razorpay is asked with no transaction open and `pk_app` may change nothing of an order but its status.

Design: [../design/low-level/issue-142-payment-expiry-job.md](../design/low-level/issue-142-payment-expiry-job.md).

## Trying again to pay (2026-12-24)

**Status: Delegated choice, 2026-12-24, while building E13-04 (#141).**
None of the ticket's five questions touches money, the law or the owner's accounts, so each took the recommended option.

- **A shopper may try again as often as the 10 attempts of #138 allow, while the time to pay lasts.** Each "Pay now" is one visit of the pay page and one new attempt; earlier attempts stay as they were.
- **Trying again does not lengthen the stock hold or the time to pay.** Both are counted from the moment the order was placed (#133, #138).
- **"Pay now" stands on the order's page and on the confirmation page,** only when the order's answer says `payNow` `YES`. Not in an email, and not in the list of orders.
- **No reminder email for an unpaid order at launch.** It would come while the hold still lasts and urge the shopper, which the review of #174 looks at before launch.
- **When the time to pay is over, the order's pages say so:** "The time to pay for this order is over. Unless a payment reached us in time, we cancel the order, and nothing is charged."

Settled while building it:

- **Reopening a closed window on the pay page keeps its attempt,** as #138 built it: the Razorpay order is still payable, and a new one would only use up one of the 10.
- **The order's answer asks payment whether a payment is being checked,** so that a shopper whose money is with Razorpay reads "Please do not pay again" on the order's page, and not "Pay now". One query, only for an order that waits for an online payment.

Design: [../design/low-level/issue-141-retry-payment.md](../design/low-level/issue-141-retry-payment.md).

## Razorpay's messages (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E13-03 (#140).**
Two of the ticket's four questions touch neither money, the law nor the owner's accounts, so each took the recommended option.
The other two were asked on #140 on 2026-12-23: how long the raw messages are kept, because they hold the shopper's personal data, and setting up the webhook in Razorpay's dashboard, which is the owner's account.
The recommended option of each is built meanwhile, and nobody waits.

- **A message with a signature that does not fit writes the log line `webhook_signature_failed`, which the alarm of #177 counts and sends to the owner.** The shop sends no email of its own.
  Many such lines mean a wrong secret, which stops every confirmation by message, or somebody forging messages.
- **The shop acts on `payment.authorized`, `payment.captured`, `payment.failed` and `order.paid`, and keeps `refund.processed` for #145.** Any other event is kept, answered with 200, and changes nothing.
  A failed payment does not end its attempt, because the shopper may try another card in the same window.

Settled while building it:

- **The shop asks Razorpay for the payment that a message names, and does not take the message's word for it,** as the page's report in #139. One truth for both ways in, messages that come out of order, and a leaked webhook secret that alone confirms nothing.
- **It asks after the answer, never before:** the message is kept and answered within milliseconds, and a listener asks Razorpay, tried again by `EventRetry` when Razorpay does not answer. Razorpay switches off a webhook that does not answer within 5 seconds for 24 hours.
- **A message is kept once under Razorpay's event id and once under the hash of its bytes,** because the header with the id is not signed.
- **A message whose signature does not fit is not kept at all,** so that a stranger cannot fill the table.
- **A signed message that the shop cannot read is kept and answered with 200,** with an error line. With 400, Razorpay would end up switching off every message, also the good ones.
- **The webhook secret has at least 16 characters, and is not the key secret,** so that one leak does not open both.
- **Asked on #140, and built meanwhile: messages are kept for 90 days, then deleted,** the time that the owner chose for logs on 2026-12-22. What matters for longer stays on the attempt.

Design: [../design/low-level/issue-140-razorpay-webhooks.md](../design/low-level/issue-140-razorpay-webhooks.md).

## Checking a payment (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E13-02 (#139).**
Whether Razorpay captures by itself as soon as the shopper pays decides when money counts as taken, so it was asked on #139 on 2026-12-23.
The recommended option is built meanwhile, and nobody waits: Razorpay captures by itself, which is the default of an account, and only a `captured` payment counts as paid.
The other three questions of the ticket took the recommended option.

- **When Razorpay took another amount than the order costs, the order in admin shows a warning with both amounts, and an error line in the log can raise an alarm.** The order is never confirmed.
  Also possible: an email to the owner as well. It can join later, and Razorpay fixes the amount of its order, so this should never happen.
- **While a payment is checked, the shopper reads "Checking your payment".** The page asks up to four times by itself within about 15 seconds. Then it says that the check goes on and not to pay again, with "Check again" and "See your order".
- **When the signature does not fit, the shopper is not offered to pay again straight away,** because that does not prove that no money left the account.
  Also possible: "Pay again" at once, which could take the money twice.

Settled while building it:

- **No new payment starts while one of the order is authorized, captured or does not match** (409 `payment_being_checked`), so nobody pays twice after a check that got no answer.
- **The check needs no `Idempotency-Key`,** unlike the other changes of a payment: the payment's own id makes a repeat harmless, and the answer to a repeat must be able to change from "waiting" to "paid".
- **The stock is kept before the order is confirmed,** so an order is never confirmed for units that went back on the shelf.
- **A captured payment whose order cannot be confirmed stays recorded, and the order stays as it is,** with an error line, until #144 brings the refund.

Design: [../design/low-level/issue-139-verify-payment.md](../design/low-level/issue-139-verify-payment.md).

## Creating a payment (2026-12-23)

**Status: Delegated choice, 2026-12-23, while building E13-01 (#138).**
Three of the four questions of the ticket touch neither money nor the law, so each took the recommended option.
The fourth, whether Razorpay's window fills in the shopper's name, email and phone, shares personal data with Razorpay, so it was asked on #138 on 2026-12-23; the window fills in nothing until the owner answers, and nobody waits for it.

- **Razorpay's window shows the shop's name from its one setting, `SHOP_NAME` of #352, and "Order PK2612-00042" as its description, with no logo.**
  The logo comes once #354 gives one.
  **Revised 2026-12-25:** the window shows the logo since #378. See "The logo in Razorpay's window" above.
  Also possible: a description of the goods, which would tell Razorpay what the shopper bought.
- **When Razorpay cannot be reached, the shopper reads "We could not reach our payment partner just now. Your order is saved, and nothing was charged." with "Try again".**
  The order and its stock hold stay as they were, and "Try again" starts a new attempt.
- **Razorpay's window closes itself 25 minutes after the order was placed, 5 minutes before its stock hold of 30 minutes ends,** and no payment starts with less than 2 minutes left.
  So nobody pays for stock that the order may lose.
  Also possible: the window open until the hold ends, when a payment could arrive for stock already given back.
- **The window opens on a page of its own, `/orders/<number>/pay`,** which is the only page with Razorpay's script.
  This supersedes "only on /checkout" of the skill `polluxkart-frontend`: after "Place order" the cart is empty, so a shopper who closed the window on `/checkout` would have nowhere to pay, and the order's pages (#136, #141) can lead to this page.
- **An order has at most 10 attempts to pay.**
  It keeps anybody from making the shop ask Razorpay without end; how often a shopper may try again is asked by #141, which may change it.
- **Opening the window again after it was closed uses the same attempt,** with no request to the API; a new attempt belongs to "Try again" after a failure, and to #141.
- **Creating Razorpay's order is never sent twice by itself,** because Razorpay documents no idempotency key for it: an attempt that got no answer is closed, and the next one creates a new Razorpay order.
  An unpaid Razorpay order costs nothing, and nobody can pay one whose id the shop never learned.

Design: [../design/low-level/issue-138-create-razorpay-payment.md](../design/low-level/issue-138-create-razorpay-payment.md).

## The stand-in for Razorpay (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E05-02 (#78).**
Which ways to pay the shop offers at launch was asked on #78 on 2026-12-21, because it is a choice of what the shop is.
Recommended there: UPI, cards and net banking, with wallets off.
The answer is a setting in the owner's Razorpay account, so the stand-in plays all four and changes with no answer.

- **The stand-in is a small program for Node in `infra/razorpay-stand-in/`, with nothing to install, on the image `node:26-slim` that the website is built on.**
  It adds no image to Docker's disk, which was nearly full.
  The local shop, the API's tests (with Testcontainers) and the browser tests use the same files.
  Also possible: a stand-in in Java inside the API's tests, which the browser could not use, or WireMock, which is one more image of about 400 MB.
- **It imitates every failure that Razorpay's docs name, and more:** a declined payment for four reasons, a UPI payment left waiting, a capture after a failure, a payment for another amount or currency, a forged signature, a refund that waits or fails, one message ten times or out of order, server errors, slow answers and lost connections.
  Also possible: only the ones the docs name. More costs nothing, and each test picks its own.
- **Its webhooks go by themselves in the local shop, and are held in the API's tests,** where a test sends each one to the shop under test as often and in the order it wants.
  It tries an unanswered one again for half a minute, where Razorpay tries for 24 hours.
- **Its keys are made up, public and plainly a test's** (`rzp_test_StandInOnly000`), so a live configuration refuses them, and it refuses to start with a key id that is not a test one.
- **Browsers get its script and window over HTTPS, through Caddy on port 8444,** as they get Razorpay's, because Safari's engine loads no plain-HTTP script into an HTTPS page.
- **Only rupees, at least ₹1, JSON only,** as the shop's own account will be.
- **The descriptions of its errors are its own words,** because Razorpay's are not all documented, so code reads codes and reasons, never descriptions.
- **Refunds use Razorpay's documented `X-Refund-Idempotency` header,** which the skill `polluxkart-third-party-integration` had left to be confirmed.

Design: [../design/low-level/issue-78-razorpay-stub.md](../design/low-level/issue-78-razorpay-stub.md).

## Couriers and their tracking links (2026-12-21)

**Status: Delegated choice, 2026-12-21, while building E14-03 (#148).**
Which couriers the shop uses at launch, and each one's tracking page, was asked on #148 on 2026-12-21.
Nobody waits for the answer: admins enter the couriers on `/admin/couriers` before launch.
The first four choices below were named in that comment.

- **A courier is never deleted, only hidden.** A hidden courier is not offered for new parcels, keeps the tracking links of parcels that it carried, and can be offered again. The shop's database login may not delete a courier at all.
  Also possible: deleting a courier that carried nothing. One rule is easier to trust than two.
- **Shoppers see the courier's name as well as the link,** on the order page and in the "your order has shipped" email (#149).
- **A courier without a tracking page is allowed.** Shoppers then see its name and the tracking number, without a link.
  This is also how a courier is entered whose tracking page has no place for the number in its address, where a shopper types the number into a box.
- **A tracking page must begin with `https://`,** so a typing mistake cannot send shoppers to an unsafe page. It also holds `{number}` exactly once, after the name of the website, and nothing else in curly brackets.
- **Admins can try a tracking number on a courier's page,** and see the link that a shopper would get before the first parcel. It changes nothing and writes nothing.

Design: [../design/low-level/issue-148-couriers-and-tracking-links.md](../design/low-level/issue-148-couriers-and-tracking-links.md).

## A shopper's copy of their data (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E16-07 (#166).**
Whether the copy may leave out the server's technical logs is a question of the law, and was asked on #166 on 2026-12-22.
Nobody waits for the answer: option 1, leaving them out with the reason in the file, is built until it comes, and the design says what option 2 adds.
The other choices below were named in that comment.

- **One JSON file, with names in plain words,** that opens in any text editor and that another program can read.
  Also possible: a folder of CSV files, which a spreadsheet opens but which cannot hold an address inside an order; or a PDF, which no program can read back.
- **The file is made when the shopper asks, and downloads straight away from the account page.** It is never stored, so there is nothing to find, to expire or to delete later.
  Also possible: an emailed link to a stored file, which needs a bucket, an expiry and a job that deletes it.
- **Each request is written down in `identity.data_requests`,** as the shop's proof that it answered, with the kind `EXPORT`. #167 adds the kind `DELETE`.
- **No second password before the download, but an email each time** ("You downloaded a copy of your data"). Whoever holds a stolen session could also change the password, so a second password would protect little, and the email tells the shopper at once.
  Also possible: asking for the password again, which a shopper who signs in with Google does not have.
- **At most five copies a day for each account, a day in India,** counted in the table so that a restart forgets nothing. A copy that failed through the shop's fault does not count.
  Also possible: a limit in memory, as for the marketing choice, which a restart would forget.
- **Never in the file: secrets, and other people's data.** No hash of a password, of a sign-in or of a link, no key of an app for codes. Another person who changed the account is "an admin", without their name, email address or number. The file lists what it leaves out, and why.
- **The file names the companies that handle the data:** AWS in Mumbai always, and Google only for an account that signs in with Google. Razorpay and the couriers join the list with the tickets that send them data.
- **`app` puts the file together,** because `identity` may not call `cart` (Rule 7). Each service gives its own part through its interface, and `app` adds no rule about what a part holds: it names the parts and writes the fixed sentences.
  Also possible: a new service for personal data, which would depend on almost every other one.

Design: [../design/low-level/issue-166-account-data-export.md](../design/low-level/issue-166-account-data-export.md).

## Consents and the marketing preference (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E16-09 (#168).**
Whether a sentence above the button is enough to agree to the terms and the privacy policy, or a box must be ticked, is a question of the law and was asked on #168 on 2026-12-22.
Nobody waits for the answer: the sentence is built until it comes, and the box is a small change (the design says how).
The other choices below were named in that comment.

- **What is recorded at launch:** the terms and the privacy policy for every new account, and offers and news by email only when the shopper asks for them. Each record keeps the version of the texts, when it began, and when it ended.
  Also possible: WhatsApp and SMS as well. They come later, with phone numbers to send to.
- **The form to make an account has an empty box for offers and news,** although the shop sends none at launch. So the shop has honest answers when it begins.
  Also possible: asking only on the account page, or only when the first offer is planned.
- **Somebody who signs in with Google reads the same sentence under the button,** on the page to sign in and the page to make an account, and their first sign-in records the agreement. They say yes to offers on their account page.
- **One press says yes and one press stops,** with two buttons of the same look on `/account` itself, and no box there. A choice that is so already writes nothing.
- **The version is a constant in the code,** `draft` until the texts exist (#170), then the day they take effect. A change of the texts after the launch asks every shopper to accept the new version at their next sign-in, built with the first such change.
  Also possible: a setting, which could claim a version that the pages do not show.
- **Admins do not see a shopper's choices on the page of an account.** "History of changes" shows when a shopper said yes or stopped, as for every other change of an account.
  Also possible: the current choice on the admin page of the account, for answering a complaint.
- **The links lead to `/terms` and `/privacy`,** the addresses that [../product/compliance.md](../product/compliance.md) plans. They answer "not found" until #170 builds the pages, before the launch.
- **At most 20 changes of the choice in an hour for one account,** because each one is kept for years.
- **The whole API takes only `true` or `false` where it expects one of them,** and refuses `"yes"`, `1` or `""` with 400 `malformed_body`. Before, it also read the text `"true"` and the number `1` as true. A consent must be a clear yes, and one rule for every form is simpler than an exception for one.

Design: [../design/low-level/issue-168-consents-marketing-preferences.md](../design/low-level/issue-168-consents-marketing-preferences.md).

## The images for the servers (2026-12-22)

**Status: Delegated choice, 2026-12-22, while building E06-04 (#86).**
The ticket asked the owner three questions.
How many old releases the registry keeps, and whether images are also published publicly, belong to the registry in AWS (#83, #84) and stay open on #86.
The third, and the smaller questions below, were not very important in the sense of the owner's rule, so each took the recommended option.

- **A known high or critical hole in an image's system packages stops a release when a repair exists for the image's own release of its system,** as for the code's own libraries. Holes that nobody has repaired yet are listed with each release, and stop nothing, because no rebuild can close them.
  Also possible: stop on every high hole, which would have stopped every release on 2026-12-22 (44 holes, 36 without a repair for the release of the system that the image uses), or stop on none.
- **Both images take the published repairs of their system while they build** (`apt-get upgrade`), and `make images` builds that step anew for each release. The first scan found 8 such repairs missing from the API's base.
  Also possible: wait for the makers of the base, which took weeks for some.
- **osv-scanner asks about the images in `make images` only, not in `make ci`,** so a hole published today in a base stops a release and never a pull request.
- **Docker gets only the files that git knows,** sent by `tools/images/images.py`, and a file named like a secret stops the build. The `.dockerignore` files stay as a second lock.
- **The tag is the whole commit id,** and `make images` refuses files that differ from the commit.
  Also possible: the short id of 7 characters, or a tag such as `latest`, which says nothing about what is inside.
- **Each start of the website makes the keys that Next.js would otherwise make when it builds,** so the image holds none (`web/keys.mjs`).
- **The website's image holds Next.js's standalone output,** a third of the size: 438 MB in place of 1.03 GB. `next start` still works on it, and the website's tests use it.
- **hadolint counts every rule, also those of style,** and a line that breaks one on purpose says why. Bases come only from Docker Hub.
- **Images only for ARM,** as the ticket proposed.

Design: [../design/low-level/issue-86-container-images.md](../design/low-level/issue-86-container-images.md).

## When an email bounces or is called spam (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E08-02 (#102).**
A bounce is an email that comes back. Amazon stops all emails of a sender with too many of them.

- **Two things stop our emails to an address: a bounce for good, such as a mailbox that does not exist, and somebody who presses "This is spam".** A mailbox that is full today gets the next email.
- **This counts for every email, also the link to a new password.** Amazon counts them all alike, and one stubborn address must not cost every shopper their emails. Whoever uses Google can still sign in.
- **A person on the server can allow an address again,** with the command `allow-email`, after the shopper has written to us. No admin page for it at launch.
- **No notice in the account at launch.** It would help only somebody who is signed in, and nobody can change their address yet (#99).
- **Two alarms, at 2.5% bounces and at 0.05% complaints.** That is half of what makes Amazon take a closer look. They come with E18-03 (#177).
- **We ask Amazon for the reports every minute, from a queue.** The documents had planned an address that Amazon calls, `POST /api/v1/webhooks/ses`. Everybody on the internet could have written to it, and what Amazon says while the shop is down would be lost.

Design: [../design/low-level/issue-102-email-bounces-complaints.md](../design/low-level/issue-102-email-bounces-complaints.md).

## What our emails look like and say (2026-12-20)

**Status: Delegated choice, 2026-12-20, while building E08-03 (#103).**

- **Every email has one look:** our name in the colours of the logo, a heading, the text, one button, and a last line that says what we never ask for.
- **An email loads nothing,** neither a picture nor a font. So the logo is our name as text, and nobody learns when somebody opens an email. Where our fonts are missing, it is Arial.
  **Revised 2026-12-24:** the logo's picture stands beside the name, carried inside the email, so an email still loads nothing. See "The power p is the logo" above.
- **The button has dark text on our teal,** because white on it is too faint to read. The buttons of the website stay as they are until #48 is answered. **Revised 2026-12-23:** the website's buttons have dark text too ("Dark text on the teal buttons").
- **The shop calls itself PolluxKart in emails.** The registered name, the address and the GSTIN stand on the website and on each invoice. **Revised 2026-12-22:** the shop gets a new name, and emails take it from `shop.json`. See "A new name, a new address and a new AWS account" above. **Revised 2026-12-23:** the name stays PolluxKart. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.
- **No greeting by name.** The first email must not have one, because anybody can type a stranger's address. The others say the same without it.
- **English only, like the website.**
- **An invoice is linked and not attached.** An attachment stays in inboxes for years and is passed on with the email. The link asks for the sign-in.
- **The emails about orders are drafted in the design,** and each is built by the ticket that sends it.

Design: [../design/low-level/issue-103-email-templates.md](../design/low-level/issue-103-email-templates.md).

---

## Sessions: opaque cookies, not JWTs (2026-09-13)

**Status: Delegated choice, 2026-12-20, built as proposed in E07-02 (#92).**
A random session token in an httpOnly, Secure, SameSite=Lax cookie; the server stores only its hash and reloads the user on every request, so a disabled user or removed role takes effect immediately.

## Frontend and API on one origin behind Caddy (2026-09-13)

**Status: Proposed.**
Caddy serves the shop's address, sending `/api/*` to the API and everything else to Next.js, which removes cross-origin setup.

## Data rules live in the database (2026-09-13)

**Status: Proposed.**
One PostgreSQL schema per service owned by Flyway migrations; money as integer paise; timestamps with time zone; UUIDv7 ids; constraints for every invariant.
Details: [../design/high-level/data-model.md](../design/high-level/data-model.md).

---

## Login: email and Google at launch, phone OTP later (2026-09-13)

**Status: Owner decision, 2026-09-13, answering the login question.**

Email and password plus Sign in with Google at launch; phone OTP after DLT registration (the Indian SMS sender registration).
The details (email verification, reset links, admin two-step sign-in) are proposed and confirmed in the identity tickets.

---

## Payments: Razorpay (2026-09-13)

**Status: Owner decision, 2026-09-13:** the owner is setting up a new Razorpay merchant account for the relaunch, and its keys are kept only locally and, on servers, in a secrets store; never in git, documents or chat.

**2026-12-21:** a stand-in for Razorpay lets local work and every test run without that account or its keys, with the rules of "The stand-in for Razorpay (2026-12-21)".

## Cash on delivery (2026-09-13)

**Status: Proposed.** Cash on delivery was in the first version and in the approved plan, but the owner has not explicitly confirmed it or its rules.
**Answered, 2026-12-21:** cash on delivery is offered where admins switch it on, area by area. See "Delivery areas and cash on delivery are set in admin". Its limits stay open, for #134.
**2026-12-22:** its limits and its fee are a rule that admins set, built with the recommended values while the owner's answers are asked on #134. See "Cash on delivery at checkout (2026-12-22)".

---

## Shipping: manual at launch (2026-09-13)

**Status: Owner decision, 2026-09-13, answering the shipping question.**

The shop books couriers itself and records courier and tracking number in admin; a provider seam leaves room for Shiprocket later.

**2026-12-21:** admins keep the couriers and their tracking pages, and the provider seam exists as `ShippingProvider`, with the rules of "Couriers and their tracking links (2026-12-21)".

---

## GST tax invoices (2026-09-13)

**Status: Owner decision, 2026-09-13:** the shop has a GSTIN and the site should produce GST invoices.

The calculation, numbering and credit-note rules are proposed in [../design/high-level/data-model.md](../design/high-level/data-model.md) and [../product/compliance.md](../product/compliance.md), and need the owner's and a chartered accountant's confirmation.

**2026-12-21:** the calculation is built with the rules of "The GST engine (2026-12-21)", as delegated choices until the owner and a chartered accountant confirm.

---

## Hosting: AWS Mumbai (2026-09-13)

**Status: Owner decision, 2026-09-13, answering the hosting question.**

**Revised 2026-12-22:** still Mumbai, in a new AWS account. See "A new name, a new address and a new AWS account" above.

## Hosting details: EC2 with Docker, RDS, S3 and CloudFront, SES, SSM, Terraform, a staging environment (2026-09-13)

**Status: Proposed.** Confirmed in the infrastructure tickets. Details: [../design/high-level/infrastructure.md](../design/high-level/infrastructure.md).

---

## The store's colours, fonts and theme are fixed (2026-09-13)

**Status: Owner decision, 2026-09-13:** "don't change any color or theme of the website, it stays as it is".

**Revised 2026-12-22:** the name and the logo change. The colours, fonts, theme and layout stay fixed. See "A new name, a new address and a new AWS account" above.

**Revised 2026-12-23:** only the logo changes; the name stays PolluxKart. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.

The first plan proposed three new visual directions; the owner rejected that.
Several existing colour pairs fail accessibility contrast; which in-palette pairing to use for each is an **open question for the owner** in [../design/high-level/design-system.md](../design/high-level/design-system.md).

---

## Firebase is not used by the store (2026-09-13)

**Status: Superseded, 2026-09-16.** Sign in with Google can work without Firebase. The owner said they will create a new Firebase project, so whether the store should use it was an open question.

**Superseded 2026-09-16** by "Retiring the first version's credentials": the first version's Firebase project is deleted, and the store does not use Firebase.

---

## Git workflow (2026-09-13)

**Status: Owner decision, 2026-09-13:** the owner asked for `development` as the default branch; the owner's standing engineering rules require one worktree per task, explicit staging, and no history rewrites.
`main` is the release branch and pull requests are squash-merged.

**Revised 2026-09-14:** was "pull requests are squash-merged", now pull requests into `development` are squash-merged and release pull requests into `main` use a merge commit, because squashing releases makes `main` and `development` drift apart until old changes reappear and conflict. See "Branch rules for `development` and `main`".

## Branch rules for `development` and `main` (2026-09-14)

**Status: Owner decision, 2026-09-14, answering nine questions while planning E00-06 (#36), including the open question of epic E00 (#10).**

- **Who merges:** contributors may merge pull requests into `development` once the checks pass; only the owner may merge into `main`. Also offered: only the owner everywhere, or any contributor everywhere.
- **Human review:** not required; the required checks must pass. Also offered: one approval from someone other than the author, or that plus code owner review. GitHub never lets an author approve their own pull request, and agents open pull requests under the owner's login.
- **Bypass:** nobody may bypass the rules, the owner included. In an emergency the owner switches a ruleset off in GitHub settings and back on afterwards. Also offered: the owner through pull requests only, or the owner always.
- **Merge methods:** squash into `development`, merge commit into `main`, rebase merging off. Also offered: squash everywhere, or all three methods left on.
- **Up to date:** a pull request must be up to date with its target before merging, on both branches. Also offered: only on `main`, or never.
- **Into `main`:** only from `development`; urgent fixes go through `development` too. Also offered: `development` and `hotfix/*` branches.
- **Releases and the approval gate:** a pull request from this repository's `development` into `main` passes the gate without a ticket line. Also offered: a release ticket per release, or not requiring the gate on `main`.
- **Rules as files:** the rulesets are saved in the repository, applied by a script, and checked for drift. Also offered: a file kept only as a record, or GitHub settings only.
- **Agents and `main`:** agents may merge a release into `main` when the owner asks in the session. Also offered: blocking agents from merging into `main` with the agent guard hook.

Design: [../design/low-level/issue-36-branch-rulesets.md](../design/low-level/issue-36-branch-rulesets.md).

**Revised 2026-09-16:** the required GitHub check on pull requests is only `approval-gate`. See "Local `make ci` is the pull-request gate".

**Revised 2026-12-20:** neither branch requires a check on GitHub any more. See "Finished work is merged without a label", "Checks run on the laptop only" and "`main` is protected on GitHub".

## `make ci` and `make doctor` (2026-09-14)

**Status: Owner decision, 2026-09-14, answering five questions while planning E00-04 (#34).**

- **`make doctor` checks the full planned tool list, but only tools needed today can make it fail.** Tools for later work (Java, Node.js, pnpm, Docker) are shown as information. Also offered: check only today's tools, or check the full list and fail on all of it.
- **When a tool is missing, `make doctor` checks every tool, prints what it found, then fails** if any needed tool is missing or too old. Also offered: stop at the first missing tool, or warn and never fail.
- **`make ci` runs every check even after one fails**, lists all failures at the end, and fails if any failed. Also offered: stop at the first failure, or stop by default with a flag to run everything.
- **GitHub Actions workflow files are linted with actionlint.** Also offered: actionlint plus zizmor, a security-focused workflow checker, or no workflow lint yet.
- **GitHub keeps the separate `docs` and `tooling-tests` workflows**, each running its part of `make ci`, with an automated test proving the two together run everything. Also offered: one `ci` workflow running `make ci`.

**Revised 2026-09-16** by "Local `make ci` is the pull-request gate": the two workflows still exist and still each run one group, but they do not run on every pull request.

Design: [../design/low-level/issue-34-makefile-ci-doctor.md](../design/low-level/issue-34-makefile-ci-doctor.md).

## Commands in CLAUDE.md (2026-09-14)

**Status: Owner decision, 2026-09-14, answering two questions while planning E00-09 (#39).**

- **CLAUDE.md lists only commands that exist today**; each ticket that adds a command adds it to CLAUDE.md in the same pull request, and a check fails on a `make` target that does not exist. Also offered: also listing planned commands, marked as planned.
- **CLAUDE.md keeps only everyday commands, and `make help` is the full list**, generated from the Makefile so it cannot drift. Also offered: every command in CLAUDE.md, or the rest in a separate document.

Design: [../design/low-level/issue-39-claude-md-commands.md](../design/low-level/issue-39-claude-md-commands.md).

## Board sync (2026-09-14)
**Status: Owner decision, 2026-09-14, answering four questions while planning E00-03 (#33).**
- **The sync uses a GitHub App** installed on the organisation, not a personal access token. Also offered: a fine-grained personal token that expires and must be renewed.
- **It works one way: stage labels move cards**, and a card moved by hand goes back at the next sync. Also offered: both ways, which would let a board drag try to set the approval label.
- **A ticket closed as completed gets `stage: done` automatically**, and its card follows; closing as "not planned" changes nothing. Also offered: nothing automatic, the implementer sets it by hand.
- **After the guard removes an approval label someone else applied, the ticket goes back to its last valid stage label.** Also offered: back to planning, or stay put and fail visibly. The guard was deleted on 2026-12-20, see "Checks run on the laptop only".
This changes one line of the proposed process: `stage: done` is no longer set by hand after merge.
Design: [../design/low-level/issue-33-board-label-sync.md](../design/low-level/issue-33-board-label-sync.md).

## Project board (2026-09-14)
**Status: Owner decision, 2026-09-14, answering five questions while planning E00-02 (#32).**
- **The PolluxKart project board is public**, like the repository and its tickets. Also offered: visible only to organisation members.
- **It keeps the name "PolluxKart".** Also offered: "PolluxKart rebuild".
- **Epics appear in a separate view with their progress**, not on the ticket board. Also offered: epic cards beside tickets, or epics not on the board.
- **Ticket cards show the epic, assignees, linked pull requests and the `owner-action` label.**
- **Only the owner edits the board**; cards move with the stage labels through the sync in #33. Also offered: the owner and contributors.
Design: [../design/low-level/issue-32-project-board.md](../design/low-level/issue-32-project-board.md).

## Dependabot and CodeQL (2026-09-14)
**Status: Owner decision, 2026-09-14, answering seven questions while planning E00-08 (#38).**
- **Only the owner merges Dependabot pull requests.** They still pass the approval gate without a ticket and must pass every required check. Also offered: any contributor once the checks pass. **Superseded 2026-09-23** by "Who merges a Dependabot pull request".
- **Updates are grouped:** one weekly pull request per ecosystem for minor and patch updates; security fixes arrive on their own. Also offered: one pull request per library.
- **Major updates are skipped for Maven, pnpm and Docker** and left to planned tickets; GitHub Actions majors are still proposed. Also offered: skip majors everywhere, or allow all majors.
- **CodeQL uses advanced setup**, a workflow file reviewed in pull requests, with languages listed explicitly and `legacy/` skipped. Also offered: keep GitHub's default setup.
- **A new high or critical CodeQL security finding blocks merging**; lower findings are reported only. Also offered: block any security finding, or never block.
- **Alerts from `legacy/` are dismissed with a dated reason** ("reference code, never deployed"), and future ones are auto-dismissed where GitHub allows. Also offered: remove the dependency files from `legacy/`, or leave the alerts open.
- **Dependabot security updates are switched on.** Also offered: keep them off and rely on the weekly updates.
Design: [../design/low-level/issue-38-dependabot-codeql.md](../design/low-level/issue-38-dependabot-codeql.md).

**Revised 2026-09-16:** CodeQL does not run on every pull request, so it cannot block merges. Findings from weekly and `main` runs stay in the Security tab. See "Local `make ci` is the pull-request gate".

**Revised 2026-09-23:** the merge clause only. See "Who merges a Dependabot pull request".

**Revised 2026-12-20:** CodeQL has no weekly run any more, only at release and by hand. See "Checks run on the laptop only".

## Who merges a Dependabot pull request (2026-09-23)

**Status: Owner decision, 2026-09-23, revising the merge clause of "Dependabot and CodeQL" (2026-09-14).**

- **An agent may merge a Dependabot pull request once every required check is green.**
Also offered: keep the 2026-09-14 rule that only the owner merges, or leave it to the owner but let an agent ask each time.

Everything else in the 2026-09-14 entry stands: updates stay grouped, major updates stay out of the weekly pull request for Maven, pnpm and Docker, and security updates stay on.

**Why it changed.**
The 2026-09-14 rule was written before the gate around a Dependabot pull request existed.
Such a pull request now passes the approval gate, `make ci` on the branch, and the required `approval-gate` check once the `development` ruleset is applied.
The owner judged that enough for a green update.

**Corrected 2026-09-29:** the sentence above was wrong about `make ci`.
Nothing ran `make ci` on a Dependabot pull request, because Dependabot pushes from GitHub's servers, where the pre-push hook that gates everyone else cannot run.
So "green" on such a pull request meant only that `approval-gate` had passed.
Until the Dependabot-only CI workflow exists, whoever merges runs `make ci` on the branch by hand first.
See "A Dependabot pull request runs `make ci` before merge" (2026-09-29).

**Revised 2026-12-23:** that workflow will not be built. See "Dependabot pull requests are not checked on GitHub".

**Revised 2026-12-20:** no check is required on GitHub any more, so "green" means that `make ci` passed on the laptop, on that branch. See "Checks run on the laptop only".

**What this is not.**
GitHub's auto-merge is not switched on.
A person or an agent still looks at the pull request and presses merge; nothing merges itself.

**Still open**, asked on #228 and to be recorded here when answered:
whether this covers a major version bump of a GitHub Action or only minor and patch;
whether a security update is merged the same way;
and whether reading the bumped dependency's changelog is required before merging.
Until those are answered, an agent merges minor and patch updates and leaves a major to the owner, which is the narrower reading.

## How the `legacy/` alerts are actually stopped (2026-10-01)

**Status: Owner decision, 2026-10-01, answering three questions while planning E00-14 (#247).** It completes "Dependabot alerts from `legacy/` are stopped at the source" (2026-10-01), which said which GitHub setting does the job had to be confirmed on GitHub rather than assumed.

- **A rule that closes each alert automatically is accepted as "stopped at the source".** Also offered: bring the deletion of `legacy/` forward instead, or keep dismissing each alert by hand.
- **The update pull requests are watched for a fortnight before any file is changed.** If they stop on their own, `.github/dependabot.yml` is never touched. If they do not, the test rule is relaxed so one entry may leave `target-branch` out. Also offered: relax that test rule now, or switch the repository-wide Dependabot security updates setting off.
- **Dependabot pull requests #243 and #244 are closed, not merged**, each with a comment naming #247. Also offered: run `make ci` on both branches and merge them first.

**What was confirmed on GitHub, since the earlier entry said it must be.**
Nothing in any file in this repository can stop an alert being raised. Alerts come from GitHub's dependency graph; `.github/dependabot.yml` only shapes pull requests.
The one mechanism that reaches alerts by path is a repository-level Dependabot auto-triage rule, a setting that closes matching alerts automatically.
It has no API at all, so only the owner can create it, by hand, in the repository's settings.
**The manifest path in such a rule must be written out in full. A wildcard does not match**: on the live repository `manifest:legacy/backend/requirements.txt` matched all 13 open alerts and `manifest:legacy/*` matched none.
That is the opposite of CodeQL, whose config file does accept `legacy/**`, which makes it the easiest thing here to get wrong, and a rule that never fires looks exactly like no rule at all.

**Why the alerts are closed rather than prevented.**
A rule does not stop an alert being created. The alert arrives and GitHub closes it within minutes, recording the resolution `auto-dismissed`, which is hidden from the default Open list and listed by the filter `resolution:auto-dismissed`.
Nobody touches an alert again and the Open count stays at zero, which is the whole point, but the alerts are not literally never produced. The owner accepted that reading.

**Why the pull requests are watched rather than configured away.**
An `ignore` rule in `.github/dependabot.yml` does reach security update pull requests, but only in an entry that does not set `target-branch`: GitHub's documentation says that when `target-branch` is used, the settings for that package manager no longer affect any pull request raised for a security update.
`tools/checks/test_workflow_pins.py` currently fails any entry without `target-branch`, so the repository's own test forbids the only shape that would work.
Relaxing a test rule permanently, to solve a problem that may already be solved, was the wrong order. GitHub's own rule form says Dependabot opens pull requests "to resolve open alerts", and an auto-dismissed alert is not open, so a fortnight of watching turns that reading into a measurement.

**CodeQL needs nothing.** `.github/codeql/codeql-config.yml` already excludes `legacy/**`, so findings from the first version are never produced.

**Deleting `legacy/` stays on the table** for when the rebuild no longer reads from it, and it is still the only thing that ends this completely. The 44 alerts recorded against the old path `backend/requirements.txt` all went to state `fixed` when that folder moved, which is what deletion would do to the rest.

Design: [../design/low-level/issue-247-legacy-dependabot-alerts.md](../design/low-level/issue-247-legacy-dependabot-alerts.md).

## Secret scanning (2026-09-14)
**Status: Owner decision, 2026-09-14, answering five questions while planning E00-07 (#37).**
- **The CI secret scan checks every commit in a pull request**, not the whole history each run. GitHub's own secret scanning watches the whole history and alerts the owner privately, so nothing about earlier history is written into this public repository. Also offered: the whole history on every run.
- **A false alarm is allowed by an entry in one allow-list file (`.gitleaks.toml`)**, added by anyone through a pull request, each entry carrying a dated reason that a check enforces; inline allow comments in code are refused. Also offered: only the owner adds entries, or inline comments allowed.
- **The person pushing may bypass a GitHub push protection block by giving a reason**; GitHub records an alert and emails the owner. Also offered: only the owner approves bypass requests, which needs GitHub's paid Secret Protection add-on.
- **Only the owner receives secret scanning alerts.** Also offered: the owner and future maintainers.
- **When a secret must be rotated:** the same day, once it is in any commit (pushed or not), a pushed branch, a document, a chat, a ticket or a log. A key the pre-commit hook blocked before any commit existed is removed, not rotated. Also offered: rotate even when the hook blocked it.
Design: [../design/low-level/issue-37-secret-scanning.md](../design/low-level/issue-37-secret-scanning.md).

**Revised 2026-09-16:** that scan is `make ci` on the laptop (and the pre-push hook), not a GitHub Actions job on the pull request. See "Local `make ci` is the pull-request gate".

## Git hooks (2026-09-14)
**Status: Owner decision, 2026-09-14, answering six questions while planning E00-05 (#35).**
- **The pre-push hook runs `make ci` only when the branch has an open pull request**, so work-in-progress pushes stay fast. Also offered: on every push.
- **If `gh` is missing or GitHub cannot be reached, the push goes ahead with a warning.** Also offered: refuse the push.
- **`SKIP_LOCAL_CI=1 git push` skips `make ci`**, and the hook asks for that to be noted in the pull request. Also offered: the hatch without a reminder, or no hatch.
- **`make doctor` fails on a laptop where the hooks are not enabled**, and shows it only as information on GitHub's machines. Also offered: remind only, or enable the hooks automatically.
- **The pre-commit hook runs the docs checker** until the secret scan joins it in #37. Also offered: no pre-commit hook until #37, or all of `make ci` on every commit.
- **A push that would run `make ci` is refused while the folder has uncommitted or untracked files**, so the checks test exactly what is pushed. Also offered: checking a clean temporary copy of the pushed commit, or checking the folder as it is.
Design: [../design/low-level/issue-35-git-hooks.md](../design/low-level/issue-35-git-hooks.md).

---

## Documentation follows the ryup structure (2026-09-13)

**Status: Owner decision, 2026-09-13:** "add everything in a document, follow the document structure same like ryup".

---

## Agent skills (2026-09-13)

**Status: Owner decision, 2026-09-13:** the owner asked for the ryup backend and ryup-admin frontend skills plus well-known skills such as ui-ux-pro-max, and asked for the pull request to be merged.

---

## The old server is stopped (2026-09-13)

**Status: Owner decision, 2026-09-13:** "stop the instance". The server was stopped, not terminated. Terminating it, removing its API address and publishing the maintenance page are tracked as tickets.

## Maintenance page content (2026-09-13)

**Status: Proposed.** A static page in the existing theme, without business contact details until they are provided. Source: `ops/maintenance/`.

**Superseded 2026-09-14** by "Retiring the first version", where the owner confirmed the wording and the missing contact card.

## Retiring the first version (2026-09-14)

**Status: Owner decision, 2026-09-14, answering eight questions while planning E01-01, E01-02 and E01-07 (#40, #41, #46), including both open questions of epic E01 (#11).**

- **E01 tickets follow the ticket process:** a short plan in a planning pull request, the owner's `stage: implementation-ready` label, then the action, with the result recorded on the ticket. Also offered: the owner's go-ahead in the session instead of a planning pull request.
- **The owner runs every step that needs AWS rights**, in the Claude Code session so the output is visible; Claude prepares the steps and verifies the results with read-only checks. Also offered: a short-lived administrator session in which Claude runs the steps while the owner watches.
- **Order:** the whole prepared script runs at once, retiring the server and publishing the maintenance page; the contact card follows when the business details (#45) exist. Also offered: retire the server now and publish the page later, or wait and do both later.
- **The old server is terminated, with nothing copied out first.** Also offered: copy something first, or not yet.
- **The maintenance page keeps its wording**, "We are not taking orders right now. We will be back soon.", with no date. Also offered: adding an expected month.
- **No contact details on the page until #45**, then the full contact card at once. Also offered: one support email address now.
- **The old server's disk snapshot is kept 30 days, until 2026-10-13**, then deleted. Also offered: 90 days, or deleting it straight after termination.
- **A Google Calendar reminder** is set for the deletion date. Also offered: the ticket alone.

Design: [../design/low-level/issue-40-41-46-legacy-teardown.md](../design/low-level/issue-40-41-46-legacy-teardown.md).

## AWS account security review (2026-09-15)

**Status: Owner decision, 2026-09-15, answering five questions while planning E01-03 (#42).**

**Revised 2026-12-22:** this was about the old AWS account, which is left as it is. The shop gets a new one. See "A new name, a new address and a new AWS account" above.

- **The root account is protected with an authenticator app.** Also offered: a hardware security key now, or an authenticator app now plus a hardware key as a backup in the same review.
- **Nobody besides the owner has an AWS console sign-in.** Family uses the shop admin, not AWS. Also offered: one family member with read-only rights, or another named person.
- **GuardDuty is switched on now,** during this review. Also offered: wait until staging (E06).
- **CloudTrail stays at the free 90-day Event history** until staging is built. Also offered: an S3 trail now.
- **GuardDuty alerts go to the email already used for this AWS account.** The address is recorded only in the private operations reference, never in this repository. Also offered: a different address given in chat.

The owner runs every step that needs AWS rights, as already decided on 2026-09-14 while planning #40, #41 and #46.
Claude prepares the steps and verifies the results with read-only checks.

Design: [../design/low-level/issue-42-aws-security-review.md](../design/low-level/issue-42-aws-security-review.md).

## Local `make ci` is the pull-request gate; GitHub Actions CI runs at release (2026-09-16)

**Status: Owner decision, 2026-09-16.** The owner asked for the same rule already used on Ryup and SpiceCraft (founder rule, 2026-09-04, global across Softogram repos).

- **Every pull request into `development` is gated by local checks**, today's four commands in `CLAUDE.md`, and `make ci` once ticket #34 exists. GitHub Actions does not run those checks on every pull request.
- **GitHub Actions CI (`docs`, `tooling-tests`, and later `make ci` jobs) runs on a push to `main` (a release) and when someone starts the workflow by hand.** Ryup's backend still runs CI on pull requests into `main`; PolluxKart follows SpiceCraft's form (push to `main` plus hand dispatch).
- **The approval-gate workflow still runs on every pull request.** That is the owner-approval rule, not CI.
- **The approval-label-guard workflow still runs when a ticket is labelled.** That is the owner-approval rule, not CI. Its `if:` must be a quoted GitHub expression, because an unquoted `stage: implementation-ready` is invalid YAML (colon then space) and was failing every push with no jobs.
- **CodeQL does not run on every pull request.** It runs on a push to `main`, on a weekly schedule, and by hand, once advanced setup lands in #38. This revises the 2026-09-14 "Dependabot and CodeQL" point that a high or critical finding blocks merging, because that needed a CodeQL run on the pull request.
- **Branch rulesets (#36) require only `approval-gate` on pull requests into `development`.** They do not require `docslint` or `tooling-tests`, which would wait forever if those workflows no longer run on pull requests.

**Why.** GitHub Actions minutes are metered, and this organisation's budget has run out more than once. A lapsed budget fails a job in two seconds with no steps, which looks like a broken build. The local gate already runs the same checks.

This revises "`make ci` and `make doctor`" (2026-09-14), "Branch rules for `development` and `main`" (2026-09-14), and "Dependabot and CodeQL" (2026-09-14).

**Revised 2026-12-20:** the approval gate, the label guard and the weekly CodeQL run are gone too. See "Checks run on the laptop only".
**Revised 2026-12-20, later:** nothing runs on GitHub Actions any more, also not at a release or by hand. See "GitHub Actions is off".

Design updates: [../design/low-level/issue-34-makefile-ci-doctor.md](../design/low-level/issue-34-makefile-ci-doctor.md), [../design/low-level/issue-35-git-hooks.md](../design/low-level/issue-35-git-hooks.md), [../design/low-level/issue-36-branch-rulesets.md](../design/low-level/issue-36-branch-rulesets.md), [../design/low-level/issue-37-secret-scanning.md](../design/low-level/issue-37-secret-scanning.md), [../design/low-level/issue-38-dependabot-codeql.md](../design/low-level/issue-38-dependabot-codeql.md).

## A Dependabot pull request runs `make ci` before merge (2026-09-29)

**Status: Superseded 2026-12-20** by "Checks run on the laptop only", before the workflow was built. Whoever merges a Dependabot pull request runs `make ci` on its branch by hand. The owner closed the ticket of the workflow, #245, on 2026-12-23. The reasons below still explain why that matters.

Was an owner decision of 2026-09-29, answering the first open question on #237. It narrowed "Local `make ci` is the pull-request gate" (2026-09-16) for Dependabot pull requests only.

- **A workflow runs `make ci` on `pull_request`, but only when the author is Dependabot.** Also offered: leave it as it is and have whoever merges run `make ci` on the branch by hand, or run the checks on every pull request into `development`.

The 2026-09-16 decision keeps holding for every pull request a person or an agent opens.
Those are already gated by the pre-push hook on the developer's machine, so running the same checks again on GitHub would spend metered minutes on work that is already done.

**Why Dependabot needs the carve-out.**
Dependabot is GitHub's bot that opens pull requests to upgrade dependencies.
It pushes from GitHub's servers, so the pre-push hook that gates everyone else cannot run for it.
Actions does not run the checks on pull requests into `development`.
So nothing ran `make ci` on a Dependabot pull request at all, and "green" on one meant only that `approval-gate` had passed.

**This is not a theory. It is how the build broke.**
Merging #225, which bumped `actions/create-github-app-token` from v2.2.2 to v3.2.0, turned `development` red, because a test asserted that action's exact commit id.
Eleven tests failed and every push with an open pull request was blocked until #237 fixed it.

**The workflow is a separate ticket**, not #237. #237 only removes the hard-coded commit id.

## No test names an exact dependency version or commit id (2026-09-29)

**Status: Owner decision, 2026-09-29, answering the second open question on #237.**

- **A test never asserts a specific dependency version or commit id.** Also offered: allow it when the test carries a dated reason saying why that exact version matters, or decide case by case.

A test that hard-codes a version turns every routine upgrade into a build break, which is what happened on #225.
What is worth asserting is that an action is pinned at all, not which commit it is pinned to.
Two checks already do that generically, and neither needs editing when a version moves:
the `workflow-pins` check requires a 40 character commit id plus a version comment on every `uses:` line in every workflow,
and `tools/board/test_workflow.py` asserts that every `uses: actions/` line matches `@[0-9a-f]{40}`.

## AWS monthly budget alert (2026-09-16)

**Status: Owner decision, 2026-09-16, answering four questions while planning E01-04 (#43).**

**Revised 2026-12-22:** this was about the old AWS account, which is left as it is. The shop gets a new one. See "A new name, a new address and a new AWS account" above.

- **The monthly limit now is $10.** Also offered: about $20, about $50, or another amount.
- **The limit is raised when staging is built (#85, E06-03) and again when production is built (#175, E18-01)**, using the estimates in cost.md as a guide. The exact new amounts are chosen in those tickets. Also offered: leave today's amount until production, or never raise it.
- **Emails go out at 80% actual spend, 100% actual spend, and 100% forecasted spend.** A forecast is AWS predicting the rest of the month from use so far. Also offered: 100% actual only, or 80% and 100% actual with no forecast.
- **The recipient is the same email already chosen for GuardDuty**, recorded only in the private operations reference. Also offered: a different address given in chat.

The owner runs every step that needs AWS rights, as already decided on 2026-09-14 while planning #40, #41 and #46.
Claude prepares the steps and verifies the results with read-only checks.

Design: [../design/low-level/issue-43-aws-budget-alert.md](../design/low-level/issue-43-aws-budget-alert.md).

## Retiring the first version's credentials (2026-09-16)

**Status: Owner decision, 2026-09-16, answering four questions while planning E01-05 (#44).**

- **The first version's payment-gateway keys are disabled, and that merchant account is kept for records.** The new relaunch account is separate. Also offered: disable the keys and close the account.
- **The first version's Firebase project is deleted. The store does not use Firebase.** Sign in with Google does not need it. Also offered: delete the old project and allow a new one later for something else, or keep the old project.
- **Unused outside accounts are closed.** An account the owner still needs has its keys replaced and is kept. Also offered: keep every account and only replace keys, or close all of them.
- **The owner's own check that each credential is retired is enough.** Also offered: a second named person also confirms.

The owner runs every step that needs account access, as already decided on 2026-09-14 while planning #40, #41 and #46.
Claude prepares the steps and verifies with read-only checks. No secret value, key id or live-or-dead status is written in this repository.

Design: [../design/low-level/issue-44-retire-first-version-credentials.md](../design/low-level/issue-44-retire-first-version-credentials.md).

## Backend libraries on Spring Boot 4.1 (2026-09-27)

**Revised 2026-12-19:** the same answers now apply to Spring Boot 4.2. See "Spring Boot 4.2.x".

**Status: Owner decision, 2026-09-27, answering the remaining questions while planning E03-01 (#55).**

- **Rate limiting uses Bucket4j's core library behind a filter this project writes**, roughly sixty lines, rather than the third-party Bucket4j Spring Boot starter.
The starter's newest release is built against Spring Boot 4.0.3, not 4.1, and it carries an untriaged bug reported against Boot 4.0 saying rate limiting does not work; a fix sits unreleased on its main branch with no date.
Also offered: waiting for the starter, pinning it anyway, or using Resilience4j, whose rate limiter only counts within one process and so would stop being enough as soon as a second server is added (E20-10).
- **When a library does not work with Spring Boot 4.1, the order of preference is: replace it, then use a pre-release, then wait for it.**
Dropping back to Spring Boot 3 is a last resort that needs a fresh conversation rather than a spike decision.
Also offered: any other ranking of those four.
- **The upgrade policy in [stack.md](stack.md) stands unchanged**: patch releases within a month, a new Spring Boot minor line once its first patch is out, Java only between long-term support releases, and PostgreSQL major versions only after RDS support and a passing restore drill.
Also offered: a different rhythm.

The spike confirms each library actually starts and works before any of this is built on.
Design: [../design/low-level/issue-55-backend-versions-spike.md](../design/low-level/issue-55-backend-versions-spike.md).
Test plan: [../design/test/issue-55-backend-versions-spike.md](../design/test/issue-55-backend-versions-spike.md).

## Business details for the site, invoices and legal pages (2026-09-17)

**Status: Owner decision, 2026-09-17, answering the questions while planning E01-06 (#45).**

- **Shoppers see the GST-registered legal name.** There is no separate trading name. Also offered: a different trading name for shoppers. **Superseded 2026-12-22:** the shop gets a new name as its brand, while invoices, the footer and the legal pages show the legal name. See "A new name, a new address and a new AWS account" above. **Revised 2026-12-23:** the brand is PolluxKart. See "The name stays PolluxKart, at polluxkart.com, in a new AWS account" above.
- **The business is registered in Uttar Pradesh.** Deliveries inside Uttar Pradesh charge CGST and SGST; deliveries to another state charge IGST. Also offered: another Indian state as on the GST certificate.
- **Shoppers see a support email and phone, not opening hours.** Also offered: email, phone and hours, or email only.
- **Until the site tickets copy them, the values stay in the private operations reference.** Also offered: somewhere else the owner named.
- **The owner is the grievance officer and the named DPDP contact.** The printed name and designation are taken from the GST certificate's authorized signatory. Also offered: a different named person for complaints, or a different person for data requests.
- **GST invoices carry a signature image.** The image file is supplied when store tax settings (#154) are implemented. Also offered: a digital (cryptographic) signature, or a printed name only.

Legal name, address, GSTIN, email, phone and the person's name are not written in this repository.
They are compared with the GST registration certificate when this ticket is implemented.

Waiting tickets that read these details: #41, #154, #169, #171, #172.

Design: [../design/low-level/issue-45-business-details.md](../design/low-level/issue-45-business-details.md).

---

## The first version's open issues are closed (2026-09-13)

**Status: Owner decision, 2026-09-13:** issues #3, #4 and #5, reported against the first version, were closed as not planned; their concerns are carried into rebuild tickets.

## See also (do not follow recursively)

- [stack.md](stack.md) - versions and upgrade policy
- [../design/high-level/road-to-launch.md](../design/high-level/road-to-launch.md) - the plan these decisions belong to
