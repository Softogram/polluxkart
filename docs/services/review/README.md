# review

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: writing reviews BUILT (2026-12-27, #160); moderation is #161's.**
Design: [../../design/low-level/issue-160-verified-reviews.md](../../design/low-level/issue-160-verified-reviews.md)

## Owns

Product reviews from verified buyers, moderation, and per-product rating summaries.
Schema: `review`.

## Promises

- Only a shopper who received the product can review it, one review per product per shopper. The database refuses a review without a delivery of that product to that person.
- Admins write no reviews: a review by the shop of its own goods is not independent.
- Reviews are published after moderation (#161). A changed review waits again.
- Rating summaries count only published reviews, and are counted with each question, so they are never out of date.
- No review, rating or rating breakdown is ever invented; a product with no published reviews shows none (the first version showed fake ones).
- Structured data for search engines includes a rating only when real published reviews exist.
- A deleted account takes its reviews along.

## Interface

- `LeavingReviewersApi.forget(UserId)`: deletes what review knows of an account. `app` calls it when identity deletes one.
- `ReviewDataApi.reviewsOf(UserId)`: the shopper's reviews for the copy of their data (#166).
- Planned: rating summaries for many products at once, for stars on product cards (#396).

## Endpoints

- `GET /api/v1/reviews?product={id}&cursor=` for everybody: the summary and published reviews, the newest first, 10 at a time.
- `GET`, `POST`, `PUT` and `DELETE /api/v1/reviews/mine/{product}` for shoppers: their own review of a product. An admin may only read it, which says `reviewer: false`.
- Admin, planned: moderation under `/api/v1/admin/reviews/**` (#161).

## Events

- Consumes order's `OrderDelivered` (listener `review.note_delivery`), and asks order for the lines and catalog for their products.
- Publishes catalog's `ProductPageOutdated` when a published review changes or goes, so the product's page is fresh.
- Planned: `ReviewPublished` (#161).

## Refuses

- Reviews from shoppers who have not received the product: `not_received`.
- A second review of the same product by the same shopper: `already_reviewed`.
- Ratings outside 1 to 5, and empty or too long fields: `validation_failed`.

## See also (do not follow recursively)

- [../../product/compliance.md](../../product/compliance.md) - why fake reviews are a legal problem
