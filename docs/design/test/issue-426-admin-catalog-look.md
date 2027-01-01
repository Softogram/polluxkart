# Test plan: E16-13 The admin's products, categories, brands and stock in look B, step by step

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2027-01-01), every row passed.**
Ticket: #426 (E16-13).
Design: [../low-level/issue-426-admin-catalog-look.md](../low-level/issue-426-admin-catalog-look.md)

## Words used below

- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Build test:** a test that builds the whole website, starts it, and asks its pages over HTTP, with a stand-in for the API (`web/tests/addresses.test.ts`).
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Step:** one of the five pages on which a new product is entered: "About it", "Versions and prices", "Pictures", "Specifications" and "Check and sell".
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

What these pages did before stays tested by the plans of #105, #106, #107, #108, #119, #120 and #436.
Their rows were changed only where the look moved a word or a place, and every one of them still passes.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Integration | `ProductsTest` and `SkusOnSaleTest` in `api/app/` | `make ci-heavy`, on GitHub |
| Component | `web/src/app/admin/products/`, `categories/`, `brands/` and `low-stock/`, each page and form beside its test; and `web/tests/contrast.test.ts` | `pnpm test` in `web/` |
| Build | `web/tests/addresses.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/products.spec.ts`, `pictures.spec.ts`, `categories.spec.ts`, `brands.spec.ts`, `stock.spec.ts`, `low-stock.spec.ts`, and every spec that opens these pages | `make ci-heavy`, on GitHub |

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| The pages look as the owner picked, on a phone and on a laptop | P1 to P3, S1 to S8, R1, C1, C3, C4, C6, B1, B2, T1 to T3, L1 to L3, E1 to E6 |
| Nothing that a page did before is lost | P4, R2, C2, C5, B3, the rows of the earlier plans named above, and E7 |
| Every new part with a yes works or has its own ticket, and nothing with a no is built | #460, #461 and #462; no row, because nothing of 2, 3, 5 and 7 stands in the code |
| The pick is an owner decision with its date | `docs/platform/decisions.md`, "The look of admin's catalog pages: step by step (2026-12-30)" |
| axe finds nothing, and the colours pass the contrast test | E1 to E7, and K1 |

## Integration tests

| Id | What | Expected |
|---|---|---|
| A1 | The admin's list of products, a product with four pictures in two saves, and a draft without any (`theListShowsTheFirstPicture`, and the list's test) | Each line brings the first picture, with its files in every size and nothing else, as the product's own answer has it; the draft brings none |
| A2 | The versions on sale, of a product with a picture of the whole product and one of its blue version (`eachBringsThePictureOfItsVersion`) | The black version brings the first picture, the blue one its own, as the shop shows them |

## Component and build tests

### The products

| Id | What | Expected |
|---|---|---|
| P1 | The list | On a laptop a table with Product (a picture of 44 pixels and the name), Brand, Category, Versions, Price and State; on a phone a card for each with a picture of 56 pixels, which leads from the whole card |
| P2 | The tabs "Products by state" | All, On sale, Drafts and Not sold any more, without a count. Each keeps the words searched, the category and the brand, starts at the first page, and the one shown has `aria-current="page"` |
| P3 | While the list loads | The title, and boxes of the list's size under "Loading the products" |
| P4 | Filters that leave nothing | Named, each taken away alone, as before |

### The five steps

| Id | What | Expected |
|---|---|---|
| S1 | When a step is done | By what the product has, wherever the admin stands: step 1 without the HSN code, the GST rate, the country of origin and the maker missing, step 2 with a version, step 3 with a picture, step 4 with every specification of the whole product, step 5 on sale. "Check and sell" leads to the first of steps 1 to 3 that is not done |
| S2 | The pages of the steps | Each step's address, "Save and stop here" to the drafts, and the versions of a draft in step 2 and of any other on its own page |
| S3 | The steps above the page | On a phone "Step 2 of 5: Versions and prices"; each step with its name and "done", "now" or "to do" for a screen reader, a tick on the circle of a done one, and a link to every step but the one now. Before the product is added, no step is a link |
| S4 | Step 1, "About it" | The tax of the category, "What the law asks for" in its box, what shoppers will see of the description, and "Save, and go on to the versions" and "Save and stop here", each leading where it says |
| S5 | Step 2, "Versions and prices" | The versions in a table with their stock, "Add the first version" or "Add the next version", the form staying below the list, "Go on to the pictures" and "Stop here" for a draft, and no steps for a product on sale |
| S6 | Step 3, "Pictures" | "Main picture" on the first one only, "Earlier" on all but the first, "Later" on all but the last, each moving its own picture |
| S7 | Step 4, "Specifications" | What is known, and sent with the step |
| S8 | Step 5, "Check and sell" | "Is everything there?" with the four parts, done or what each still needs, then "Next step": "Put it on sale" only when nothing is missing, else what is missing with a button to the first step that needs it. A draft of many versions is led to their list for the units that arrived |

