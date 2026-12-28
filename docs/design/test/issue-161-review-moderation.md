# Test plan: E16-02 An admin publishes or rejects a review

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-28).**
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
| C6 | Publishing from `PUBLISHED`, rejecting with a reason that is not on the list, rejecting without a reason, a revision of 0 | 400 `malformed_body` for the first two, whose words are not in the form's list, and `validation_failed` for the others; nothing changed |

## The queue (`ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| Q1 | Three waiting reviews written one after another, one published and one rejected | `status=PENDING` lists the three, the oldest first, `NEWEST` the other way round; `PUBLISHED` and `REJECTED` one each; no status lists all five |
| Q2 | 25 waiting reviews, all at one moment, and the table holding ten of them behind the others | Pages of 20 and 5 in the order of the ids, both ways round, so the same two never swap pages; `totalItems` 25 and `totalPages` 2 |
| Q3 | `product=` one product | Only its reviews |
| Q4 | One review in the list and alone | The product's name, brand and slug from catalog, the version, the stars, title, text, name shown, revision and dates; no account, email or order |
| Q5 | A `size` of 101, a `sort` or `status` that does not exist | 400 `validation_failed` |

## Who may (`WhoMayCallWhatTest`, `ReviewModerationTest`)

| Id | Case | Expected |
|---|---|---|
| A1 | Every address of `/api/v1/admin/reviews` | A stranger hears 401, a shopper 403, as for every admin address |
| A2 | A shopper sends a publication of their own review | 403, and it still waits |

## In the database (`ReviewModerationTest`, `ReviewModerationMigrationTest`)

| Id | Case | Expected |
|---|---|---|
| B1 | A row set `REJECTED` without a reason, or `PUBLISHED` with one, or decided without an admin, by hand | Refused by the table's rules |
| B2 | A reason that is not on the list, by hand | Refused |
| B3 | A database as #160 left it, with a review that waits, one published and one rejected by hand, then this ticket's migration | The migration runs, and all three wait, with no day of publication, no reason and no decision |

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
| W1 | `/admin/reviews` with no review that waits, with filters that leave none, while loading, and when the API fails; a filter that the API refuses | The four states, each with its words; taking a filter away begins at the first page; not found |
| W2 | The queue, and one review's page | Asks `status=PENDING`, and the API's own order of the oldest first, unless the address says otherwise; the filters stay in the address, in the fields and in the pages; each row has the stars in words, the title as a link, the status in words, the product, the name shown and when it was sent; the review's page shows the whole text with its lines and links to the product |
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
| W13 | The list of areas, the titles of the pages, the dashboard's headings and calls | "Reviews" stands in each |

## In real browsers (`make ci-e2e`)

| Id | Case | Expected |
|---|---|---|
| R1 | A shopper writes a 1-star review with `<script>` in it; the admin opens the queue from the admin home, asks for the newest first, opens the review and publishes it; a stranger sees it on the product's page with 1 star; the admin takes it down with a reason, after the dialog refused to go on without one; the stranger no longer sees it, the shopper reads the reason, and the history names both steps | Every step as said, the script never runs, axe finds nothing on the queue, the review's page and its dialog, at a phone's and a computer's size, and no browser logs a refusal |
| R2 | A shopper and a stranger open `/admin/reviews` and the review's page | The shopper reads that the page was not found, 404 for the review's page; the stranger is asked to sign in first, with the page to come back to; nothing of the review for either, and no refusal in their browsers |

## Tried by hand in the running shop

On 2026-12-28, with `make up`, at a phone's size and a laptop's, and with made-up people only.
An admin delivered a shopper's order through the admin's addresses, and the shopper wrote one star and a phone number.
24 more reviews that wait, of another product, were written into the database by hand, one an hour.

