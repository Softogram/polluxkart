# Test plan: E16-01 A shopper who received a product reviews it

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-27).**
Ticket: #160 (E16-01).
Design: [../low-level/issue-160-verified-reviews.md](../low-level/issue-160-verified-reviews.md)

## Words used below

- **Purchase row:** a row of `review.purchases`, "this account received this product with that order". Only such a row lets somebody write a review.
- **Event:** a note such as "this order was delivered", written into the database together with the change. Others act on it afterwards, and it may come twice.
- **Listener:** the piece of code that acts on an event.
- **Published by hand:** a test sets a review `PUBLISHED` in the database, as #161's admin will. Nothing in #160 can publish one.
- **IDOR:** reaching somebody else's data by changing a number in an address.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **axe:** a checker of accessibility that every browser test runs on each page through `look()`.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

## The text of a review (`ReviewTextTest`, a unit test)

| Id | Case | Expected |
|---|---|---|
| T1 | Spaces at the ends, tabs, control signs, three empty lines in a row | Gone, and at most one empty line between paragraphs |
| T2 | A title or a name with a line break | One line |
| T3 | `<script>`, `&amp;`, emoji with joiners, Hindi | Exactly as typed |
| T4 | Averages: 4, 5 is 4.5; 5, 5, 4 is 4.7; 1, 2 is 1.5; 4, 4, 5 is 4.3 | Whole tenths, rounded half up |

## Who may review (`ReviewsTest`, Testcontainers)

| Id | Case | Expected |
|---|---|---|
| R1 | An order of cash shipped and marked delivered by the admin's address | One purchase row for its line, with the account, the product, the order, the version and its name; then `POST` of a review is 201 and the review waits |
| R2 | `OrderDelivered` delivered twice more, and once for an order that is only shipped | Still one purchase row, and none for the shipped one |
| R3 | A shopper who never ordered it, whose order is only shipped, or who asks for an id that is no product | 409 `not_received`, and nothing written |
| R4 | A second `POST` for the same product, also from a second order of it | 409 `already_reviewed`, one review |
| R5 | Two `POST`s at the same moment | One 201 and one 409 `already_reviewed` |
| R6 | A stranger, and an admin who received the product | 401 `unauthenticated`, 403 `forbidden` for a write, a change and a delete, nothing written; reading says `reviewer: false` and nothing of what they received |
| R7 | Stars 0 and 6, an empty title, a text of 2,001 letters, no name shown | 400 `validation_failed` naming each field |
| R8 | An order returned after its delivery | The right and the review stay |
| R9 | A row that points at no purchase, written into the table by hand | Refused by the database's foreign key |

## One's own review (`ReviewsTest`)

| Id | Case | Expected |
|---|---|---|
| M1 | `GET mine` before and after writing | First received and no review, then the review with `PENDING` and the version |
| M2 | `PUT` of a published review | Back to `PENDING`, not published any more, the page's news for its product |
| M3 | `PUT` with no review | 404 `review_not_found` |
| M4 | `DELETE`, twice | 204 both times, and the review is gone |
| M5 | Shopper B sends `PUT` and `DELETE` for the product that shopper A reviewed | B hears 404 `review_not_found` and 204, and A's review is unchanged, byte for byte (IDOR) |

## What everybody sees (`ReviewsTest`)

| Id | Case | Expected |
|---|---|---|
| P1 | A product with reviews that wait or were rejected | `summary` null and no items |
| P2 | Three reviews published by hand, with 5, 4 and 4 stars | Count 3, average 43, the counts per star, the newest first, with the name shown, the version and "verified", and no account or order |
| P3 | 23 published reviews | Pages of 10, 10 and 3, each once, without gaps; a cursor that is not ours is 400 |
| P4 | A published review whose writer deletes it, or changes it | Gone from the list, and catalog tells the website `product:<slug>` |
| P5 | Writing a review that waits | No news to the website |

## Deletion and the copy of one's data (`AccountDeletionTest`, `DataExportTest`)

