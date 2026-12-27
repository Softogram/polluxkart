# E16-06 The history of changes for admins

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/audit/` and `web/src/app/admin/audit/`.**
Ticket: #165 (E16-06), part of epic #26.
Test plan: [../test/issue-165-audit-log-viewer.md](../test/issue-165-audit-log-viewer.md)

## Words used below

- **Audit log:** the record of every admin change and every security event, such as a new price or a password chosen with a link (#104). Nobody can change or delete an entry, not even the running shop.
- **Entry:** one row of the audit log. It says who did what, to what, when, and the values before and after.
- **Actor:** who did it. An admin, a shopper, somebody who was not signed in, the shop itself, or a person who ran a command on the server.
- **Subject:** the id of what it was done to, such as an account, a product or a delivery area.
- **Cursor:** a bookmark. Each page of the log ends with the id of its last entry, and the next page goes on from there.
- **India time:** the clock in India, five and a half hours ahead of London. 18:30 in London is already midnight in India.
- **Index:** a sorted copy of some columns that the database keeps, so that it can find rows without reading the whole table.

## Why

The log has been written since #104, and nobody could read it.
When a price is wrong on the site, the family wants to know who changed it, when, and what it was before.
When a shopper says "I cannot sign in", an admin wants to see whether somebody disabled the account, or whether too many wrong passwords stopped it.
The first version had no such record at all (`docs/legacy/audit-2026-09.md`).

## The change

### What an admin sees

The admin area has a new part, "History of changes", at `/admin/audit`.
It shows the entries the newest first, 50 at a time.
Each entry says, in plain words:

- **What happened**, such as "Version of a product changed" or "Account disabled". Every action has its words in `web/src/app/admin/audit/words.ts`, and a new action fails the type check until it has them.
- **When**, in India time, such as "21 December 2026 at 2:05 pm".
- **Who**: the name of an admin, or their email address when they gave no name. A shopper is "A shopper". The others are "Somebody who was not signed in", "The shop itself" and "A command on the shop's computer".
- **What changed**, one line for each value: "Price from ₹1,299 to ₹1,199". Money is in rupees, the GST rate a percent, yes or no in words, a role "Shopper" or "Admin", a country its name, and the pictures of a product what they show, without the ids of their files. A value that names a category or a brand is a link to its page.
- **What it was done to**, as a link where a page needs only its id: an account, a category, a brand, a product, or a delivery area. Something deleted or removed has no page any more, and gets no link.
  The delivery to a state is named without a link: its entries come from before delivery areas replaced the zones of the states (#327), and their pages are gone.
  What a delivery area covers names its states, such as "districts Lucknow in Uttar Pradesh".
- **"Everything done to it"**, a link to the same page with only the entries of that thing.
- **A reference**, the id of the request that made the change. It leads support to the lines of the server's log.

An entry that adds something shows what it became, such as "Name Phones".
One that deletes something shows what it was.
A long value, such as a description, opens on demand: "Show what it was and what it became", or "Show it" for what was added or deleted.

The page of each account (#164) leads to "Everything done to this account".

### The filters

All filters stand in the address of the page, so a filtered page can be shared and comes back after a reload.

| Filter | In the address | What it finds |
|---|---|---|
| What happened | `action=SKU_CHANGED` | One kind of action, chosen from a list grouped by Accounts, Catalog, Stock and Delivery |
| Who | `actor=<id>` | What one admin did. The list holds the 100 newest admins |
| From, Until | `from=2026-12-01&to=2026-12-21` | The days in India time, both counted in full |
| One thing | `subject=<id>` | Everything done to it. It comes from a link, and has no field of its own |
| Older entries | `older=<id>` | The page after the one that ended with that entry |

Every filter goes with the others.
A filter that leaves nothing names each filter with a way to take it away, and "Clear filters".
A log with nothing in it yet says "Nothing written down yet", which is not the same.

### The API

`GET /api/v1/admin/audit`, in `AuditAdminController`, for admins who have entered their code.
Its query has `action`, `actor`, `subject`, `from`, `to`, `cursor` and `size`, from 1 to 100, 50 when not given.
It answers `{ items, nextCursor }`, and `nextCursor` is null on the last page.
Each item has exactly `id`, `happenedAt`, `actor`, `actorId`, `action`, `subject`, `changes` and `requestId`, as the entry was written.

`AuditSearch` builds the query from fixed parts, one for each filter that is given, and every value is a parameter.
The entries come ordered by `happened_at` and then by `id`, both from new to old.
A page asks for one entry more than it shows, to know whether another page follows.

### Pages that neither repeat nor skip

A page goes on from the moment and the id of the last entry of the page before:
`(happened_at, id) < (SELECT happened_at, id FROM audit.audit_log WHERE id = :cursor)`.
Entries are never changed or deleted, so that entry is always there.

- **A new entry goes before the first page.** It is written a moment after its change, with the time of the change. So it never pushes an older one onto the next page, and nobody sees an entry twice.
- **Two entries of one moment** follow their ids, so a page can end between them, and the next one begins with the other.
- **An id that is in no entry** gives an empty page. The page says that nothing matches, and leads back.

A page numbered 1, 2, 3 would not do: an entry that arrives between two pages moves every other one by one place.

### Where the database looks

A migration adds three indexes to `audit.audit_log`:

- `audit_log_newest` on the moment and the id, from new to old, for the page without filters and for the days.
- `audit_log_subject` on the subject, then the moment and the id, for everything done to one thing.
- `audit_log_actor` on the actor's account, then the moment and the id, for what one person did.

The kind of action has no index of its own: it has 35 values, and the newest of one kind are found along the first index.

### Days in India

The shop and its admins are in India, so `from=2026-12-15` means from midnight in India, which is 18:30 the day before in London.
`to` counts its whole day, up to the next midnight in India.
A day before the year 2000 counts as 1 January 2000, and one after 9999 as 30 December 9999.
The log begins in 2026, so this finds the same entries, and the database never gets a day that it cannot hold.
A first day after the last finds nothing.

### The names of admins

The page asks two things at once: the page of the log, and the 100 newest admins with their names, for the list of "Who".
Only when an entry was made by somebody who is no longer among them does it ask a third time, for those names alone (`/api/v1/admin/users/names`).
So a page makes two or three calls, however many entries it shows.

## Personal data

- An entry holds ids, and no name, address or phone number (#104).
- The page names admins, who see each other's names on the page of accounts already.
- It never names a shopper. It says "A shopper", and links to the page of their account, which shows an admin their email address already (#164).
- No internet address is shown. The log does not keep one (#104).
- Reading the log writes no entry, as everywhere in the admin area.
- There is no download. A download would be another door to the same data.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An unknown action, an actor or a cursor that is no id, a day that is no day, a size of 0 or 101 | 400 `validation_failed`; the page says "We could not find this page" |
| A subject of more than 100 letters | 400 |
| An empty field in the address, as a form sends it | No filter |
| A first day after the last | Nothing matches |
| A day far in the past or the future | The same as no day, and never 500 |
| An id in `older` that is in no entry | An empty page, and "Clear filters" leads back |
| An entry by an admin whose account was deleted | "An admin whose account no longer exists" |
| A value that has no words, such as a role that does not exist yet | Shown as it was written |
| A shopper or a stranger | 403 and 401, as for every address of admins |
| `POST`, `PUT`, `PATCH` or `DELETE` on the log | Refused, and the entry is unchanged. The database refuses the shop as well (#104) |
| The API does not answer | The page says so, with the reference |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "The history of changes". The owner can change them.
Where a question changes how much personal data an admin sees, the narrower option was taken.

1. **Who may see it?** Every admin. There is one kind of admin, and the page shows no personal data that an admin cannot see already. Also possible: only the owner, which needs a second kind of admin first (E20-11).
2. **Which filters?** What happened, who, one thing, and a range of days. Also possible: a filter for one value, such as every change of a price, which can come later beside the others.
3. **How long are entries kept?** As long as the invoices, as #104 decided. Nothing deletes one today.
4. **Show the internet address?** No. The log does not keep one. Also possible: keep and show it, which is personal data under the DPDP Act for no task that needs it.
5. **A download as a spreadsheet?** No. Also possible: a download with the same guard, which would be one more door to the same data.

## What later tickets must do

- **Every ticket that adds an action or a value** adds its words to `words.ts` in the same pull request. The type check fails until it does.
- **E14 (orders in admin):** orders join the list of things with a page, so their entries get a link.
- **#166, #167 (export and deletion), both BUILT:** a deleted account leaves its entries, with its id only. The page says "A shopper" for them as before.
- **E20-11 (staff roles):** a role that may not read the log needs its own rule, both here and in `WhoMayCallWhatTest`.
- **A filter for one value**, if the family asks for it, needs an index on the values inside `changes`.
