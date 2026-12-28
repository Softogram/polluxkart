# E16-02 An admin publishes or rejects a review

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-27), in `api/review/` (the queue, the decisions and their rules in the database), `api/audit/` (three actions and two fields), `api/app/` (the reason in a shopper's copy of their data) and `web/` (the area "Reviews" of admin, a tile on the dashboard, and the reason on a product's page).**
Ticket: #161 (E16-02), part of epic #26.
Test plan: [../test/issue-161-review-moderation.md](../test/issue-161-review-moderation.md)

## Words used below

- **Moderation:** an admin reads a review and decides whether everybody may read it.
- **Queue:** the reviews that wait for an admin, the one that waited longest first.
- **Publish:** let everybody read a review on its product's page, where it counts in the stars.
- **Reject:** decide that a review that waits stays unpublished, with a reason.
- **Take down:** reject a review that was published, so that it leaves the page.
- **Reason:** one of four fixed causes for not publishing a review. An admin chooses one and types nothing.
- **Revision:** a number of the review that grows by one each time the shopper changes the words. An admin's decision names the revision that they read.
- **Conditional update:** one statement that changes a row only when it still is as the request says, such as "publish this review if it still waits and still has revision 2". Two admins at once take turns on the row, and the second finds it changed.
- **Audit entry:** a line in the shop's history of changes that says who did what to which thing and when. Nobody can change or delete it.
- **Event:** a note that one service writes into the database together with its change, and that others act on afterwards.
- **Kept answer:** an answer of the API that the website keeps and shows to every visitor, until the API says that it is old.

## Why

Since #160 every review waits, and nobody can publish one, so every product still says "No reviews yet".
The shop needs a person to read each review before it stands on a page, because a shopper can type a phone number, an insult or an advert.
But the person who decides can also hide what the shop does not like to read.
The consumer rules for shops online and the guidelines of the CCPA, India's Central Consumer Protection Authority, forbid manipulating reviews (compliance.md, section 2).
BIS IS 19000:2022, India's standard for online consumer reviews, asks a shop to moderate good and bad reviews alike, by rules written down in advance, and to tell the author when a review is not published.
So an admin can only choose a reason from a short list that speaks of words, never of stars or opinion, the shopper sees the reason, and every decision is in the history of changes with the admin's name.

## What was already decided before this document

