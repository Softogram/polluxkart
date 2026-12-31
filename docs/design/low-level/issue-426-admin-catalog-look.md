# E16-13 The admin's products, categories, brands and stock in look B, step by step

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2027-01-01), in `web/src/app/admin/products/`, `categories/`, `brands/`, `low-stock/`, `Look.tsx`, and the lists of `api/catalog/`.**
Ticket: #426 (E16-13), part of epic #26.
Test plan: [../test/issue-426-admin-catalog-look.md](../test/issue-426-admin-catalog-look.md)

## Words used below

- **Look B, step by step:** the second of three drawn looks of #425, which the owner picked: a new product is entered in five steps, one page each.
- **Draft:** a product that only admins see, from the first step on, until "Put it on sale".
- **Version:** one thing that can be bought of a product, such as the black phone with 128 GB, with its own code, MRP and price (a SKU, stock keeping unit, in the code).
- **Specification:** one fact that a category asks of its products, such as "Battery" in mAh (a spec field in the code).
- **Box:** a part of a page with a border and a title of its own, on white, as drawn in the pick.
- **Tab:** a link above a list that shows one part of it, such as the drafts, and is marked while that part is shown.
- **Frame:** the menu around every admin page, built by #424.
- **Thumbnail:** a small picture beside a name in a list.

## What was already decided before this document

