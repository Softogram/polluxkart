# Test plan: E16-06 The history of changes for admins

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #165 (E16-06).
Design: [../low-level/issue-165-audit-log-viewer.md](../low-level/issue-165-audit-log-viewer.md)

## Words used below

- **Entry:** one row of the audit log, which nobody can change or delete.
- **Cursor:** the id of the last entry of a page, from which the next page goes on.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Planted mistake:** a small wrong change to the code, made on purpose, to see that a test notices it.

## The API (`make ci-api`)

`AuditAdminTest`, over a real database with the rights of the running shop.
It writes its entries as the shop does, with `INSERT` and nothing more.
The log is shared by every test and nothing can be deleted from it, so each test looks only for what it wrote: its own subject, its own actor, or days that nobody else uses.
`WhoMayCallWhatTest` and `ApiDescriptionTest` cover the new address as they cover every other.
`MigrationsTest` runs the new migration from an empty database.

### What an entry says

| Id | Case | Expected |
|---|---|---|
| T1.1 | An admin's change of a price, with a value that had none before | Exactly the keys `id`, `happenedAt`, `actor`, `actorId`, `action`, `subject`, `changes`, `requestId`, with their values; each change has exactly `field`, `before`, `after`, and the empty one is `null` |
| T1.2 | Something that the shop did by itself | No `actorId`, no `requestId`, no changes |

### Pages

| Id | Case | Expected |
|---|---|---|
| T2.1 | Four entries, two of them at one moment | The newest first, and of the two, the one with the larger id first, as the database orders ids |
| T2.2 | Seven entries, pages of 3 | 3 pages, every entry once, in order, and no `nextCursor` on the last |
| T2.3 | Two entries, pages of 2 and of 1 | No `nextCursor` when the page holds the last one; one when another follows |
| T2.4 | Six entries, pages of 2, and new ones written between the pages | The three pages hold the six, each once, in order; the new ones are on the first page of a new reading |
| T2.5 | A cursor that is in no entry | An empty page without `nextCursor` |
| T2.6 | Five entries of one moment, pages of 2 | 3 pages, all five once, in the order of their ids. A test that reads every page stops after 20, so a cursor that leads back to the same page fails rather than running for ever |

### Filters

| Id | Case | Expected |
|---|---|---|
| T3.1 | Two kinds of action on one thing | Only the kind asked for |
| T3.2 | One person's work on two things, and another admin's on one of them | Both of the person's, and not the other admin's |
| T3.3 | A subject, and one that only begins like it | Only the exact one |
| T3.4 | Action, actor, subject and days together, with an entry that misses each one | Only the entry that holds them all |
| T3.5 | Entries one second either side of midnight in India, on two nights | `from` and `to` of one day find the two of that day; `to` the day before finds one; `from` the day after finds one |
| T3.6 | A first day after the last | Nothing |
| T3.7 | Days in the year 1, 1999, 9999, +999999999 and -999999999 | 200 every time: the far ones find the same as no day, and a first day far ahead or a last day far back find nothing |
| T3.8 | Empty fields, as a form sends them, and a subject of spaces | No filter |
| T3.9 | Action `USER_DELETED`, actor `nobody`, cursor `1`, days `2026-13-01` and `21-12-2026`, size 0 and 101 | 400 `validation_failed` |
| T3.10 | A subject of 100 letters, and of 101 | 200, then 400 |

### Who may read, and nobody may change

| Id | Case | Expected |
|---|---|---|
| T4.1 | A shopper, and somebody not signed in | 403 and 401 |
| T4.2 | `POST`, `PUT`, `PATCH` and `DELETE` on the log and on one entry | Refused, and the entry reads as before |
| T4.3 | An admin reads the log three times | No entry with that admin as the actor |
| T4.4 | An admin disables a shopper's account through the API, and reads the log of that account | The entry `USER_DISABLED` by that admin, with `USER_STATUS` from `ACTIVE` to `DISABLED`, also found by admin and action |