- Every review waits for an admin, also a change of a published one (#160, delegated choice of 2026-12-27).
- The summary of a product is counted from its published reviews with each question, so two admins who publish at once cannot make it wrong (#160).
- Review tells catalog with `ProductPageOutdated` when a published review changes or goes, and catalog tells the website (#160).
- Every admin address is under `/api/v1/admin/**`, for an admin who has entered the code of their authenticator app.
- Every change by an admin writes an audit entry in the same transaction (E08-04, #104).
- The store's colours, fonts and theme do not change (owner, 2026-09-13).
- The owner said on 2026-12-19 and 2026-12-20 to settle smaller questions with the recommended option.
  The questions of the ticket are such: none is about money, an account of the owner or something that cannot be undone, and each is written down as a delegated choice of 2026-12-27 in [../../platform/decisions.md](../../platform/decisions.md).

## The change in one paragraph

Admins get an area "Reviews": the queue of reviews that wait, the one that waited longest first, and every published and unpublished review with a filter.
On the page of one review, an admin publishes it with one press, or chooses "Do not publish" and one of four reasons.
A published review can be taken down with a reason, and an unpublished one can be published after all.
Each decision changes the review only if it is still as the admin read it, writes an audit entry that names the admin, and tells the product's page when what everybody sees changed.
The shopper sees "Not published" and the reason beside their review, and can change the words, which makes it wait again.
The dashboard of admin counts the reviews that wait.

## The answers to the ticket's questions

Each is a delegated choice of 2026-12-27.

| Question | Built | Also possible |
|---|---|---|
| Which reviews wait | Every one, and every change of one, as #160 built it | Publish at once and check afterwards: an insult or a phone number would stand on the page meanwhile |
| Why a review may be refused | Four fixed reasons, about the words only: abusive words, personal details, not about this product, advertising or a link | A reason typed by the admin, which could quote the review or name a person, and could say "negative". Few stars or a complaint are never a reason |
| What the shopper learns | "Not published" and the reason, beside their review on the product's page, and in the copy of their data | An email: it would be the shop's first email about reviews, and can come later with the review of every email (#174) |
| May an admin change the words | No | Yes: then the review would no longer say what the shopper wrote, and a correction would be the shop's words under the shopper's name |
| Taking a published review down | Yes, with a reason from the same list, and it leaves the page at once | No: an admin could not remove a phone number that slipped through |
| Undoing a decision | A review that was not published can be published after all, and its reason changed | Only the shopper's change: an admin's mistake would hide an honest review until the shopper noticed |
| Who decided | Kept with the review, shown on its page, and in the history of changes | Only in the history of changes |
| A count on the dashboard | "Reviews waiting", with the oldest one's day | A ticket of its own |

## The reasons

The list is closed: the database refuses any other value, and adding one is a change of this document.

| Reason | What the admin reads | What the shopper reads after "Not published." |
|---|---|---|
| `ABUSIVE` | Abusive, hateful or obscene words | It has abusive, hateful or obscene words. |
| `PERSONAL_DETAILS` | Personal details, such as a phone number, an email or an address | It has personal details, such as a phone number, an email or an address. |
| `NOT_ABOUT_THE_PRODUCT` | Not about this product | It is not about this product. |
| `ADVERTISING` | Advertising, or a link | It advertises something, or has a link. |

The dialog says under the choice: "Few stars, a complaint or a bad word about the shop, the delivery or the price are not a reason. Publish those."
The shopper's form says before they write: "Every review is read before it is published, good or bad. A review is not published only when it has abusive words, personal details, advertising or a link, or when it is not about this product."
So the rules are written down where the shopper writes, as IS 19000 asks.

## How a review moves

| From | To | Who | Audit action | The product's page hears it |
|---|---|---|---|---|
| Waiting | Published | An admin publishes | `REVIEW_PUBLISHED` | Yes |
| Waiting | Not published | An admin rejects, with a reason | `REVIEW_REJECTED` | No: nobody saw it |
| Published | Not published | An admin takes it down, with a reason | `REVIEW_TAKEN_DOWN` | Yes |
| Not published | Published | An admin publishes it after all | `REVIEW_PUBLISHED` | Yes |
| Not published | Not published | An admin chooses another reason | `REVIEW_REJECTED` | No |
| Any | Waiting | The shopper changes the words (#160) | None: a shopper's own changes write none | When it was published |

- A change by the shopper raises the revision by one, and clears the reason, who decided and when.
- A shopper who deletes their review or their account takes it away whatever its status (#160, #167).
- The history of changes keeps the entries of a review that is gone. Their link then leads to a page that says the review is gone.

## The addresses of the API

All under `/api/v1/admin/reviews`, for admins only.
Customers get 403 and strangers 401, as on every admin address.

| Address | What |
|---|---|
| `GET /api/v1/admin/reviews?status=&product=&sort=&page=&size=` | One page of the reviews that match, 20 unless asked otherwise, at most 100. `status` is `PENDING`, `PUBLISHED` or `REJECTED`, and every review without it. `product` is a product's id. `sort` is `OLDEST` (the default) or `NEWEST`, by when the shopper last wrote, and then by id |
| `GET /api/v1/admin/reviews/{id}` | One review, with its revision and who decided |
| `PUT /api/v1/admin/reviews/{id}/publication` | Publishes it. The body is `{ "from": "PENDING", "revision": 2 }`: the status and the revision that the admin read. 200 with the review as it is now |
| `PUT /api/v1/admin/reviews/{id}/rejection` | Does not publish it, or takes it down. The body is `{ "from": "PUBLISHED", "revision": 2, "reason": "PERSONAL_DETAILS" }`. 200 with the review as it is now |

Both decisions are `PUT`, because sending the same one twice ends in the same state and writes nothing more.

Each review in an answer holds its id, its product (id, name, brand and the last part of its page's address, or null when catalog no longer knows it), the version bought, the stars, title, text, name shown, status, reason, revision, when it was written and last changed, when it was published, and when and by which admin it was last decided.
It holds no account id, email or order of the shopper: an admin decides on the words, and the name shown is what everybody would read anyway.
Catalog names the products of one page in one question, outside any transaction.

| Case | Answer |
|---|---|
| A review that does not exist, or no longer | 404 `review_not_found` |
| The same decision again, such as a second press of "Publish" | 200 with the review, and nothing written: no audit entry, no news for the page |
| The shopper changed the words after the admin read them (the revision differs) | 409 `review_changed` |
| Another admin decided first (the status differs) | 409 `review_decided` |
| `from` that the decision cannot start from, such as publishing from `PUBLISHED`, or a reason that is not on the list | 400 `malformed_body`, because each body's list of words holds only the ones it takes |
| No reason for a rejection, or a revision below 1 | 400 `validation_failed` |

## Two at once

- The decision is one conditional update: `UPDATE ... WHERE id = :id AND status = :from AND revision = :revision`, returning the row before and after.
  PostgreSQL lets one statement change the row at a time, so a second decision waits, then finds the row changed, and changes nothing.
- When no row changed, review reads the row once more: gone is 404, already as asked is 200 without a write, another revision is `review_changed`, and anything else is `review_decided`.
- The audit entry and `ProductPageOutdated` are written in the same transaction as the change, so a decision that is undone by a failure leaves neither behind.
- A shopper who changes the review holds its row as #160 built it, so a decision and a change also take turns.

## In the database

A new migration of schema `review`, `V20261227180000__moderate_reviews.sql`:

```sql
ALTER TABLE review.reviews
    ADD COLUMN revision         integer NOT NULL DEFAULT 1 CHECK (revision >= 1),
    ADD COLUMN rejection_reason text CHECK (rejection_reason IN
                ('ABUSIVE', 'PERSONAL_DETAILS', 'NOT_ABOUT_THE_PRODUCT', 'ADVERTISING')),
    ADD COLUMN decided_at       timestamptz,
    ADD COLUMN decided_by       uuid,
    ADD CONSTRAINT reviews_reason_when CHECK ((status = 'REJECTED') = (rejection_reason IS NOT NULL)),
    ADD CONSTRAINT reviews_decided_when CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    ADD CONSTRAINT reviews_decided_by_whom CHECK ((decided_at IS NULL) = (decided_by IS NULL));
CREATE INDEX reviews_queue_idx ON review.reviews (status, changed_at, id);
```

- No admin decided any review before this migration, so one that a test or a laptop published or rejected by hand waits again, before the rules are added.
- `decided_by` is the admin's account id, as the audit entry names it. It points at no table outside the schema.
- The index serves the queue, the oldest first, and its count.

## The website

- **The area "Reviews"** in admin's list of areas: "Reviews from shoppers, to publish each one or say why not."
- **`/admin/reviews`** shows the reviews that wait unless the filters say otherwise: status (waiting, published, not published, every review) and order (the oldest first, the newest first), in the address, with the list's four states.
  A row shows the stars with their number in words, the title as a link to the review's page, a badge with the status in words, the product, the name shown, when it was sent, and the beginning of the text.
  "Only this product" filters the list by the product of a row, and the list then names the product with "Show every product".
- **`/admin/reviews/[id]`** shows the whole review as letters, never as HTML, with its line breaks, the product with links to its page in the shop and in admin, the version bought, and its status with who decided, when and why.
  A waiting review has "Publish" and "Do not publish".
  A published one has "Take down".
  One that is not published has "Publish" and "Change the reason".
  "Do not publish", "Take down" and "Change the reason" open a dialog that asks for the reason, with the sentence about what is never a reason.
  After a decision the page loads the review again and says what happened, also for a screen reader.
  A refusal `review_changed`, `review_decided` or `review_not_found` says why and loads the review again.
- **The dashboard** gets a tile "Reviews waiting": the count, linked to the queue, and the day of the oldest, or "No review waits to be checked."
  It stands in a part of the page of its own, so a slow review service never holds up the orders.
- **The product's page:** the shopper's own review that is not published says "Not published." and the reason in the shopper's words, and that a change is checked again.
  The form says the rules before anything is written: every review is read, good or bad, and only the four reasons keep one from being published.
- **The history of changes** gets the group "Reviews", words for the three actions and two fields, and "The review" as a link to its page.

## A shopper's copy of their data

The status of a review in the part `reviews` says the reason too, such as "not published: it has personal details, such as a phone number, an email or an address".

## Logs, reports and the audit log

- The text, the title and the name shown never go into a log, an event or the audit log, as in #160.
- One line `review_published`, `review_rejected` or `review_taken_down` with the review's id and the admin's, once the decision is saved, and none for a decision that changed nothing.
- The audit entry's subject is the review's id, with the status before and after, and the reason before and after when it changed.
  Both fields hold fixed words of the code only, never anything typed.

## What this leaves to others

- #396: stars on the cards of lists and search. **Done (2026-12-28).**
- An email to the shopper when their review is published or not, with the review of every email (#174).
- A page of the shop's rules for reviews, if the legal pages of #171 want one beside the sentence of the form.

## See also (do not follow recursively)

- [issue-160-verified-reviews.md](issue-160-verified-reviews.md) - who may write a review, and how it waits
- [../../services/review/README.md](../../services/review/README.md) - the review service
- [../../product/compliance.md](../../product/compliance.md) - section 2, no fake reviews
- [issue-163-admin-dashboard.md](issue-163-admin-dashboard.md) - the dashboard's tiles