### A product that is not a draft

| Id | What | Expected |
|---|---|---|
| R1 | One on sale | Its state beside the title, the brand, the category and its versions in its line, "See it in the shop", the versions first with "Change" and "Stock" that name their version, then the pictures, specifications and description, "About it", and "If it must go" last |
| R2 | One not sold any more | "Not sold any more" with "Put it on sale again", and no link to the shop |

### Categories

| Id | What | Expected |
|---|---|---|
| C1 | The list | One table with each category inside below its own, set in, with ", inside" and its top for a screen reader, its number on sale, HSN code, GST, and what the front page shows in words: a picture, an icon, a parcel, or nothing while nothing is on sale; on a phone one card for each at the top, with those inside it |
| C2 | The shop's list does not answer | Every category still listed, "Not known" for the numbers and the front page, and the sentence above the table |
| C3 | One category | Its number on sale in words, "product" for one, where it stands ("Inside Phones.", "At the top, with one category inside."), the specifications first, and the boxes; one inside has no picture or icon of its own, and one at the top counts those inside it |
| C4 | Its specifications | A table under a row of each heading, again where the order goes back to a heading; what is filled in, and Filter, Compare and Choose a version with a tick, or "Read it"; "Move up" with the name of the specification on all but the first, and "Change" with its name |
| C5 | Deleting a specification | Only on its own page, after a question, back to the category; one with values stays, with the API's sentence |
| C6 | A new specification | Three questions in boxes, a large choice of each kind with "This cannot be changed later.", the kind fixed when changing, and "What shoppers will see" on a product's page, in the filters (from and to for a number) and when compared, while it is typed |

### Brands

| Id | What | Expected |
|---|---|---|
| B1 | Adding a brand | In the box above the list; the page stays, says "boAt is added.", and the field is empty for the next one |
| B2 | The list | The name, the web address and "Rename" and "Delete" with the brand's name, on a laptop and a phone; deleting after a question, with "boAt is deleted." where the row was; a brand of a product stays, with the API's sentence; "No brand yet" with where to add one |
| B3 | A brand's own page | Renaming with its name to begin with, deleting after a question, and the API's sentence when it cannot go |

### Stock

| Id | What | Expected |
|---|---|---|
| T1 | The page of a version's stock | "Stock of Galaxy A56, Black", its code, its stock badge, the picture of the version, and "In the shop", "Held for orders" and "Can be sold" as large numbers, the signs between them hidden from a screen reader |
| T2 | "What happened?" | Two choices, "New units arrived" and "The number is wrong", pressed or not for a screen reader, and only the form of the one pressed |
| T3 | Receiving units | "Add the units" until a number is typed, then "Add 10 units" and "6 in the shop become 16."; the API's answer after |

### Low stock

| Id | What | Expected |
|---|---|---|
| L1 | The rule | On `bg-secondary`, "A version stands here when 3 or fewer can still be sold", the number strong, also when it is 0, and "Change this number" that opens the limit's form |
| L2 | The list | Each version with its picture, name and code, in the shop, held for orders, can be sold with its badge, and "Units arrived" with its name, leading to its stock page; the tabs "Fewest first" and "By name" |
| L3 | While every version is looked at | The title, and boxes under "Loading the versions that run low" |

### The colours and the build

| Id | What | Expected |
|---|---|---|
| K1 | `contrast.test.ts` | Every pair of the new pages is listed and passes, and none of them is white on teal |
| H1 | `addresses.test.ts` | Every page of these areas answers with its title, such as "Stock of Galaxy A56" and "Add a version", and `/admin/brands/new` is gone |

## Browser tests

Each runs on a phone, an iPhone and a laptop, against the whole shop in containers.
axe looks at each page, no page is wider than the screen, and nothing to press is below 44 pixels.

| Id | What | Expected |
|---|---|---|
| E1 | `products.spec.ts` | A product through the five steps, the step marked at each, the preview of the description, a version added on step 2, the parts on step 5, "Put it on sale", and a change of price. A second admin stops after step 1 and finds the draft among the drafts |
| E2 | `pictures.spec.ts` | "Still needed: a picture." on step 5, two pictures, "Earlier", on to the specifications, and "2 pictures" on step 5 |
| E3 | `categories.spec.ts` | The specifications first, a new one by its three questions with what shoppers see, "Change" with its name, the tax box, and deleting on the specification's page |
| E4 | `brands.spec.ts` | Adding in the box, renaming from the list, and deleting from the list with its sentence |
| E5 | `stock.spec.ts` | From the product's "Stock of Black" to its page, "What happened?", "Add 10 units", "The number is wrong", and back by where you are |
| E6 | `low-stock.spec.ts` | The rows on a laptop and the cards on a phone, "Units arrived" to the stock page, "Add 3 units", and the limit behind "Change this number" |
| E7 | Every other spec that opens these pages, such as `category-look.spec.ts` and `admin-frame.spec.ts` | It does what it did before |

