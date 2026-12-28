# E16-01 A shopper who received a product reviews it

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-27), in `api/review/` (who may review, the reviews and their addresses), `api/order/` (the lines of a delivered order), `api/catalog/` (the product of a version, and news for a product's page), `api/app/` (reviews in the copy of a shopper's data and in a deletion) and `web/` (the part "Reviews" of a product's page).**
Ticket: #160 (E16-01), part of epic #26.
Test plan: [../test/issue-160-verified-reviews.md](../test/issue-160-verified-reviews.md)

## Words used below

- **Review:** a shopper's stars from 1 to 5, a title and a text about one product.
- **Verified purchase:** the shop knows that the person who wrote the review received the product, because one of their orders with it was marked delivered.
- **Purchase row:** a row of `review.purchases` that says "this account received this product with that order". Only such a row lets somebody write a review.
- **Moderation:** an admin reads a review before anybody else may see it. It is #161's.
- **Event:** a note such as "this order was delivered" that one service writes into the database together with its change, and that others act on afterwards. It may come twice, so acting on it twice must change nothing more.
- **Listener:** the piece of code that acts on an event.
- **Foreign key:** a rule of the database that a row may only point at a row that exists, here a review at its purchase row.
- **Kept answer:** an answer of the API that the website keeps and shows to every visitor, until the API says that it is old, or after 5 minutes.
- **Structured data:** a few lines on a page in the words of schema.org, which search engines read. Stars there are a claim, as on the page.
- **IDOR:** Insecure Direct Object Reference, reaching somebody else's data by changing a number in an address.
- **`app`:** the program that starts every service and answers what belongs to no single one.

## Why

A shopper decides with what others who bought the thing say.
The first version invented reviews and showed 4.5 stars for products that nobody had rated (legacy audit, section 4).
The consumer rules for shops online and the guidelines of the CCPA, India's Central Consumer Protection Authority, on dark patterns forbid fake reviews and ratings (compliance.md, sections 2 and 4).
So only somebody who received the product may write one, nobody sees it before an admin read it, and a product without published reviews shows no stars at all.

## What was already decided before this document

- Services call each other only through their interfaces, and Rule 7 says which may call which: review may depend on order, catalog, notification and audit (owner, 2026-09-13 and 2026-12-19). So review cannot ask identity, and cannot hear identity's `AccountDeleted`.
- The store's colours, fonts and theme do not change (owner, 2026-09-13).
- No invented number, counter or review anywhere (compliance.md, design system).
- The owner said on 2026-12-19 and 2026-12-20 to settle smaller questions with the recommended option. The eight questions of the ticket are such: none is about money, an account of the owner or something that cannot be undone, and each is written down as a delegated choice of 2026-12-27 in [../../platform/decisions.md](../../platform/decisions.md).

## The change in one paragraph

When order marks an order delivered, review notes each of its products as received by its shopper.
On the product's page, that shopper finds "Write a review": stars, a title, a text, and the name that others will see.
The review waits for an admin and is shown to nobody else, and the shopper sees it on the page with "Waiting to be checked".
They may change it, which makes it wait again, or delete it.
Everybody else sees only published reviews, and until #161 lets an admin publish one, every product says "No reviews yet" and shows no stars.
A shopper who deletes their account takes their reviews along, and their copy of their data names them.

## The answers to the ticket's questions

Each is a delegated choice of 2026-12-27.

| Question | Built | Also possible |
|---|---|---|
| What counts as bought | An order with the product was marked delivered (`OrderDelivered`) | Paid, or shipped: then somebody could review what never reached them |
| A return | The right and the review stay | Take the review away: a shopper who sent a bad product back has the most useful review of all |
| How long after delivery | Any time | A window of days: it would hide the reviews of things that broke after a year |
| What a review holds | Stars from 1 to 5, a title of up to 100 letters and a text of up to 2,000, all three needed | Stars alone: no admin could tell a real one from a planted one. Photos: shoppers may not upload files today (E09-04) |
| Change or delete | Both, at any time. A change waits for an admin again, and is hidden meanwhile | Stars only, or no change: a shopper must be able to correct what they wrote |
| The name shown | What the shopper writes into "Shown as", up to 40 letters, filled in with the first word of their account's name | The account's name itself: review may not ask identity (Rule 7), and somebody may not want their surname on a page |
| Order of reviews | Newest published first | Highest or lowest stars first: either order hides the other side |
| Versions | One review per product for all its versions, and it names the version bought, such as "Black, 8 GB" | One per version: the same phone in two colours would split its reviews |
| An email that asks for a review | None | An email after delivery: that is marketing and needs the consent of #168 |

## Who may write a review

Only somebody who received the product, and each person once.
Both are rules of the database, so that no later way into the code can forget them.

1. Order publishes `OrderDelivered` with the order's id, once for each delivery.
2. Review's listener `review.note_delivery` asks order for the order's lines (`DeliveredLinesApi`), and catalog for the product of each version (`CatalogApi.productsOf`).
3. It writes one purchase row for each line: the account, the product, the order, the version and the version's name.
   A second delivery of the same event writes nothing more, because each line of an order is there at most once (`ON CONFLICT DO NOTHING`).
4. A review points at one purchase row of its writer by a foreign key, which names the account and the product too.
   So a review for which no delivery of that product to that person is known cannot be saved, also by a mistake in the code.
5. `UNIQUE (user_id, product_id)` lets each person write one review of each product. Two at the same moment: the second hears `already_reviewed`.

Order answers only for an order that reached `DELIVERED`, so a made-up event teaches review nothing.
A version whose product catalog does not know is left out: catalog never deletes a product that was on sale.
Orders delivered before this release are not brought over: the shop has not opened yet.

**Admins write no reviews.**
An admin works for the shop, and a review by the shop of its own goods is not independent.
Writing, changing and deleting one's own review are for the role `CUSTOMER` only, and an admin hears `forbidden`.
Reading it answers an admin too, with `reviewer: false` and nothing else, so the page of a product that an admin opens asks nothing that is refused.
A refusal there would stand in the browser's console of every admin who looks at a product, and the browser tests refuse any such line.

## What a review holds, and how it moves

| Field | Rule |
|---|---|
| Stars | A whole number from 1 to 5 |
| Title | 1 to 100 letters, on one line |
| Text | 1 to 2,000 letters. Line breaks stay, and at most one empty line follows another |
| Shown as | 1 to 40 letters, on one line |
| Version | The name of the version of the purchase, as the order names it. Empty for a product with one version |

Spaces at the ends, invisible control signs and runs of spaces go before the rules are checked, as in every other form.
Nothing else changes in the text, and it is shown as text: HTML or a script in it is only letters.

```mermaid
stateDiagram-v2
  [*] --> PENDING: written
  PENDING --> PUBLISHED: an admin publishes it (#161)
  PENDING --> REJECTED: an admin rejects it (#161)
  PUBLISHED --> PENDING: its writer changes it
  REJECTED --> PENDING: its writer changes it
  PENDING --> [*]: deleted
  PUBLISHED --> [*]: deleted
  REJECTED --> [*]: deleted
```

Only `PUBLISHED` reviews are shown or counted.
A change of any field takes a review back to `PENDING`, also from `PUBLISHED`, so an admin reads what the page would show.

## The addresses of the API

Review has its own prefix, `/api/v1/reviews`, because no two services share one: the planned `/api/v1/products/{slug}/reviews` would sit inside catalog's.
The product is named by its id, which the product's page knows.

| Address | Who | What |
|---|---|---|
| `GET /api/v1/reviews?product={id}&cursor=` | everybody | The summary and 10 published reviews, the newest first, and the cursor of the next 10. Kept by the website |
| `GET /api/v1/reviews/mine/{product}` | a shopper | Whether they received the product, and their own review with its status, or null |
| `POST /api/v1/reviews/mine/{product}` | a shopper | Writes their review. 201 with it |
| `PUT /api/v1/reviews/mine/{product}` | a shopper | Changes it, which makes it wait again. 200 with it |
| `DELETE /api/v1/reviews/mine/{product}` | a shopper | Deletes it. 204, also when there was none, so a second press does no harm |

No address names a review or an account: the account comes from the session, as for the wishlist.
So nobody can reach another's review by changing a number in an address, and a test tries it.

**The summary.**
`summary` is null when the product has no published review, and the page then shows no stars, no "0.0" and no count.
Otherwise it holds the count, the average in whole tenths (43 is 4.3, rounded half up), and the count for each number of stars.
It is counted from the published reviews with each question, because a few published reviews of one product are counted in a moment.
No `review.rating_summaries` table, so two admins who publish at the same moment can never leave a wrong count (#161).

**A published review shows** its stars, title, text, the name it is shown as, the version bought, "Verified purchase" and the day it was published.
Never the account, never the order.

**Refusals.**

| Case | Answer |
|---|---|
| Not signed in | 401 `unauthenticated` |
| An admin who writes, changes or deletes | 403 `forbidden` |
| No delivery of the product to this shopper is known, also for a product that does not exist | 409 `not_received` |
| A second review of the product | 409 `already_reviewed` |
| A change of a review that does not exist | 404 `review_not_found` |
| Stars outside 1 to 5, a field empty or too long | 400 `validation_failed` with the field |
| A cursor that is not one of ours | 400 `validation_failed` |

`not_received` tells a shopper only about their own orders.
A stranger who asks for the reviews of an id that is no product gets an empty list, as for a product without reviews, and learns nothing.

## The website hears of it

The page keeps the answer of `GET /api/v1/reviews` under the tag of the product's page, `product:<slug>`, as it keeps the product.
When a published review disappears or changes, review publishes catalog's event `ProductPageOutdated` with the product's id, in the same transaction as the change.
Catalog's listener `catalog.product_page_outdated` finds the product's address and tells the website, as it does for a new price.
It is the way of audit's `AuditEntry`: an event that belongs to the service that acts on it.
Rule 7 allows it, because review may depend on catalog.
#161 publishes the same event when an admin publishes, rejects or takes down a review.

A review that waits changes nothing on the page for others, so writing one tells the website nothing.

## A shopper deletes their account

Review may not hear identity's `AccountDeleted` (Rule 7), and `app` may hear everything.
So `app`'s listener `app.reviews_of_deleted_account` asks review to forget the account (`LeavingReviewersApi.forget`).
Review deletes the account's purchase rows, and the foreign key deletes their reviews with them, in one transaction.
When one of them was published, the page of its product hears it.

A review that is written in the same moment cannot stay behind.
Saving it holds the purchase row it points at, so the deletion waits for it and then deletes it too.
A review that comes after the deletion finds no purchase row, and is refused.
A second delivery of the event finds nothing, and changes nothing.

The page `/account/delete` and the last email name reviews among what goes.

## A shopper's copy of their data

The copy of #166 gets a part `reviews`: each review with its product's name and brand from catalog, the version, the stars, the title, the text, the name shown, the status and its dates, the newest first.
Which products the shopper received is in the part `orders` already.

## In the database

Schema `review`, created by Flyway, owned by `pk_migrator`, with `pk_app` allowed to read and change rows.

```sql
CREATE TABLE review.purchases (
    order_id     uuid        NOT NULL,
    sku_id       uuid        NOT NULL,
    user_id      uuid        NOT NULL,
    product_id   uuid        NOT NULL,
    version      text        NOT NULL,
    delivered_at timestamptz NOT NULL,
    CONSTRAINT purchases_pk PRIMARY KEY (order_id, sku_id),
    CONSTRAINT purchases_of_a_reviewer_uq UNIQUE (order_id, sku_id, user_id, product_id)
);

CREATE TABLE review.reviews (
    id           uuid        PRIMARY KEY DEFAULT uuidv7(),
    user_id      uuid        NOT NULL,
    product_id   uuid        NOT NULL,
    order_id     uuid        NOT NULL,
    sku_id       uuid        NOT NULL,
    rating       smallint    NOT NULL CHECK (rating BETWEEN 1 AND 5),
    title, body, shown_as    text with length rules,
    status       text        NOT NULL CHECK (status IN ('PENDING', 'PUBLISHED', 'REJECTED')),
    written_at, changed_at, published_at timestamptz,
    CONSTRAINT reviews_user_product_uq UNIQUE (user_id, product_id),
    CONSTRAINT reviews_purchase_fk FOREIGN KEY (order_id, sku_id, user_id, product_id)
        REFERENCES review.purchases (order_id, sku_id, user_id, product_id) ON DELETE CASCADE
);
```

- `published_at` is set exactly while the status is `PUBLISHED`, a rule of the table.
- An index over the published reviews of a product, the newest first, serves the page and its cursor.
- No foreign key leaves the schema: orders and products are other services'.

## The website

On a product's page, below the details, a part "Reviews".

- **The summary and the list** come with the page from the kept answer, for everybody alike, without a cookie, so the page stays one for everybody.
  No published review: "No reviews yet." and no stars.
  When the API cannot answer, the page opens anyway and says that the reviews could not be loaded.
  "Show more reviews" asks for the next 10 in the browser.
- **One's own review** is a small part that the browser fills in after the page came, as the heart of the wishlist is.
  A stranger reads "Bought this here? Sign in to write a review."
  A shopper who received the product gets "Write a review", and one who did not reads that only shoppers who received it can review it.
  Their own review shows with its status: "Waiting to be checked", "Published" or "Not published", with "Change" and "Delete".
- **Stars** are five choices of one question in the form, each with its number for a screen reader, and they show as filled stars with the number in words beside them: never stars alone.
- **Structured data** gets `aggregateRating` only when the summary is not null, from the same answer as the page.
- The form follows every rule of the shop's forms: each mistake under its field from the code of the API, 44 pixels for everything one presses, and nothing in the browser's storage.

Stars on the cards of lists and search came with #396 ([issue-396-stars-on-cards.md](issue-396-stars-on-cards.md)): until #161 they would have shown nothing anywhere.

## Logs, reports and the audit log

- The text, the title and the name shown never go into a log, an event or the audit log: they are what a person typed.
- One line `review_written`, `review_changed` or `review_deleted` with the review's id and the product's.
- A shopper's own changes write no audit entry, as for their wishlist. #161's admins write one with every change.

## What this leaves to others

- #161: the queue of an admin, publishing, rejecting and taking down, and `ProductPageOutdated` with each.
- #396: stars on product cards, with one question for many products at once. **Done (2026-12-28).**
- An email that asks for a review waits for #168's consent to marketing.

## See also (do not follow recursively)

- [../../services/review/README.md](../../services/review/README.md) - the review service
- [../../product/compliance.md](../../product/compliance.md) - sections 2 and 4, no fake reviews
- [issue-167-account-deletion.md](issue-167-account-deletion.md) - what a deletion takes along
- [issue-166-account-data-export.md](issue-166-account-data-export.md) - the copy of a shopper's data
