# E16-14 The admin's settings pages in look B, the rule in words, then questions

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2027-01-01), in `web/src/app/admin/delivery-areas/`, `delivery-fee/`, `cash-on-delivery/`, `couriers/`, `coupons/`, `tax-settings/`, `reviews/`, `users/`, `audit/`, `Look.tsx` and `SaveRow.tsx`.**
Ticket: #428 (E16-14), part of epic #26.
Test plan: [../test/issue-428-admin-settings-look.md](../test/issue-428-admin-settings-look.md)

## Words used below

- **Look B, the rule in words, then questions:** the second of three drawn looks of #427, which the owner picked.
  A page of a setting first says the rule as it stands, in words, and its form asks one question at a time.
- **The rule now:** the box at the top of the delivery fee and of Cash on Delivery, on `bg-secondary` (sage), with the rule in one sentence and a few tiles below it.
- **Question:** one box of a form, with its number in a circle and the question as its heading, such as "1. What does delivery cost?".
- **"What shoppers read":** a box on sage beside a form, with the words that shoppers will read, each on a white slip.
- **Slip:** a white card inside a sage box, for words, a field or an answer that must stand on white.
- **Deciding box:** a box with a border of `primary-dark`, 2 pixels wide, that holds the one decision of a page, such as "Are the words all right?".
- **Frame:** the menu around every admin page, built by #424.
- **History of changes:** the audit log, the list of everything that admins and the shop changed, with who did it and when.

## What was already decided before this document