- **The owner picked look B, "step by step", on 2026-12-30** (#425): "go with step by step, all as recommended".
  The sizes are in the private page of the pick and its summary on #425.
- **The new parts of #425 that the owner said yes to:** 1, many products at once from a spreadsheet, as drafts; 4, a whole delivery in one form; 6, a low-stock limit for each version, optional.
  2 and 3 (links and tables in a description) are "no", and 5 and 7 (serial numbers, an email when a version runs low) "not at launch".
  Nothing of them is built or shown.
- **The frame of #424 stands around these pages**, with `PageTitle` for where you are, the title and one quiet line.
- **The theme is fixed** (owner decision, 2026-09-13), with dark text on teal (2026-12-23) and the answers to the four faint pairs (2026-12-29, #407).
- **Money and units are never computed on the website**: prices, discounts and the numbers of stock are the API's.

## The change

### Where it is

| Part | Where |
|---|---|
| Parts of the look shared by these pages | `web/src/app/admin/Look.tsx`: `Box`, `MainLink`, `Thumb`, `Tabs`, and the classes of a table on a laptop and of cards on a phone |
| The products, with tabs and the search | `web/src/app/admin/products/(list)/page.tsx` and its `loading.tsx` |
| The five steps | `products/steps.ts`, `Stepper.tsx`, `StepTitle.tsx`, `StepEnd.tsx`, and the pages `[id]/edit`, `[id]/versions`, `[id]/pictures`, `[id]/specifications`, `[id]` |
| The page of a product on sale | `products/[id]/page.tsx` |
| A version and its stock | `products/[id]/versions/`, `products/StockForms.tsx`, `products/Versions.tsx` |
| Categories and their specifications | `web/src/app/admin/categories/` |
| Brands | `web/src/app/admin/brands/` |
| Low stock | `web/src/app/admin/low-stock/` and its `loading.tsx` |
| The pictures in two lists | `api/catalog/`: the products of admins and the versions on sale |

### What every page has

- **The title of #424:** where you are, the title in `font-heading`, one quiet line, and the main button at the right, full width below on a phone (`MainLink`).
- **Boxes:** `rounded-xl`, a border, `bg-card`, `p-5`, and 24 pixels between them (`Box`).
  A box's title is its heading, so a screen reader can jump from box to box.
- **Lists:** a real table on a laptop, with its head on `bg-muted` and numbers at the right in `tabular-nums`; one list of cards on a phone.
  Both stand in the page, and the screen's width shows one of them.
- **Buttons, fields and tabs are at least 44 pixels high**, a tab as wide too, and a button of a step is full width on a phone (`phoneWide`).
- **The four states:** boxes of the list's size while it loads, a sentence that says what is empty and what to do, the filters named when nothing matches, and the API's mistake with "Try again".

### The products

- **Tabs "All", "On sale", "Drafts" and "Not sold any more"** above the search, without a count.
  A tab keeps the words searched for, the category and the brand.
- **The search:** "Name, model or code", the category and the brand, in one row on a laptop and one under the other on a phone, with "Search".
- **Each line:** a thumbnail of 44 pixels (56 on a phone), the name, the category and the brand, the versions sold, the lowest price, and the state.
  The thumbnail is the first picture of the product, which the shop's lists show too.

### Adding a product: five steps

| Step | Page | Ends with |
|---|---|---|
| 1. About it | `/admin/products/new`, then `/<id>/edit` | "Save, and go on to the versions" |
| 2. Versions and prices | `/<id>/versions` | "Go on to the pictures" |
| 3. Pictures | `/<id>/pictures` | "Save, and go on to the specifications" |
| 4. Specifications | `/<id>/specifications` | "Save, and go on to the last step" |
| 5. Check and sell | `/<id>` | "Put it on sale", when nothing is missing |

- **Every step but the last also offers "Save and stop here",** which leads to the drafts.
- **The steps above the page:** on a laptop one row with a circle of 28 pixels each: done is a tick on `primary-dark`, now its number on `primary`, to come an outline.
  On a phone "Step 2 of 5" with five bars.
  A screen reader hears "done", "now" or "to do" with each name.
- **A step is done when what it enters is complete,** not when it was visited: a draft may have its pictures and not yet a version.
  Step 1 is done without the HSN code, the GST rate, the country of origin and the maker missing; step 2 with a version; step 3 with a picture; step 4 when each specification of the whole product has a value; step 5 when the product is on sale.
- **Step 1** asks the category and the brand first, because the category brings the HSN code, the GST rate and the specifications.
  "What the law asks for" stands in a box of its own.
  What shoppers will see of the description stands beside it, right below the field on a phone.
- **Step 2** lists the versions as a table, with MRP, price and stock, and "Add a version" beside it.
  A version is saved when it is added, so the step ends with "Go on to the pictures" and "Stop here".
- **Step 3** shows the pictures in their order, with "Earlier" and "Later" for each, and "Main picture" on the first.
- **Step 5** is the draft's own page: "Is everything there?" with the four parts, each with a tick or what is missing and "Change", then the box "Next step" (`border-2 border-primary-dark`).
  That box says "Put it on sale" with its button only when nothing is missing, and otherwise names what is missing with a button to the first step that needs it.

### A product on sale, or not sold any more

- **The title** with the state beside the name, the brand, the category and the versions in its line, the main picture at the left on a laptop, and "See it in the shop" while it is on sale.
- **The versions first,** in a box with "Add a version", each with MRP, price, its stock as a badge and "Change" and "Stock".
- **Below them,** pictures, specifications and description at the left, "About it" at the right, and "If it must go" with "Take it off sale" last.
  One not sold any more says so in that box, with "Put it on sale again".

### Categories

- **One table** of the categories at the top, each followed by those inside it, with an arrow and indented.
  The columns are the name with its picture, how many products are on sale, the HSN code, the GST rate, and what the front page shows: a picture, an icon, a parcel when it has neither, or nothing while nothing is on sale.
- **The number on sale comes from the shop's own list** (`GET /api/v1/categories`, #436), in which a category at the top counts those inside it.
  When that list does not answer, the numbers and the front page say "Not known", and the page still stands.
- **The page of a category** begins with its specifications, then "On the front page" (its picture and icon, only at the top) and "Name and tax", and "If it must go" last.
- **The specifications** stand in a table, under a row of their heading, such as "Display", wherever the heading changes.
  Each says what is filled in and what shoppers can do with it: filter, compare, choose a version, or only read it.
  Each has "Move up" and "Change"; deleting stands on its own page.
- **A new specification asks three questions,** each in a box: what it is called, what is filled in (a large choice of each kind), and what shoppers can do with it.
  Beside them, "What shoppers will see" says, while it is typed, how it shows on a product's page, in the filters and when products are compared.

### Brands

- **The box "Add a brand"** stands above the list, and the page stays after adding, with "boAt is added." and the field empty for the next one.
- **The list** has the name, the brand's web address and "Rename" and "Delete" on each line.
  Deleting asks first, and a brand of a product is refused with the API's sentence.

### Stock of one version

- **The numbers, large:** "In the shop", less "Held for orders", is "Can be sold".
  On a laptop they stand in one row with a minus and an equals sign between them; on a phone one under the other, as a sum on paper, the signs at the left.
- **"What happened?"** with two large choices, "New units arrived" (from a supplier) and "The number is wrong" (damaged, lost or counted), and only the form of the choice.
- **The button says the number:** "Add 10 units", and beside it "6 in the shop become 16.", from the page's own number.
  The API's answer is what the page shows after.
- **The history** stands below, the newest first.

### Low stock

- **The rule in a box on `bg-secondary`:** "A version stands here when 3 or fewer can still be sold", with "Change this number" that opens the limit's form.
  The form stands on white inside the box, because a field's hint is `muted-foreground`, too faint on sage.
- **A table** of the versions with their thumbnail, name and code, in the shop, held for orders, can be sold with its badge, and "Units arrived" on each line, which leads to its stock page.
- **The tabs "Order"** keep the two orders of #120: "Fewest first" and "By name".

### The API

- **The list of products for admins brings the first picture of each,** as the shop's lists do, with its files in every size and nothing else.
- **The list of versions on sale brings the picture of each version,** as the shop shows it: the first picture that shows that version, else the first one.
- **Both read the pictures' files with one call to media for the whole page** (`Illustrate.filesWith`), never one for each line.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A product with no picture | An empty square of the picture's size on `bg-muted`, in every list |
| A draft left after step 3, with no version | Steps 1 and 3 have their ticks, step 2 not; step 5 names the version as missing, and its button leads to step 2 |
| A product's own page, while it loads | No loading boxes, so a mistyped address answers "not found" at once (the list's boxes stand in its group) |
| The shop's list of categories does not answer | "Not known" for the numbers and the front page, and a sentence above the table |
| The low-stock limit does not answer | The badges of a product's versions say only "In stock" or "Out of stock"; the page stands |
| A brand, a category or a specification still used | Refused with the API's sentence, and it stays in the list |
| A long name | Wraps, in the table and on the cards; no page is wider than the screen |
| A phone without JavaScript | The lists, the tabs, the search and the page of each step are plain links and forms of the browser; saving needs JavaScript, as before |

## Questions on the ticket, and how they were settled

As delegated choices (2027-01-01) in [decisions.md](../../platform/decisions.md), "The admin's catalog pages in look B".

## The new parts that the owner said yes to

Each needs something new in the API, so each has its own ticket, linked from #426:

| Part | Ticket |
|---|---|
| 1. Many products at once from a spreadsheet, as drafts | #460 |
| 4. A whole delivery of several versions in one form | #461 |
| 6. A low-stock limit for each version, optional | #462 |

## What later tickets must do

- **#428** gives the settings pages the same parts of `Look.tsx`.
- **#460** puts "Add from a spreadsheet" beside "Add a product".
- **#461** puts "A whole delivery" on the low stock and on a product's page.
- **#462** puts "When it runs low" on the stock page, below the numbers.

## What is cut

- **The card as shoppers will see it, on step 5.** The step names each part and leads to the shop's own page once it is on sale; a second drawing of the card would have to follow every change of the shop's.