| Id | Case | Expected |
|---|---|---|
| D1 | The test of the whole database (#167's D1) with a review of each of two shoppers | Hers and her purchase rows are gone, nothing in `review` names her, his stay, and her published review's page hears of it |
| D2 | `AccountDeleted` delivered twice | Nothing more changes |
| D3 | A review written while the account is deleted, both orders of the two | No review of a deleted account stays |
| E1 | #166's test of two shoppers, with a review of each | Each file holds its own review in the part `reviews` with the product's name, and nothing of the other's |

## The addresses (`WhoMayCallWhatTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | `GET /api/v1/reviews` | Open to everybody |
| A2 | The four addresses of `/api/v1/reviews/mine/{product}` | A stranger hears `unauthenticated`; an admin `forbidden` for `POST`, `PUT` and `DELETE`, and may read |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| W1 | `summary` null | "No reviews yet.", no star, no "0", and no `aggregateRating` |
| W2 | A summary and reviews | The average in words and as stars, the count, each star's count, each review with its name, version, "Verified purchase" and day |
| W3 | A title and a text with `<script>` and `<b>` | Shown as letters, no element made of them |
| W4 | The API fails | The page opens, says the reviews could not be loaded, and has no rating |
| W5 | "Show more reviews" | The next 10 below, and the button goes with the last page |
| W6 | A stranger, a shopper who did not receive it, an admin | The sentence for each, and no form |
| W7 | A shopper who received it writes one | The form with five stars, title, text and "Shown as" filled with the first word of their name; mistakes under their fields from the API's codes; then "Waiting to be checked" |
| W8 | Their own review: change and delete | The form with what it holds; delete asks once more; then "Write a review" again |
| W9 | The product's page | Still asks for the reviews with the tag `product:<slug>` and without a cookie |
| W10 | `explain` | A sentence for `not_received`, `already_reviewed` and `review_not_found` |

## In real browsers (`make ci-e2e`)

| Id | Case | Expected |
|---|---|---|
| B1 | An admin delivers a shopper's order and opens the product's page; the shopper writes a review with `<script>` in its title and text, sees it waiting, changes it and deletes it; a stranger sees "No reviews yet" all along | Every step as said, the admin reads that the shop's accounts write none and their browser logs no refusal, the script never runs, axe finds nothing, phone and computer sizes |

## Tried by hand in the running shop

On 2026-12-27, with `make up`, at a phone's size and a laptop's, and with made-up people only.
An admin delivered a shopper's order through the admin's addresses, and the page of its product then offered "Write a review".

- The empty form said "Please fill this in." under each of its four parts, and led to the first star.
- A title `<b>Charges fast</b>` stood there as those letters, and the text kept its empty line.
- The review then said "Waiting to be checked", and the list above it still said "No reviews yet."
- Twelve published reviews of another product, written into the database by hand, showed "2.9 out of 5, from 12 reviews", the count of each star, ten reviews, and two more after "Show more reviews", which then went. Search engines read the same 2.9 and 12.
- The program's log had five reviews written, three changed and three deleted, no word that anybody typed, and no error.

One thing changed because of it: the thanks after sending said the same sentence as the status below it, so it says "Thank you. Your review is saved." now.

## Planted mistakes

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.

**The API and its database: 31 mistakes, all noticed in the end.** Five more after GitHub's run, below.

| Mistakes, for example | Noticed by |
|---|---|
| Who may: anybody's delivery counts, a shipped order counts, a returned one no longer counts, an admin writes | R1, R3, R6, R8, M5, D2, A2 |
| One each: two reviews of one product, or a second without a refusal | R4 |
| The form: six stars, 2001 letters, a text that loses its lines, keeps empty lines or keeps control signs | R7, T1 to T3 |
| The purchase: no version, the moment of the delivery is now, a delivery told again breaks, no foreign key | R1, R2, R9 |
| What everybody sees: a waiting review counted or shown, a cursor without the id, a page of eleven, nothing for strangers, the average rounded down | P1 to P3, T4, A1 |
| Changes: a change stays published, the same words change it again, no news to the page after a change or a delete, catalog names another page | M2, M4, P4 |
| A deleted account: not forgotten, its purchases stay, a deleted purchase leaves its review, its pages are not told, the copy of its data leaves the reviews out | D1, D2, E1 |

**The website: 23 mistakes, all noticed.** Two more after GitHub's run, below.

| Mistakes, for example | Noticed by |
|---|---|
| The page: the answer kept under another tag, a failure that breaks the page, no reviews asked for | W4, W9, the page's tests |
| Made-up numbers: a rating for search engines without reviews, empty stars, an average rounded up, a whole average without its tenth | W1, W2 |
| A review read as HTML, or without its lines | W2, W3 |
| More reviews: no cursor, the new ones in place of the others, a button after the last, the focus left behind | W5 |
| One's own: an admin's refusal read as another, a stranger led back elsewhere, a form for who received nothing, no name to begin with, a delete without a question, a waiting review called published | W6 to W8 |
| The form: always five stars, a change sent as a new review, a title longer than the API takes, no focus on the stars | W7, W8 |

**One went unnoticed at first,** and made a test sharper: catalog telling the website another tag than the product's page.
P4 looked for that tag among all news for the website, and making the product had sent it already.
It counts that news before the delete now, and wants exactly one more.
R2 was made sharper before the second round: a delivery told again must end well, because a failed one leaves the table as it was and looks the same from there.

**GitHub's browser run found one more, and it was no planted one.**
An admin who opened the page of a product made the page ask for the admin's own review, the API refused, and the refusal stood in the browser's console, which every browser test refuses.
No test of this ticket had an admin open that page.
Reading one's own review now answers an admin with `reviewer: false`, and B1 has the admin open the page.
Five mistakes planted in that change, and two in the website, were each noticed: an admin called a reviewer, an admin who reads what they received, a shopper who is no reviewer, an admin who may write or may not read, the flag left unread, and everybody taken for the shop.

**The next run on GitHub failed two older tests of deleting an account, by chance.**
The test classes share one database, and every news to the website fails in tests, so many failed events wait there.
D9 runs the job that tries them again, which takes the 50 oldest, and D9's own email was not among them; the events that the job gave up became `ABANDONED`, which the next test waited for in vain.
Lane A met the same on #152 and fixed it there: the class empties the table of events before each test, and three waits count `ABANDONED` as finished.
This branch takes the very same lines, so the two merge without a conflict.

## Not covered, and why

- Publishing, rejecting and taking down: #161's, which tests them with the admin's addresses.
- Orders delivered before this release: the shop has not opened, so there are none to bring over.
- A product that catalog deleted after its delivery: catalog never deletes a product that was on sale.
