# Test plan: E16-14 The admin's settings pages in look B, the rule in words, then questions

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2027-01-01).**
Ticket: #428 (E16-14).
Design: [../low-level/issue-428-admin-settings-look.md](../low-level/issue-428-admin-settings-look.md)

## Words used below

- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **The rule now:** the box on sage at the top of the delivery fee and of Cash on Delivery, with the rule in one sentence and its tiles.
- **Question:** one numbered box of a form.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

What these pages did before stays tested by the plans of #327, #132, #134, #148, #162, #154, #161, #164 and #165.
Their rows were changed only where the look moved a word or a place, and every one of them still passes.
This ticket changes nothing in `api/`, so it has no integration test of its own.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Component | `web/src/app/admin/delivery-areas/`, `delivery-fee/`, `cash-on-delivery/`, `couriers/`, `coupons/`, `tax-settings/`, `reviews/`, `users/` and `audit/`, each page and form beside its test; and `web/tests/contrast.test.ts` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/delivery.spec.ts`, `cash-on-delivery.spec.ts`, `couriers.spec.ts`, `coupons.spec.ts`, `tax-settings.spec.ts`, `reviews.spec.ts`, `accounts.spec.ts`, `audit.spec.ts`, and every spec that opens these pages | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| The pages look as the owner picked, on a phone and on a laptop | D1 to D5, F1 to F3, M1 to M3, K1 to K3, O1 to O4, X1 to X3, V1 to V5, U1 to U2, H1 to H4, E1 to E8 |
| Nothing that a page did before is lost | D6, F4, M4, K4, O5, X4, V6, U3, H5, the rows of the earlier plans named above, and E9 |
| Every new part with a yes works or has its own ticket, and nothing with a no is built | #464 and #465; no row, because nothing of 1, 2, 3, 4, 6, 7 and 8 stands in the code |
| The pick is an owner decision with its date | `docs/platform/decisions.md`, "The look of admin's settings pages: the rule in words, then questions (2026-12-30)" |
| axe finds nothing, and the colours pass the contrast test | E1 to E9, and C1 |

## Component and build tests

### Delivery areas

| Id | What | Expected |
|---|---|---|
| D1 | The page | "What does a shopper read?" first, its field and its answer on white slips in the sage box, the answer in a status region; then the areas, with "Add an area" at the right |
| D2 | The table on a laptop | Place, Area, Shoppers read, Cash, Pincodes and "Change" with the area's name; "Move up" and "Move down" with the area's name on all but the ends, and "Everywhere else" always last, without them |
| D3 | The list on a phone | The same areas, numbered, with "Move up" and "Move down" in words |
| D4 | One area's questions | "What do you call it?", "What does it cover?", "Do we deliver there?", and for a new one "Where in the list?", each numbered |
| D5 | The four tiles of "What does it cover?" | Each with how many are chosen and whether its part is open, for a screen reader too; a tile opens its part; "Save" opens a part with a mistake and names it; "What changes" and "What shoppers will read" at the right |
| D6 | What the pages did before | The preview before saving, the order of the areas, deleting with where its pincodes go, and the warnings of the list |

### Delivery fee

| Id | What | Expected |
|---|---|---|
| F1 | The rule now | The sentence of the rule, and a tile for each case: "Every order" or "Below ₹499" with the fee, "₹499 or more" with "Free" |
| F2 | The questions | "What does delivery cost?" and "Is it free for larger orders?", with "Yes, from this much" and its field, or "No, every order pays", which sends no amount |
| F3 | "What shoppers read at checkout" | Checkout's own line for each case, with the rule's amounts |
| F4 | What the page did before | The window that asks first, with the old and the new rule, and the API's refusal at its field |

### Cash on Delivery

| Id | What | Expected |
|---|---|---|
| M1 | The rule now | The sentence, and the tiles of the most for one order, the orders on their way at once, and the fee, "None" when there is none |
| M2 | The questions | Three numbered questions with the fields of before |
| M3 | The right column | What shoppers read, "What the law asks", and how many areas offer cash, in words for none, one and many, with the way to the delivery areas |
| M4 | The list of areas does not answer | The page stands, without the count |

### Couriers

| Id | What | Expected |
|---|---|---|
| K1 | The list | A table of the couriers with "Offered" or "Hidden" as a word beside its sign, what shoppers get, and "Change" with its name; the same as cards on a phone; "Add a courier" at the right |
| K2 | One courier | "What is it called?" and "Where do shoppers follow a parcel?", with two answers only |
| K3 | "Try it" | A tracking number and the link that a shopper would get, on white slips, and the words when the courier has no page |
| K4 | What the pages did before | Hiding and offering again, the history of a courier, and a courier that does not exist |

### Coupons

| Id | What | Expected |
|---|---|---|
| O1 | The two groups | "Checkout takes these today" and, only when there is one, "Checkout does not take these", each a table with code, what it takes off, days, used, state and "Open" |
| O2 | One coupon's questions | "What does it take off?" as two large choices, "From which order on?", "On which days?" and "How often?", and for a new one "What do shoppers type?" first |
| O3 | The right column | The coupon in words, "Used so far" with its number, and "Pause the coupon" or "Let checkout take it again" |
| O4 | The count in words | "None is running, so checkout takes no code today.", "One is running." and "3 are running." |
| O5 | What the pages did before | The window that asks first, the API's refusals at their fields, and a coupon that does not exist |

### Tax settings

| Id | What | Expected |
|---|---|---|
| X1 | "What is missing" | Whether an invoice has everything, and whether every page shows who sells, each with its sign and its words |
| X2 | The three parts | What is there now, with "Change" and the part's name; it opens in place with its form, "Save" and "Close"; a part with nothing yet starts open, without "Close" |
| X3 | The right column | The top of an invoice and the foot of the shop's pages, as they will read |
| X4 | What the page did before | Saving each part, the signature, and the API's refusals at their fields |

### Reviews

| Id | What | Expected |
|---|---|---|
| V1 | The queue | The review that waited longest, whole, as letters, with the next ones at the right, "3 more wait", and "Every review" at the top |
| V2 | "Are the words all right?" | Few stars or a complaint are never a reason, "Publish, and show the next", and the four reasons |
| V3 | Deciding | Publishing sends the revision that the page showed and loads the queue again; "Do not publish" without a reason asks for one first, and sends the one chosen; a refusal is read out, and words changed meanwhile load the queue again |
| V4 | "Every review" | A table with a status and an order, the reviews of one product, the same as cards on a phone, and its four states |
| V5 | An old address of the list with filters | Opens "Every review" with the same filters |
| V6 | One review's page | Its buttons, its window and its details, as before, with the way back through "Every review" |

### Accounts

| Id | What | Expected |
|---|---|---|
| U1 | The list | A table with account, kind, state and joined, the state as a word beside its sign, and the same as cards on a phone |
| U2 | One account | The name as the title, the state beside it, the email address below, "How they sign in", "What they did", and "Disable this account" in a box of its own |
| U3 | What the pages did before | Disabling after a question, enabling again, an admin who cannot be disabled, and the filters |

### History of changes

| Id | What | Expected |
|---|---|---|
| H1 | One table for each day in India | An entry late in the evening in London stands on the next day; the columns Time, Who, What happened, What changed and More; the same as a list for each day on a phone |
| H2 | Today | "Today, 21 December 2026" on the day itself |
| H3 | What changed | The old value, a hidden arrow and the new one in bold; "from ₹1,299 to ₹1,199" for a screen reader; "Nothing" without a value |
| H4 | "More" | Opens in place with "Everything done to it" and the reference, and is left out of a row that has neither |
| H5 | What the page did before | The filters, one thing only, the pages, long values on demand, and its four states |

### The colours and the build

| Id | What | Expected |
|---|---|---|
| C1 | `contrast.test.ts` | Every pair of the new pages is listed and passes, and none of them is white on teal |
| B1 | `addresses.test.ts` | Every page of these areas answers with its title, `/admin/reviews/every` with "Every review", and one account with the name |

## Browser tests

Each runs on a phone, an iPhone and a laptop, against the whole shop in containers.
axe looks at each page, no page is wider than the screen, and nothing to press is below 44 pixels.

| Id | What | Expected |
|---|---|---|
| E1 | `delivery.spec.ts` | "What does a shopper read?", an area added through its questions with its tiles, the preview in "What changes", the order moved, and deleting |
| E2 | `cash-on-delivery.spec.ts` and `delivery-fee.spec.ts` | The rule now, the questions, and the window that asks first |
| E3 | `couriers.spec.ts` | A courier added by its two questions, "Try it", hidden and offered again |
| E4 | `coupons.spec.ts` | A coupon by its questions, in its group, paused and let run again |
| E5 | `tax-settings.spec.ts` | Each part changed in place, and the history of it |
| E6 | `reviews.spec.ts` | The queue with its decision, "Every review" to find one review, publishing and taking down on its page |
| E7 | `accounts.spec.ts` | Finding an account, its page, disabling and enabling, and an admin's own |
| E8 | `audit.spec.ts` | An entry in its day's table on a laptop and its list on a phone, "More", and everything done to one thing |
| E9 | Every other spec that opens these pages, such as `admin-frame.spec.ts` and `invoices.spec.ts` | It does what it did before |

## Planted mistakes

Each mistake is planted alone in a throw-away copy, and the tests above run against it.
The results are written here once they ran.

## What is not tested here, and why

- **The new parts 5 and 9.** Each has its own ticket (#464 and #465) and its own tests.
- **The new parts 1, 2, 3, 4, 6, 7 and 8.** The owner said no or not at launch, and nothing of them is built.
