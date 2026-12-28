# E16-11 Stars and the number of reviews on product cards

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-28), in `api/review/` (the sums of many products in one question) and `web/` (the stars on the cards of every list, the search and the front page).**
Ticket: #396, part of epic #26.
Test plan: [../test/issue-396-stars-on-cards.md](../test/issue-396-stars-on-cards.md)

## Words used below

- **Card:** the small box of one product in a list, with its picture, its name and its price.
- **List:** a page with cards: a category, a brand, the search, and the newest products on the front page.
- **Published review:** a review that an admin read and let everybody see (#161).
- **Summary:** how many published reviews a product has, and the average of their stars.
- **Tenths:** an average as a whole number, so that nobody rounds twice: 43 is 4.3 stars.
- **Kept answer:** an answer of the API that the website keeps and shows to every visitor, for five minutes at most.
- **Tag:** a name that the website gives to a kept answer, such as `product:galaxy-a56`. The API says a tag, and the website forgets every answer that has it.
- **Event:** a note that one service writes into the database together with its change, and that others act on afterwards.
- **Screen reader:** a program that reads a page aloud, for somebody who cannot see it.

## Why

Since #161 a published review stands on the page of its product.
Somebody who looks at a list still sees nothing of it, and has to open each product to learn what others said.
Every online shop shows the stars on the card, and shoppers choose by them.
The same place is also where the first version of this shop lied: it showed 4.5 stars for products that nobody had reviewed.
Indian consumer rules forbid that ([compliance.md](../../product/compliance.md), section 4), so a star here must come from a published review or not be there.

## What was already decided before this document

- A summary is counted from the published reviews with each question. There is no table of summaries, which could be wrong after two admins decide at once (#160, delegated choice of 2026-12-27).
- Every review counts alike, also one of a single star (#161, delegated choice of 2026-12-27).
- Review may ask catalog, and catalog may not ask review ([service-boundaries.md](../high-level/service-boundaries.md)).
- When a published review changes or goes, review publishes the event `ProductPageOutdated`, and catalog tells the website the tag `product:<part of its address>` (#160).
- The number of questions that a page asks must not grow with the number of products (the skill `polluxkart-frontend`).
- The store's colours, fonts and theme do not change (owner, 2026-09-13).
- The owner said on 2026-12-19 and 2026-12-20 to settle smaller questions with the recommended option.

## The change in one paragraph

Review answers one question about up to 100 products at once: how many published reviews each has, and their average.
A product without one is not in the answer.
Each list of the website asks that question once, for exactly the products on it, and each card with an entry shows five stars, the average and the count under the name.
A card without an entry looks as it did before.
When a review is published or taken down, only the stars of the lists that show its product are asked again.

## The answers to the ticket's questions

Each is a delegated choice of 2026-12-28, also in [decisions.md](../../platform/decisions.md), "Stars on product cards".

**1. Who brings the stars to a list?** Review, in one question for all products of the page.

| Way | Judged |
|---|---|
| **The website asks review for all products of the page (built)** | Recommended by the ticket. One more question for each page, whatever its length, and each service keeps to its own data |
| Catalog's answer for a list carries the stars | Catalog may not ask review. It would need a copy of the sums, kept right by events: the table that #160 decided against |
| Each card asks for its own | 24 questions for a page of 24 products |

**2. Is a kept list still right when a review is published?** Yes: its stars are an answer of their own, kept under the tag of every product in it.

| Way | Judged |
|---|---|
| **The stars of a list have the tags of all its products (built)** | The news that exists already, `product:<...>`, reaches exactly the lists that show the product. The lists themselves stay kept, and catalog does not change |
| The news also names the lists: the category, those above it, the brand, the front page | The ticket's first recommendation. It works, but each review would make the website ask again for whole lists of products that did not change, and catalog would have to know what a review touches |
| The browser asks for the stars after the page is there | The cards jump when the stars arrive, a search engine does not see them, and every visit asks the database |

Next.js, the framework of the website, keeps up to 128 tags for one answer.
A question is about at most 100 products, so every tag fits.
A list shows 24 products at a time.

## Architecture

```mermaid
flowchart LR
  L[A list of the website] -->|1. products| C[catalog]
  L -->|2. sums of these products, once| R[review]
  A[An admin publishes or takes down] --> R
  R -->|ProductPageOutdated| C
  C -->|product: its address| L
```

## The API

`GET /api/v1/reviews/summaries?product={id}&product={id}` is open to everybody, as the reviews themselves are.

```json
{ "items": [{ "product": "0190a1b2-0000-7000-8000-00000000a560", "count": 12, "averageTenths": 43 }] }
```

- It takes 1 to 100 ids. None, more, or something that is no id is `validation_failed` with status 400, as for the stock of versions (#121).
- A product without a published review has no entry. So has an id that is no product: review does not ask catalog.
- There is never an entry with a count of 0, so nobody can mistake it for an average of nothing.
- A product that is named twice has one entry.
- The average is rounded as on the page of the product, by the same method (`ReviewText.averageInTenths`): 4.33 is 43, and 4.25 is 43 too.
- No name, no account and no text of a review is in it.

One question goes to the database, however many products there are:

```sql
SELECT product_id, count(*) AS count, sum(rating) AS total
  FROM review.reviews
 WHERE product_id IN (:products) AND status = 'PUBLISHED'
 GROUP BY product_id
 ORDER BY product_id
```

The index of published reviews by product, `reviews_published_idx` of #160, serves it: with 50,000 published reviews of 1,000 products, it took 0.5 milliseconds for 24 products and under 2 for 100.
There is no change of a table.

## The website

`ratingsOf(products, { isKept })` in `web/src/lib/reviews.ts` asks the question and gives the stars by the id of the product.

| Page | Its products | Its stars |
|---|---|---|
| The front page, a category or a brand without a filter | Kept under their own tag, as before | Kept under the tag of each product shown |
| A category or a brand with a filter or a further page, and the search | Asked anew for each visit | Asked anew too, without a cookie, with a limit of 3 seconds |

- An empty list asks nothing.
- `ProductList` and `ProductGrid` do not work without the stars: a list that forgot them would not compile.
- When review does not answer, the list opens without stars. Finding products matters more, and nothing wrong is shown. The refusal is not kept, so the next visitor's page asks again.

### On the card

The stars stand under the name and above the price, in one line of small letters: five stars, then `4.3 (12)`.

- The stars are filled to the nearest whole one, as on the page of the product, and the number beside them is exact.
- A screen reader does not read the stars or the short form. It says "4.3 out of 5, from 12 reviews", the sentence that stands on the page of the product.
- The colours are those of the stars on the page of the product. There is no new one.
- Without a published review there is nothing: no grey stars, no 0, and no "No reviews yet", which on every card of a new shop would only be noise.
- On a very narrow phone the number goes below the stars instead of over the edge.

A list still tells search engines nothing about stars.
Their rules want a rating on the page of the one product that it is about, where #160 put it.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A review waits, or was not published | It is not counted, and nothing is asked again |
| A review is published while a list is kept | The list asks for its stars again with the next visit, a moment later |
| The only review of a product is taken down, changed or deleted, or its account is | The card has no stars again, a moment later |
| The news gets lost | After five minutes the stars are asked again anyway |
| Two lists show the same products in the same order | They share one kept answer |
| Review does not answer, or answers with an error | The list opens without stars |
| Somebody asks for 100 made-up ids again and again | One small question for the database each time, and the API's limit for each visitor counts it |

## What later tickets must do

- A new page with cards takes `ProductGrid` and its stars from `ratingsOf`, once for all its products.
- **The wishlist and the comparison** have cards of their own kind and show no stars. The ticket names lists, the search and the front page; a later ticket can add them with the same question.
- **Sorting and filtering by stars** is not here. Catalog sorts, and does not know the stars.