`AuditLogTest` (#104) still shows that the shop's role cannot update, delete, empty or switch off the log.

## The website (`make ci-web`)

`words.test.ts` for the words, and `page.test.tsx` for the page, with the stand-in API.

| Id | Case | Expected |
|---|---|---|
| T5.1 | Every action and every value | Words without `_` or a name such as `SKU`, no two actions with the same words, and each action in one of the four groups |
| T5.2 | Prices of ₹1,29,999 and ₹1,19,999.50, and of ₹0 | Rupees as written in India |
| T5.3 | GST of 1800 and 25 hundredths, and none on a product | "18%", "0.25%", "that of the category" |
| T5.4 | Yes and no, months, grams, units, counts, days, delivery | "Yes", "1 month", "1,250 g", "1 unit", "1,00,000", "2 to 4 days", "Not delivered" |
| T5.5 | A role, a state, a cause, a country, a list | "Shopper", "Disabled", "Counting correction", "India", "Black, Blue" |
| T5.6 | A value without words, such as the role `OWNER` or "4 to 2" days | Shown as it was written |
| T5.7 | A category and a brand in a value | Links to their pages, "the old category" and "the new category" |
| T5.8 | Added, deleted, a value that appears, one that goes, and a cause | What it became; what it was; "from none to Acme"; "from Acme to none"; "Damaged" alone |
| T5.9 | Values of 80 and 81 letters | Only the second is long |
| T5.10 | Who: an admin, one whose account is gone, a shopper whose name is known, and the three without an account | The name; "An admin whose account no longer exists"; "A shopper"; the three sentences |
| T5.11 | What it was done to, for each kind | Links for an account, a category, a brand, a product and a delivery area, and the list of delivery areas for their order; the delivery to a state named without a link; none for what was deleted, a version, stock, a specification, a picture, an unknown state, or no subject; a sentence for an address without an account; the Low stock page for the limit |
| T5.12 | The pictures of a product | Named by what they show, without the ids of their files |
| T5.13 | A delivery area: what it covers, its place, cash on delivery, and one that was removed | States and districts by their names; "At the top" or "At the bottom"; "from No to Yes"; a removed one shows what it was, without a link |
| T6.1 | One entry of a price | What, "21 December 2026 at 2:05 am · Asha Mishra" in India time, "Price" and "from ₹1,299 to ₹1,199", "Everything done to it", the reference; no name of the API, no email address; exactly two calls |
| T6.2 | Entries by an admin, a former admin twice, and a shopper | One call for the former admin's name only; "A shopper" for the shopper |
| T6.3 | Filters in the address | The same in the call to the API and in the fields; admins in the order of their names |
| T6.4 | The list of actions | Four groups in order, and the three of stock in the third |
| T6.5 | Admins in any order, and a former admin chosen as "Who" | The admins sorted by name, and the former admin kept at the end, with their name |
| T6.6 | One thing only | The sentence, "Show everything" without it, the subject kept in the form, and no "Everything done to it" |
| T6.7 | An older page with more after it | The call with the cursor, "Older entries" and "Newest entries" with the filters |
| T6.8 | The only page | No link to other pages |
| T6.9 | A long description, changed and added | It opens on demand, with "Before:" and "After:"; what was added opens as "Show it", alone |
| T6.10 | Filters that leave nothing | Each named, in words and days, with its address without it, and "Clear filters" |
| T6.11 | Nothing written down yet | Its own state, without the filters |
| T6.12 | The API does not answer | "Try again" and the reference |
| T6.13 | The API refuses a filter | "We could not find this page" |
| T6.14 | While it loads | Boxes where the list will be |
| T6.15 | The page of an account | A link to everything done to it |
| T6.16 | The admin area | A link to the history |

`tests/addresses.test.ts` builds the website, opens `/admin/audit` and checks its title.

## The whole shop (`make ci-e2e`)

`web/e2e/audit.spec.ts`, on a phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T7.1 | An admin changes the price of a version, then chooses "Version of a product changed" and themselves | One entry, by them, "from ₹12,999 to ₹11,999"; "Everything done to it" shows also the version being added; "Show everything" leads back |
| T7.2 | The page of an admin's own account, then "Everything done to this account" | "Made an admin", by "A command on the shop's computer", "from Shopper to Admin" |
| T7.3 | A filter that leaves nothing, then "Clear filters" | The state with no matches, then the whole history |

## Seen failing

73 mistakes planted one after another, 32 in the API and 41 in the website, such as the oldest first, a cursor that skips or repeats, a filter that is ignored or loosened, days in London time, a day far away that the database cannot hold, a shopper named, a former admin dropped, old and new swapped, money in paise, GST in hundredths, and the menu without the page.
None found a mistake in the code.
Two showed a gap in the tests, and each has a test now:

- A next page that began after the moment of the last entry, and so lost the other entries of that moment (T2.6). No test had several entries of one moment at the end of a page.
- The admins under "Who" in the order of the API instead of by name (T6.5). The tests gave the API's admins in order already.

Two others were noticed only by a test that never ended: a cursor that was ignored, and filters joined by "or".
The test that reads every page now stops after 20 and fails (T2.6).

One changed nothing that anybody could see: ordering by the moment alone, without the id.
Every index of the log holds the id after the moment, so the database gives entries of one moment in the order of their ids without being asked.
The code asks anyway, because a later plan without those indexes would not.

## Not covered

- A log of millions of entries. The indexes are there, and no test measures their speed.
- Entries that arrive late with an old time, for example from a long transaction. They show up where their time belongs, also on a page that was read already. The design says so.
- The names of products and versions. An entry holds ids only, and the page does not look them up.
