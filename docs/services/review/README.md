# review

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: writing reviews BUILT (2026-12-27, #160); moderation BUILT (2026-12-27, #161); stars for the cards of lists BUILT (2026-12-28, #396).**
Designs: [../../design/low-level/issue-160-verified-reviews.md](../../design/low-level/issue-160-verified-reviews.md), [../../design/low-level/issue-161-review-moderation.md](../../design/low-level/issue-161-review-moderation.md) and [../../design/low-level/issue-396-stars-on-cards.md](../../design/low-level/issue-396-stars-on-cards.md)

## Owns

Product reviews from verified buyers, moderation, and per-product rating summaries.
Schema: `review`.

## Promises

- Only a shopper who received the product can review it, one review per product per shopper. The database refuses a review without a delivery of that product to that person.
- Admins write no reviews: a review by the shop of its own goods is not independent.
- Reviews are published after an admin read them (#161). A changed review waits again.
- An admin who does not publish a review, or takes one down, chooses one of four fixed reasons about its words. Few stars or a complaint are never one. The shopper reads the reason.
- An admin never changes a review's words.
- Every decision of an admin writes an audit entry that names them, and is refused when the review changed since they read it.
- Rating summaries count only published reviews, and are counted with each question, so they are never out of date.
- No review, rating or rating breakdown is ever invented; a product with no published reviews shows none (the first version showed fake ones).
- Structured data for search engines includes a rating only when real published reviews exist.
- A deleted account takes its reviews along.

## Interface

- `LeavingReviewersApi.forget(UserId)`: deletes what review knows of an account. `app` calls it when identity deletes one.
- `ReviewDataApi.reviewsOf(UserId)`: the shopper's reviews for the copy of their data (#166).

## Endpoints

- `GET /api/v1/reviews?product={id}&cursor=` for everybody: the summary and published reviews, the newest first, 10 at a time.
- `GET /api/v1/reviews/summaries?product={id}&product={id}` for everybody: the count and the average of up to 100 products in one question, for the cards of a list. A product without a published review is left out (#396).
- `GET`, `POST`, `PUT` and `DELETE /api/v1/reviews/mine/{product}` for shoppers: their own review of a product. An admin may only read it, which says `reviewer: false`.
- `GET /api/v1/admin/reviews` and `GET /api/v1/admin/reviews/{id}` for admins: the queue and every review, with filters, and one review.
- `PUT /api/v1/admin/reviews/{id}/publication` and `PUT /api/v1/admin/reviews/{id}/rejection` for admins: publish, or do not publish with a reason, which takes a published review down.

## Events

- Consumes order's `OrderDelivered` (listener `review.note_delivery`), and asks order for the lines and catalog for their products.
- Publishes catalog's `ProductPageOutdated` when what everybody reads changes: a published review changes or goes, or an admin publishes or takes one down, so the product's page is fresh.
- Publishes audit's `AuditEntry` with each decision of an admin.
- No `ReviewPublished`: nothing needs it (delegated choice, 2026-12-27).

## Refuses

- Reviews from shoppers who have not received the product: `not_received`.
- A second review of the same product by the same shopper: `already_reviewed`.
- Ratings outside 1 to 5, and empty or too long fields: `validation_failed`.
- A decision about words that the shopper changed since the admin read them: `review_changed`.
- A decision after another admin's: `review_decided`.

## See also (do not follow recursively)

- [../../product/compliance.md](../../product/compliance.md) - why fake reviews are a legal problem