They ran on this laptop on 2027-01-01, with photos of every page on a phone and a laptop, taken one at a time.
**They found five things that no component test had:**

- The tab "All" was 41 pixels wide, below 44. Every tab is at least 44 wide now, and P2 reads it.
- The hint of the limit was quiet grey on the sage box, below 4.5 to 1. The contrast test reads one list of classes at a time, so it cannot see a field's hint inside a box of another colour. The form stands on white now, and L1 reads it.
- On a phone the three numbers of the stock stood in a row that wraps, and the equals sign hung out of the box at the start of the second row. They stand one under the other on a phone now, and T1 reads it.
- The sage box of the low stock had empty room under "Change this number" while its form was shut, from a margin that `space-y` gives even to a shut form.
- E4 looked for a brand by words that screen readers also hear, and by the word Name, which the box "Rename it" also holds. It looks for the link and the field exactly now.

## Planted mistakes

Each mistake was planted alone in a throw-away copy, and the tests above ran against it.

| Where | Mistakes | Noticed |
|---|---|---|
| The API (`m426.py`) | 10 | 10 |
| The website (`w426.py`) | 103 | 103 |

The copy without a mistake passed every test.

**21 of the website's were not noticed at first, and are now:**

- Which screen shows what: the table on a phone too, the cards on a laptop too, a card that leads only from its name, the cards without their pictures, one category inside not set in, and the low stock without its pictures. P1, C1 and L2 now read the classes `lg:table`, `lg:hidden`, `before:absolute` and `pl-14`, and count the pictures of the table and of the cards.
- One in the words of many: one product on sale, one category inside, and one brand. C3 and B2 have a test with exactly one each.
- Words that a test did not read: the law's box under another title, "Main picture" on every picture, the state beside the title, "Compare", "from and to" for a number, the cards' numbers of a category, a brand's address on a phone, the title of each form of the stock, the signs between its numbers, and the version in its title.
- The next step of a draft leading to step 1, and its box not set off: S8 had only a draft that missed something of step 1, which hid the first; it now has one that misses only a picture, and reads the box's border.

The API's mistakes: the list of products with the last picture or none, a version with a picture of another, its own not first, or always the first, no files of any picture or the first one's for all, either list without its picture, and a thumbnail with words of its own.

The website's mistakes: in the steps, each step done too soon, "Check and sell" leading to the last missing step, a step's page one too far, the steps for a product on sale, "Save and stop here" going on or to every product, the onward words, the step now in white on teal, unmarked or a link, a done step without its tick or not heard, the phone's step counted from 0, step 2 going on to step 4, offered for a product on sale or always asking for the first, the main picture on every picture, "Earlier" on the first, "Later" moving earlier, the description's preview and the law's box; in "Check and sell", "Put it on sale" while something is missing, the next step leading to step 1 or not set off, a part done heard as to do, the specifications counted wrong, and a draft shown as a product on sale; on a product's page, the versions' box, "See it in the shop" for one not sold, the box of one not sold, the state beside the title, "Change" and "Stock" without their version, and out of stock said low; in the products, a tab that loses the search or keeps the page, "All" marked with a state chosen, the drafts tab lost, the pictures, a card that leads only from its name, the table and the cards on the wrong screen, a tab not marked, and a thumbnail with words; in the categories, the numbers without the shop's list, counted wrongly at the top or inside, a failed list that breaks the page or has no warning, a face named wrongly or shown while nothing is on sale, one inside not set in or without its top, a card without its numbers, one product in the words of many, where one stands, the specifications after the boxes, the headings, "Compare" and "Read it" lost, "Move up" on the first or without its name, "Change" without its name, the kind that can be changed, its hint, and the preview's heading, filters, comparison and versions; in the brands, one added that leaves the page, keeps its name in the field or has no news, "Rename" without its brand, one brand in the words of many, a deletion without news, and the address lost on a phone; in the stock, the button without its number, the stock after counted twice, a choice not pressed, both forms, a form before the question, a choice without its title, units typed with a letter, a sign not hidden, "can be sold" as the units in the shop, and the title and line; in the low stock, the limit not strong, its button's words, "Units arrived" without its version or leading back, and the picture and code lost.

## What is not tested here, and why

- **The new parts 1, 4 and 6.** Each has its own ticket (#460, #461 and #462) and its own tests.
- **The new parts 2, 3, 5 and 7.** The owner said no or not at launch, and nothing of them is built.
- **The pages of #428.** Their own build gives them the look.