- The form said the rules before anything was written.
- The dashboard's tile said "25 reviews" and "The oldest waits since 27 December 2026.", a day before.
- The queue said "25 reviews, the oldest first", began with the oldest made-up review, and showed each with its stars in words, its badge, the start of its text with its lines, the product, the name shown and when it was sent.
- The review's page showed the whole text, the phone number too, which only admins read.
- "Do not publish" refused to go on without a reason, and said under the list of reasons that few stars or a complaint are not one.
- After it, the page said "Not published by" the admin, when, and why, and the shopper's own review on the product's page said the reason in their words.
- The shopper then changed the review while the admin's page still showed it as not published. "Publish" answered "The shopper changed this review while you read it. Please read it again before you decide.", and the page showed it waiting again.
- Two admins decided about it at the same moment, one to publish and one not to, through the real API: one 200 and one 409 `review_decided`, and the review as the first said. The same publication once more answered 200, a decision with the revision before the change 409 `review_changed`, and the shopper's own browser 403 at the queue.
- The history of changes named the admin at each step, with the state and the reason before and after, and "The review" led back to it.
- axe found nothing on the queue, the review's page, the dialog and the history, at both sizes.
- The program's log had each decision as `review_published` or `review_rejected` with ids only, no word that anybody typed, and no error.

Nothing in the shop changed because of it.
The browser test was wrong in three places, each in the test: the queue's form sends every field, so the address holds `status=PENDING` too, as the orders list's does; a button's name is matched in part, so "Publish" also found "Do not publish"; and a stranger at an address of admins is asked to sign in first, as everywhere in admin, rather than told that it was not found.

## Planted mistakes

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.

**The API and its database: 39 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| The decision: about older words, over another admin's, the same twice refused, another reason taken for the same, the review not held, no admin named, a wrong day of publication, a take-down that stays published | D1 to D6, C2 to C4 |
| The audit entry: a take-down called a rejection, a publication called a take-down, the operator named instead of the admin, the product named instead of the review, the status or the reason left out | D7 |
| The product's page: no news after a publication or a take-down, or news after a rejection that changed nothing for others | D1 to D3 |
| The shopper's change keeps the revision | C4, D6 |
| The queue: the newest first unless asked, a page out of order, ties that change pages, every page the first, the count of one page, a filter of status or product that is ignored, pages of 101 | Q1 to Q3, Q5 |
| What the API takes: a revision of 0, a rejection without a reason | C6 |
| What is read: no reason for the shopper, for the admin, or in the copy of the data | D2, D3, E1 |
| The table's rules: a rejection without a reason, a reason of one's own, a decision without a moment or without an admin, a revision of 0, and old decisions that stay | B1 to B3 |

**Three lived at first, and made the tests sharper.**
Taking the page of the queue in the wrong order went unseen, because a second sort put the shown reviews right again, and every test's reviews fit on one page.
Dropping the id as the second key of that order went unseen too: no test had two reviews of one moment on both sides of a page's end.
Q2 now plants 25 reviews of one moment, writes ten of them once more so that the table holds them behind the others, and wants both pages in the order of the ids, both ways round.
With ties of only two, the database's sort happened to keep the right order; with 25 ties, only the id can.
The third was the migration's first line, which makes the reviews that a laptop published or rejected by hand wait again: no test ran the migration over such rows, so B3 does now, on a database of its own as #160 left it.

**The website: 40 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| The queue: every review in it, a waiting one called published, one list with two addresses, the product's link without every status, every review asked as a status, no order or page sent, an empty queue shown as a filter, the form or the pages forgetting the filters | W1, W2 |
| What a shopper typed read as HTML, in the list or as the title of the review's page, or a text without its lines | W2, W3 |
| The decision's words: nobody asked for the admin's name, a deleted admin named by an id, no reason said, the shop's page of another address | W2, W7 |
| The buttons: another revision sent, a rejection always from waiting, sent without a reason, the page not loaded again after a decision or a refusal, the dialog closed on a lost answer, the reason that it has offered again, no sentence of what is never a reason, "Publish" on a published review, news that a screen reader does not hear | W4 to W8 |
| The dashboard: one page counted, every review counted, a failure that breaks the page, no tile, no area | W9, W13 |
| The history: a take-down in another group, "The review" leading nowhere, the reason shown as its code | W12 |
| The shopper: no reason read, every reason read as the first, no rules before the form | W10, W11 |

**One lived at first:** a new filter that kept the page of the old one.
W1 now takes each filter away from a list on page 2, and wants the first page.

## Not covered, and why

- An email to the shopper about the decision: none is sent (design, "The answers to the ticket's questions").
- Stars on product cards: #396.
