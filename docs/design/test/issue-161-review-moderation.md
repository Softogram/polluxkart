# Test plan: E16-02 An admin publishes or rejects a review

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: PLANNED (2026-12-27).**
Ticket: #161 (E16-02).
Design: [../low-level/issue-161-review-moderation.md](../low-level/issue-161-review-moderation.md)

## Words used below

- **Queue:** the reviews that wait for an admin, the one that waited longest first.
- **Take down:** reject a review that was published, so that it leaves the page.
- **Revision:** a number of the review that grows by one with each change of the shopper's words.
- **Audit entry:** a line in the history of changes that names who did what.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **axe:** a checker of accessibility that every browser test runs on each page through `look()`.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

## Deciding (`ReviewModerationTest`, Testcontainers)

Every review here is written by a shopper through the shopper's address, after a delivery through the admin's addresses, as in #160.

| Id | Case | Expected |
|---|---|---|
| D1 | An admin publishes a waiting review of 1 star | 200 with `PUBLISHED`, who and when; the product's page lists it, counts 1 review and an average of 1.0, and catalog tells the website `product:<slug>` once |
| D2 | An admin rejects a waiting review with `PERSONAL_DETAILS` | 200 with `REJECTED` and the reason; the page shows nothing; no news to the website; the shopper's own review says `REJECTED` and the reason |
| D3 | An admin takes a published review down with `ABUSIVE` | It leaves the list and the count, catalog tells the website once, and the shopper reads the reason |
| D4 | An admin publishes a review that was not published | Back on the page, the reason gone |
| D5 | An admin changes the reason of a review that is not published | The new reason, no news to the website |
| D6 | The shopper changes a review that was rejected | `PENDING` again, the reason, who and when gone, the revision one higher |
| D7 | Every decision of D1 to D5 | Exactly one audit entry each, with the admin as actor, the review's id as subject, the status before and after, and the reason before and after when it changed. The title, text and name shown are nowhere in it, nor in the events |

## Two at once, and twice (`ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| C1 | The same publication sent twice | 200 both times, one audit entry, one news for the website |
| C2 | Two admins publish the same review at the same moment | Both 200, one audit entry, the review counted once |
| C3 | One admin publishes and another rejects at the same moment | One 200 and one 409 `review_decided`, and the review as the first said, with its one audit entry |
| C4 | The shopper changes the words after the admin read them, then the admin publishes with the old revision | 409 `review_changed`, nothing published, no audit entry |
| C5 | A decision about a review that its shopper deleted, or that never was | 404 `review_not_found` |
| C6 | Publishing from `PUBLISHED`, rejecting without a reason or with one that is not on the list, a revision of 0 | 400 `validation_failed`, nothing changed |

## The queue (`ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| Q1 | Three waiting reviews written one after another, one published and one rejected | `status=PENDING` lists the three, the oldest first, `NEWEST` the other way round; `PUBLISHED` and `REJECTED` one each; no status lists all five |
| Q2 | 25 waiting reviews | Pages of 20 and 5, each review once, `totalItems` 25 and `totalPages` 2 |
| Q3 | `product=` one product | Only its reviews |
| Q4 | One review in the list and alone | The product's name, brand and slug from catalog, the version, the stars, title, text, name shown, revision and dates; no account, email or order |
| Q5 | A `size` of 101, a `sort` or `status` that does not exist | 400 `validation_failed` |

## Who may (`WhoMayCallWhatTest`, `ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | Every address of `/api/v1/admin/reviews` | A stranger hears 401, a shopper 403, as for every admin address |
| A2 | A shopper sends a publication of their own review | 403, and it still waits |

## In the database (`ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| B1 | A row set `REJECTED` without a reason, or `PUBLISHED` with one, or decided without an admin, by hand | Refused by the table's rules |
| B2 | A reason that is not on the list, by hand | Refused |

## The audit log (`AuditAdminTest`, `ApiErrorsTest`)

| Id | Case | Expected |
|---|---|---|
| L1 | The list of every action and field | Holds the three new actions and two new fields |
| L2 | The two new error codes | Each has a status, a title, and a sentence on the website |

## The shopper's copy of their data (`DataExportsTest`)

| Id | Case | Expected |
|---|---|---|
| E1 | A shopper whose review was rejected with `ADVERTISING` | The part `reviews` says "not published" and the reason in their words |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| W1 | `/admin/reviews` with no review at all, with reviews but none that match, while loading, and when the API fails | The four states, each with its words |
| W2 | The queue | Asks `status=PENDING` and `sort=OLDEST` unless the address says otherwise; the filters stay in the address; each row has the stars in words, the title as a link, the status in words, the product, the name shown and the day |
| W3 | A title and a text with `<script>` and `<b>` | Letters, no element made of them, on the list and on the review's page |
| W4 | A waiting review's page: "Publish" | One `PUT` of the publication with the status and revision read, then "Published." for a screen reader, and the page loads again |
| W5 | "Do not publish" | A dialog with the four reasons and the sentence of what is never a reason; nothing sent without a reason; then one `PUT` of the rejection with the reason |
| W6 | A published review: "Take down" | The dialog says that it leaves the page at once; one `PUT` with `from: PUBLISHED` |
| W7 | A review that is not published | "Publish" and "Change the reason", and who decided, when and why |
| W8 | The answers `review_changed`, `review_decided` and `review_not_found` | A sentence for each, and the page loads the review again |
| W9 | The dashboard | The tile with the count linked to the queue and the oldest's day; "No review waits to be checked." for none; a failure that leaves the other tiles alone |
| W10 | The shopper's own rejected review on the product's page | "Not published." with the reason in the shopper's words |
| W11 | The shopper's form | The sentence of what is never published, before they write |
| W12 | The history of changes | Words for the three actions and two fields, the group "Reviews", and "The review" linked to its page |
| W13 | The list of areas, the titles of the pages, the dashboard's list | "Reviews" stands in each |

## In real browsers (`make ci-e2e`)

| Id | Case | Expected |
|---|---|---|
| R1 | A shopper writes a 1-star review with `<script>` in it; the admin finds it at the top of the queue, publishes it; a stranger sees it on the product's page with 1 star; the admin takes it down with a reason; the stranger no longer sees it, and the shopper reads the reason | Every step as said, the script never runs, axe finds nothing on the queue, the review's page and its dialog, at a phone's and a computer's size, and no browser logs a refusal |
| R2 | A shopper and a stranger open `/admin/reviews` | The page that says it was not found, and no refusal in their browsers |

## Tried by hand in the running shop

To be written after the try.

## Planted mistakes

To be written after the run.

## Not covered, and why

- An email to the shopper about the decision: none is sent (design, "The answers to the ticket's questions").
- Stars on product cards: #396.
