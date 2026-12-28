# Test plan: E16-11 Stars and the number of reviews on product cards

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-28).**
Ticket: #396.
Design: [../low-level/issue-396-stars-on-cards.md](../low-level/issue-396-stars-on-cards.md)

## Words used below

- **Card:** the small box of one product in a list.
- **Summary:** how many published reviews a product has, and the average of their stars in tenths: 43 is 4.3.
- **Kept answer:** an answer of the API that the website keeps and shows to every visitor, until the API names its **tag**, such as `product:galaxy-a56`.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Stand-in API:** a pretend API in the website's tests that answers what the test says and notes every call.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

## The three acceptance criteria of the ticket

| Criterion | Proven by |
|---|---|
| A page of products asks for its stars in one call, also with 100 products, and a test counts it | S3, R1, P1, K1 |
| A product without published reviews shows no star and no number | S2, C2, P1, B1 |
| A review that waits or was not published changes no card | S2, M1, B1 |

## The question (`ReviewSummariesTest`, Testcontainers)

| Id | Case | Expected |
|---|---|---|
| S1 | Products with 5, 4 and 4 stars, with 1 star, with 4 and 5, with 5, 5 and 4 (4.67), and with 5, 4, 4 and 4 (4.25); one product named twice; another with reviews that nobody asked about | 3 and 43, 1 and 10, 2 and 45, 3 and 47, 4 and 43; the one named twice has one entry; the other is not there; each entry has only the product, the count and the average |
| S2 | Products with only waiting reviews, only rejected ones, none, and an id that is no product; and waiting and rejected ones of 5 stars beside a published one of 1 star | None of the first four is in the answer, and the last stays at 1 and 10 |
| S3 | One product, and a hundred, each with a review | One statement for the database in both cases, and a hundred entries |
| S4 | No product, an empty one, one that is no id, and 101 | 400 `validation_failed` |
| S5 | A stranger, a shopper and an admin | The same answer, letter for letter |

`WhoMayCallWhatTest` has the address in its list of what everybody may call, and `OpenApiTest` compares the written description of the API.

## Through the admin's decisions (`ReviewModerationTest`, Testcontainers)

| Id | Case | Expected |
|---|---|---|
| M1 | A shopper's review of 1 star waits, is published, is taken down; another is rejected | No entry, then 1 and 10, then no entry; no entry |

## The website's question (`reviews.test.ts`, `review-words.test.ts`)

| Id | Case | Expected |
|---|---|---|
| R1 | 100 products of a kept list | One call with 100 ids, kept for five minutes under the tags of all 100 products, without a cookie |
| R2 | Two products, and an answer about one | Only that one has stars |
| R3 | A list that is not kept | Asked anew, with the visitor's address and the id of the visit, without their cookie |
| R4 | An empty list | No call |
| R5 | The API answers with an error, kept or not | No stars, and no failure |
| R6 | Something fails that is not about the API, such as what Next.js throws to steer how a page is built | It is passed on, and no question is sent |
| T1 | 1 review with 1.0, 12 with 4.3, and 1,23,456 with 5.0 | "1.0 (1)" and "1.0 out of 5, from 1 review", and so on, with numbers written as in India |

## The card (`ProductList.test.tsx`)

| Id | Case | Expected |
|---|---|---|
| C1 | A product with 12 reviews and 4.3 stars | Five stars, four of them filled, and "4.3 (12)" between the name and the price; a screen reader gets the whole sentence and neither the stars nor the short form |
| C2 | A product without an entry, also when another product has one | No star, no number, no word about reviews: the same card, letter for letter |
| C3 | Three products, the third with 1 star and the first with 4.5 | Each has its own stars, and the second none |

## The pages (`page.test.tsx` of the front page, a category, a brand and the search)

| Id | Case | Expected |
|---|---|---|
| P1 | Two products, the second with reviews; a category also with a filter; 1 product and 24 | Stars on the second card only, one call for both, and the same number of calls for any number of products |
| P2 | The API refuses the question about the stars | The page opens with its products and prices, and no star |

## The built website (`addresses.test.ts`)

| Id | Case | Expected |
|---|---|---|
| K1 | The front page, a category and a brand, kept; then the news `product:<another>`, then `product:<one of the list>` | No call; no call; one call for the stars and none for the products, then kept again for the next visitor |
| K2 | A category with a filter, and a search, visited twice | The stars asked twice, with the visitor's address and without a cookie |

## Real browsers (`reviews.spec.ts`)

| Id | Case | Expected |
|---|---|---|
| B1 | A stranger opens the brand's page and a search while a review of 1 star waits, after an admin published it, and after it was taken down | No star, then "1.0 (1)", then no star, on both; axe, the checker of accessibility, finds nothing |

## Tried by hand in the running shop

On 2026-12-28, with `make up`, at a phone's size and a laptop's, with eight products and made-up reviews that were written into the database by hand.
The first had one review of 1 star, the second 12 with 4.3, the third 1,234 with 5.0, and the fourth 7 with 2.4.
The fifth had reviews that wait, the sixth ones that were not published, and the last two none.

- The front page, the category, the category above it, the brand, the category sorted by price and the search showed the same: stars and numbers on the first four, and nothing about reviews on the others.
- The stars and the number took one line of 16 pixels under the name at both sizes. At a width of 320 pixels, "5.0 (1,234)" went below its stars, "4.3 (12)" stayed beside them, and nothing went over the edge.
- axe found nothing on any of these pages, and the program's log held no error.
- With 1,000 more products of 50 published reviews each, the database found the reviews by the index `reviews_published_idx`. It answered for 24 products in 0.5 milliseconds, and for 100 in 1.6 to 1.8.

Nothing in the shop changed because of it.

## Planted mistakes

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.

**The API: 14 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| Every review counts, a waiting one counts, a rejected one counts, few stars do not count | S1 to S3, M1 |
| Every product comes back, each product is a question of its own, the count is the total, the average in whole stars or the best stars | S1, S3 |
| 99 or 1,000 products allowed, no product allowed, only for shoppers who signed in | S3, S4, M1 |
| The average is cut, not rounded | S1 |

**One lived at first, and made a test sharper:** the average that is cut.
No product of S1 had an average where cutting and rounding differ, so S1 now has 4.67 and 4.25.

**The website: 32 mistakes, 31 noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| Only the first product asked about, a tag missing, the tag of the front page for all, a kept list that asks each time, a filtered list or a search that keeps its stars | R1, R3, P1, K1, K2 |
| A list that breaks without its stars, an empty list that asks, an error that is not about the API hidden | R4 to R6, P2 |
| 4.5 stars, empty stars or "No reviews yet" on a card without reviews, every card with the stars of the first, no stars on a list | C2, C3, P1 |
| Stars below the price, both forms read or seen, no sentence for a screen reader, one star too many, no count, numbers written as in America, a rounded sentence | C1, C3, T1 |

**One lived at first:** hiding an error that is not about the API. R6 is new because of it.
**One lives and does no harm:** the five stars without `aria-hidden` around them. Each star of the icon library hides itself from screen readers already, so nobody hears a difference.

## Not covered, and why

- The wishlist and the comparison: they show no stars (design, "What later tickets must do").
- Sorting and filtering by stars: out of the ticket's scope.