- **The owner picked look B, "the rule in words, then questions", on 2026-12-30** (#427): "go with the rule in words, all as recommended".
  The sizes are in the private page of the pick and its summary on #427.
- **The new parts of #427 that the owner said yes to:** 5, the history of one value; 9, tracking pages where the shopper types the number.
  1, 2, 6 and 8 are "no", and 3, 4 and 7 "not at launch".
  Nothing of them is built or shown.
- **The frame of #424 stands around these pages**, with `PageTitle` for where you are, the title and one quiet line, and the parts of #426 in `Look.tsx`: `Box`, `MainLink`, and the classes of a table on a laptop and of cards on a phone.
- **The theme is fixed** (owner decision, 2026-09-13), with dark text on teal (2026-12-23) and the answers to the four faint pairs (2026-12-29, #407).
- **Money is never computed on the website**: the fee, the limits of Cash on Delivery and the discounts of coupons are the API's numbers, only written in rupees.
- **Nothing that a page did before is lost.** Every field, filter, button, question that asks first, and state of the nine areas stays, in the new look.

## The change

### Where it is

| Part | Where |
|---|---|
| Parts of the look shared by these pages | `web/src/app/admin/Look.tsx`: `Question`, `RuleNow`, `Reads`, `Slip`, `Deciding`, `ChoiceTile`, `Columns` and `Way`, beside those of #426; `SaveRow.tsx` for "Save" with its line and its status |
| Delivery areas | `web/src/app/admin/delivery-areas/`: the page with `CheckPincode` and `AreaList`, one area with `AreaForm`, `PromiseFields` and `AreaActions` |
| Delivery fee | `web/src/app/admin/delivery-fee/` and the words in `web/src/lib/delivery-fee.ts` |
| Cash on Delivery | `web/src/app/admin/cash-on-delivery/` and the words in `web/src/lib/cash-on-delivery.ts` |
| Couriers | `web/src/app/admin/couriers/` and the words in `web/src/lib/couriers.ts` |
| Coupons | `web/src/app/admin/coupons/` and the words in `web/src/lib/coupons.ts` |
| Tax settings | `web/src/app/admin/tax-settings/`, with `Part.tsx` for a part that opens in place |
| Reviews | `web/src/app/admin/reviews/`: the queue `(queue)/page.tsx` with `DecideHere`, every review `every/page.tsx`, one review `[id]/`, each with a loading page of its own |
| Accounts | `web/src/app/admin/users/` |
| History of changes | `web/src/app/admin/audit/`, and `readableTime` in `web/src/lib/dates.ts` |

### What every page has

- **The title of #424:** where you are, the title, one quiet line, and the main button at the right, full width below on a phone.
- **Two columns on a laptop,** the form or the list at the left and a column of 320 pixels at the right (360 for one courier), with 24 pixels between them (`Columns`).
  The right column does not stick, and on a phone it stands below.
- **Questions,** each in its own box with its number, 20 pixels between them, and "Save" below the last one, full width on a phone (`Question`, `SaveRow`).
  The window that asks first before a change of money stays, with the old and the new rule.
- **Lists:** a real table on a laptop and one list of cards on a phone, as in #426.
- **The four states:** boxes while a list loads, a sentence that says what is empty and what to do, the filters named when nothing matches, and the API's mistake with "Try again".
- **Nothing red or quiet on sage.** A field, a hint in `muted-foreground` or a mistake in `destructive` stands on a white slip inside a sage box, because those colours are too faint on sage.

### Delivery areas

- **"What does a shopper read?" comes first:** a pincode, "Check", and the answer that a shopper would read, both on white slips in a sage box.
- **The table** "The first area that covers a pincode answers": place, with "Move up" and "Move down" as arrows, the area and what it covers, what shoppers read, Cash on Delivery, how many pincodes it answers for, and "Change".
  "Everywhere else" is always last and has no arrows.
  On a phone the same areas are a numbered list, with "Move up" and "Move down" in words.
- **One area asks three questions,** and a new one a fourth: "What do you call it?", "What does it cover?", "Do we deliver there?" and "Where in the list?".
- **"What does it cover?" has four tiles,** "Whole states", "Districts", "Pincodes" and "A circle", each with how many are chosen.
  A tile opens its part, several may be open, and a part with a mistake opens itself when "Save" finds it.
  The circle keeps its two numbers and its radius (new part 7, a map, is not at launch).
- **At the right, "What changes"** with "Show what changes", which asks the preview that exists and says how many pincodes move and from which areas, and then "Save".
  Below it "What shoppers will read", with the first place that the area answers for, and "If it must go" with "Delete the area".

### Delivery fee

- **The rule now:** one sentence, such as "Orders below ₹499 pay ₹49 for delivery. Orders of ₹499 or more are delivered free.", and a tile for each case: "Below ₹499" with the fee, and "₹499 or more" with "Free".
- **Two questions:** "What does delivery cost?" and "Is it free for larger orders?", the second with "Yes, from this much" and its field, or "No, every order pays".
- **At the right, "What shoppers read at checkout":** checkout's own line for each case, with the rule's amounts and no sum.

### Cash on Delivery

- **The rule now,** with three tiles: the most that one order may cost, how many orders may be on their way at once, and the fee for paying in cash, "None" when there is none.
- **Three questions,** one for each number.
- **At the right:** what shoppers read at checkout, "What the law asks" (cash below ₹2 lakh), and "Where cash is offered", with how many areas offer it and the way to the delivery areas.
  The count comes from the list of areas that exists; without it the page still stands.

### Couriers

- **A table** of the couriers, the offered ones first: the name, "Offered" or "Hidden", what shoppers get (a link to follow the parcel, or the name and the number without a link), and "Change".
- **One courier asks two questions:** "What is it called?" and "Where do shoppers follow a parcel?", with the tracking page that holds `{number}`, or nothing.
  The third answer of the pick, a page where shoppers type the number, comes with #465.
- **At the right, "Try it",** with a tracking number and the link that a shopper would get, on white slips, then "When the shop stops using it" with "Hide the courier" (or "Offer the courier again"), and the way to its history.

### Coupons

- **Two groups:** "Checkout takes these today", and, only when there is one, "Checkout does not take these" (not started, paused, used up or over).
  Each is a table: code, what it takes off, days, used, state and "Open".
- **One coupon asks four questions:** "What does it take off?" (an amount or a share, as two large choices), "From which order on?", "On which days?" and "How often?".
  A new one asks "What do shoppers type?" first.
- **At the right:** the coupon in words, on a dashed card; "Used so far", with its number, large; and "When the shop stops it" with "Pause the coupon" (or "Let checkout take it again"), and the way to its history.

### Tax settings

- **"What is missing" on sage:** whether an invoice has everything that it needs, and whether every page of the shop shows who sells, each with a sign and the words.
- **One box for each part:** "On every invoice", "Customer care and complaints" and "The signature", each showing what is there now, with "Change".
  It opens in place with a border of `primary-dark`, its form, "Save" and "Close".
  A part with nothing yet starts open, without "Close".
- **At the right:** "The top of an invoice", as the invoice will show it, and "Below every page of the shop".

### Reviews

- **The queue, `/admin/reviews`,** shows the review that waited longest, whole, with the product, the version bought, the stars, the words and who sent it when.
  Below it "Are the words all right?": "Publish, and show the next", then "Or do not publish it, because it has or is:" with the four reasons and "Do not publish".
  It says first that few stars, a complaint, or a bad word about the shop, the delivery or the price are never a reason.
- **After a decision** the page loads the queue again, with the next review in the same place, and says what happened, also to a screen reader.
  A decision sends the revision that the page showed, so words changed meanwhile are refused, and the page loads the queue again.
- **At the right,** the next five that wait, each a link to its page, and "See every review that waits" when more wait.
- **"Every review", `/admin/reviews/every`,** is a table with a status and an order to choose, and the reviews of one product.
  An old address of the list with filters opens it with the same filters.
- **One review's page** keeps its buttons and its window: "Publish", "Do not publish", "Take down" and "Change the reason", with the details of the review at the right.

### Accounts

- **A search,** "Email address or name", the kind of account and the state, then a table: account, kind, state and joined.
- **One account:** the name as the title, the state beside it and the email address below it.
  "How they sign in" lists the email address, the name, the ways to sign in, the kind and the day of joining, and for an admin the app for codes.
  "What they did" leads to the orders of the account and to everything done to it.
  At the right, in a box of its own, "Disable this account", or why an admin cannot be disabled here.

### History of changes

- **The search:** what happened, who, from and until, in one row on a laptop.
- **One table for each day in India,** the newest first, "Today, 30 December 2026" for today: time, who, what happened with the link to what it was done to, what changed, and "More".
- **What changed** names each value, then the old one, an arrow and the new one in bold.
  A screen reader hears "from ₹18,999 to ₹17,999".
  A long value, such as a description, opens on demand, and an entry that changed no value says "Nothing".
- **"More" opens in place,** without JavaScript, with "Everything done to it" and the reference for support.
- **On a phone, a list for each day,** each card with all of it.
- **"Older entries" and "Newest entries"** lead page by page, with the filters.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The list of delivery areas does not answer on the page of Cash on Delivery | "Where cash is offered" has no count; the rest of the page stands |
| An area that answers for no pincode yet | "What shoppers will read" says "the district of their pincode" |
| A courier without a tracking page | "The name and the number, no link" in the table, and "Try it" says so |
| No coupon that checkout takes today | "None is running, so checkout takes no code today."; the second group holds the others |
| A part of the tax settings with nothing yet | It starts open, without "Close" |
| No review waits | "No review waits to be checked", with the way to every review |
| Every review is still on its way | Its own loading page says "Every review"; the queue's loading page stands above no other page, because a loading page above another shows first |
| Two admins decide about one review | The second is refused, and the page loads the queue again |
| An account without a name | Its email address is the title, and "No name given" stands in "How they sign in" |
| An entry of the history without a value, or without a reference | "Nothing" in what changed; "More" holds only what there is, and no "More" when there is nothing |
| A long name, code or value | Wraps, in the tables and on the cards; no page is wider than the screen |
| A phone without JavaScript | Lists, filters, pages and "More" work; saving and deciding need JavaScript, and the pages say so, as before |

## Questions on the ticket, and how they were settled

As delegated choices (2027-01-01) in [decisions.md](../../platform/decisions.md), "The admin's settings pages in look B".

## The new parts that the owner said yes to

Each needs something new in the API, so each has its own ticket, linked from #428:

| Part | Ticket |
|---|---|
| 5. The history of one value: one more field, "What changed", in the search of the history | #464 |
| 9. Tracking pages where the shopper types the number: the link, and the number with a button to copy it | #465 |

## What later tickets must do

- **#464** puts "What changed" beside "What happened" in the search of the history.
- **#465** gives "Where do shoppers follow a parcel?" its third answer, and "Try it" what a shopper gets for it.

## What is cut

- **Examples of whole orders beside the delivery fee.** Checkout's own line for each case says the same without a sum, which the website never makes; examples would need the API to price made-up orders.
