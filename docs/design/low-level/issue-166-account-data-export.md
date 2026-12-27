# E16-07 A shopper's copy of their own data

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-22), in `api/identity/` (the record of each request, the limit, the email and the account's part), `api/cart/`, `api/audit/` and `api/notification/` (their parts), `api/app/` (the address that puts the parts together) and `web/` (the button on `/account`).**
Ticket: #166 (E16-07), part of epic #26.
Test plan: [../test/issue-166-account-data-export.md](../test/issue-166-account-data-export.md)

## Words used below

- **DPDP Act:** India's Digital Personal Data Protection Act, 2023, the law about personal data.
- **Personal data:** anything about a person who can be told apart by it, such as their name, email address, home address, or what they keep in their cart.
- **Export:** a copy of a shopper's personal data, in one file that they download.
- **JSON:** a plain text format that any computer reads and that opens in a text editor, with names and values such as `"name": "Priya"`.
- **Data processor:** a company that handles personal data for the shop, such as the one whose computers the shop runs on. The Act gives a shopper the right to know who they are.
- **Secret:** something that opens a door, such as a password or the key of a sign-in. A copy of it helps whoever steals the file.
- **Hash:** a scrambled form of a secret that cannot be turned back. The shop keeps only hashes of passwords, sign-ins and links.
- **Technical logs:** the lines that the server writes about what it does, such as "somebody signed in", to find faults and attacks.
- **Audit log:** the list of who changed what in the shop (#104), which admins read on "History of changes" (#165).
- **Interface:** the Java methods that one service offers the others, such as `ShoppersApi`, so that nobody reads another service's tables.
- **Rule 7:** the table of which service may call which ([service-boundaries.md](../high-level/service-boundaries.md)). `identity` may call only `notification` and `audit`.
- **`app`:** the part of the backend that starts the program and may see every service's interface.
- **CSRF token:** a secret that the website sends with every change, so another website cannot make a change in a shopper's name.
- **Migration:** a file of SQL that changes the tables of the database once, when a new version of the shop starts.
- **`pk_app`:** the database login of the running shop, with only the rights it needs.

## Why

[compliance.md](../../product/compliance.md), section 6: shoppers can download their data, correct it, and delete their account.
Section 11 of the DPDP Act gives a person the right to a summary of the personal data that a shop handles, what the shop does with it, and the names of the companies it shares the data with, with what it shares.
Correcting is there already: the name on `/account`, the addresses on `/account/addresses`, the password on `/account/security`.
Deleting is #167, built on 2026-12-27: [issue-167-account-deletion.md](issue-167-account-deletion.md).
This ticket builds the download.

## What was already decided before this document

- Sign-in at launch is email and password, and Sign in with Google (owner, 2026-09-13).
- The store's colours, fonts and theme stay exactly as they are (owner, 2026-09-13).
- Services are independent and call each other only through their interfaces, and Rule 7 says which may call which (owner, 2026-09-13 and 2026-12-19).
- Personal data never goes into the logs ([decisions.md](../../platform/decisions.md), "What may be written in the logs", 2026-12-19).
- The audit log holds ids only ([decisions.md](../../platform/decisions.md), "What the audit log keeps", 2026-12-20).
- The records of consent of #168, which the export must hold (2026-12-22).

## The change in one paragraph

On `/account` a signed-in shopper presses "Download a copy of my data", and the browser saves one JSON file at once.
The file is made at the moment it is asked for and is never stored: there is no file that somebody else could find, nothing in a bucket, and nothing to delete later.
Each service gives its own part through its interface, and `app` puts the parts into one file, because `identity` may not call `cart` (Rule 7).
The shop writes down each request in `identity.data_requests`, allows five a day for each account, and emails the shopper each time ("You downloaded a copy of your data"), so they notice when it was not them.
Secrets and other people's data are never in the file, and the file says so.

## The owner's question, and how either answer changes the build

Asked on #166 on 2026-12-22, for the lawyer of E17-05: may the export leave out the server's technical logs?
Nobody waits for the answer.
Until it comes, option 1 is built.

- **Option 1, leave them out (built).** The logs say what the server did, with the number of the account and never its email address. They are kept to find faults and attacks, not by shopper, so a copy would mean searching every log. The file names them in its list of what is left out, with this reason.
- **Option 2, put them in.** The logs live outside the database (in Amazon's log service once the shop runs there, #177), so the server cannot read them back while it answers.
  The download would stay as it is, and a new kind of request would ask for the logs: a person who looks after the server searches them for the account's number and emails the lines within the time the law allows.
  That is a new `kind` in `data_requests` (`LOGS`), a button "Ask for the server's logs too", an email to the shop, and a runbook entry for whoever answers it.
  The file then names the logs as "asked for separately" instead of "left out".

Either way the parts, the limit, the email and the record stay as they are.

## The addresses of the API

For whoever is signed in, with their CSRF token:

| Method and address | What it does | Answer |
|---|---|---|
| `POST /api/v1/me/data-export` | Makes the file of the signed-in shopper, now | 200 with the file as JSON, `Cache-Control: no-store` |

- **It is a `POST` and not a `GET`,** because it writes the record, counts against the limit and sends an email. A link on another website can start a `GET` in a shopper's browser; it cannot start a `POST` with our CSRF token.
- **The address takes no id.** It always means the signed-in shopper, so there is nothing of somebody else to ask for.
- Without a session the answer is 401 `unauthenticated`, and without the token 403 `csrf_invalid`. An admin who has not entered the code from their app gets 403 `totp_required`, as everywhere outside the sign-in.
- **The sixth request of one account on one day in India** gets 429 `too_many_exports`, without a record, an email or an entry. Another account is not affected.
- When a part cannot be read, such as when the database is down, the answer is the usual error (503 `service_unavailable` or 500 `internal_error`), and no half file is sent.

The records of the answer are in `app` (`DataExport` and its parts), with names that are unique in the whole API.

## What the file holds

One JSON object, with names in plain words.
Times are in UTC with a `Z` at the end, as everywhere in the API, so a computer reads them without a guess.
A value that the shop does not have is `null`.

| Part | What it holds | Comes from |
|---|---|---|
| `about` | One sentence: what this file is, and that it was made when they asked for it | `app` |
| `madeAt` | When the file was made | `app` |
| `account` | The account's number, email address, name, whether it is a shopper's or an admin's, whether it is open, when it was made, whether it signs in with a password and with Google, and since when an admin's app for codes is set up | `identity` |
| `addresses` | Every saved address with every field, which one is the default, and when it was saved, the default first | `identity` |
| `devicesSignedIn` | Each device that is signed in: the browser, such as "Chrome on Android", when it signed in and when it was last used | `identity` |
| `linksForANewPassword` | Each link to choose a new password that was emailed and not used yet, with the time it stops working | `identity` |
| `agreements` | Every record of consent of #168, the oldest first: what for, which version of the texts, from when, and until when | `identity` |
| `earlierCopies` | Every earlier request for a copy, the oldest first: when it was asked, when it was answered, and whether it was `made`, `failed` or `not finished` | `identity` |
| `cart` | The account's cart: when it began and last changed, and each line with its product, brand, version, what makes the version different (such as "Black"), quantity and when it was added. `null` without a cart | `cart`, with the names from `catalog` |
| `wishlist` | The products that the shopper saved for later (#129), the newest first: the product's number, its name, its brand, and when it was saved. Empty without any | `cart`, with the names from `catalog` |
| `history` | Every entry of the audit log about the account or by the account, the newest first: when, what, who did it, about what, and what changed | `audit` |
| `emailsStopped` | Whether the shop no longer emails the address because it bounced or was called spam, why, and since when. `null` when emails go there | `notification` |
| `sharedWith` | The companies that handle this data for the shop, what they get, and why | `app` |
| `leftOut` | What the shop keeps and leaves out of the file, each with the reason | `app` |
| `explained` | One sentence for each part: what it is and why the shop keeps it | `app` |

### The history, and other people

An entry of the audit log holds ids only (#104), so the file says it in words:

- **`by`:** `you`, `an admin`, `another shopper`, `the shop`, `somebody who was not signed in`, or `somebody who looks after the shop's server`.
  Nothing in the shop lets one shopper change another's account today, so `another shopper` is there only so that the list is whole.
  When another person did it, the file never names them, nor gives their account's number: that is their personal data.
- **`about`:** `your account`, `another account` when an admin's own export holds what they did to somebody else's account (without that account's number), the id of what it was done to otherwise (such as a product, for an admin), or `null` when there is none.
- **`what`** and the names of the fields that changed are the codes of the audit log, such as `USER_PASSWORD_CHANGED` and `USER_ROLE`. They are English words already, and a sentence for each of over 50 would go stale.
- The request id of an entry is left out: it leads only to the technical logs.

### What is left out, always

The file's own list `leftOut` names each of these with its reason:

1. **Passwords and keys:** the hash of the password, the secret of an admin's app for codes, and the hashes of sign-ins and of emailed links. They are keys and not information about the shopper, and a copy would help whoever steals the file.
2. **The server's technical logs** (option 1 above).
3. **Who else changed the account:** "an admin", without that person's name, email address or number.
4. **The records of emails:** once an email has gone out, its text and the address are wiped. For 30 days the shop keeps which kind of email it was and when, so that it is not sent twice.
5. **A cart in a browser where they were not signed in:** it belongs to that browser until they sign in there.

The file is a summary, as the Act asks, so some technical columns are left out too without a line of their own: Google's number for the person (the file says whether Google is linked), whether an admin's device entered the code, the notes of a merged cart (#126), and the price that the cart page last showed for each line (#127).
The last two are kept only to show a notice in the cart, and nothing else reads them.

### The companies

`sharedWith` names each company with what it gets:

- **Amazon Web Services (AWS), in Mumbai:** the computers and the database where all of this is kept, and the sending of the shop's emails. It holds all of the data in this file.
- **Google,** only when the account signs in with Google: Google tells the shop the email address and that it is confirmed, and learns that the person uses PolluxKart.

Razorpay (payments) and the couriers join the list in the tickets that send them data (E13, E14).

## The parts, service by service

Each service gives its own part through a method of its interface.
`app` calls them one after another, with no transaction open, and puts them into the file.
`app` adds no rule about what is in a part: it only names the parts, and writes the fixed sentences of `about`, `sharedWith`, `leftOut` and `explained`.

### `identity`: `DataExportApi`

```java
public interface DataExportApi {
  int MOST_A_DAY = 5;

  /** Writes down that the shopper asked. The sixth of a day in India throws too_many_exports. */
  UUID begin(UserId user);

  /** The account's own part. The request that is being answered is not among the earlier ones. */
  AccountData accountOf(UserId user, UUID answering);

  /** The file was made: the record says so, the audit log has an entry, and the email goes out. */
  void finish(UserId user, UUID request);

  /** A part could not be read. The request does not count against the limit. */
  void fail(UserId user, UUID request);
}
```

- `accountOf` reads every table in one read-only transaction that sees one moment (`REPEATABLE READ`), so an address that changes at the same time is either in the file as it was or as it is, never half.
- `AccountData` and its parts are records in `identity.api`. They never hold a hash, a key or Google's number. Their `toString` prints no personal data, so a log line that names one by mistake says only `[account data]`.

### `cart`: `CartDataApi`

`cartOf(UserId)` gives the account's cart (`cart.carts.user_id`), or `null` without one.
It asks `catalog` once for the names of all lines, as the cart page does.
A version that catalog no longer knows keeps its line, with its id and without a name.
A guest cart has no owner, so it is never in the file.
`wishlistOf(UserId)` (#129) gives the account's wishlist, with one question to `catalog` for the names of all its products.

### `audit`: `AuditHistoryApi`

`historyOf(UserId)` gives every entry whose subject is the account or whose actor is the account, the newest first.
`audit` decides `by` and `about` itself, from the entry's actor and from its action: an action whose name begins with `USER_` is about an account, and its subject is that account's number.
So no other person's number ever leaves `audit`.

### `notification`: `SuppressionsApi.of`

`of(EmailAddress)` says whether the address is on the list of #102, why (`BOUNCE` or `COMPLAINT`) and since when, or `null`.
`app` asks it with the address from `identity`'s part.

## The order of one request

1. `identity.begin`: in one transaction, hold the account's row (`FOR NO KEY UPDATE`), count today's requests that did not fail, and write a new one as `STARTED`, or refuse.
   Holding the row makes two requests at the same moment wait for each other, so a sixth can never slip through.
2. The parts: `identity.accountOf`, `cart.cartOf`, `cart.wishlistOf`, `audit.historyOf`, `notification.of`.
3. `identity.finish`: in one transaction, the record becomes `DONE` with the time it was answered, the entry `USER_DATA_EXPORTED` goes into the audit log, and the event `DataExported` is published.
   After the commit, identity's listener `identity.data_exported_email` sends the email, with the key `identity.data_exported/<id of the request>`, so a second delivery of the event sends no second email.
4. The answer: the file.

When step 2 throws, `app` calls `identity.fail`, which writes `FAILED` with the time, and the error goes on to the shopper.
A failed request does not count against the limit, because it was the shop's fault.
If the server stops in the middle, the record stays `STARTED`, and counts for that day.

## The table

### `identity.data_requests`

| Column | What it holds |
|---|---|
| `id` | A `uuid`, made by the database |
| `user_id` | Whose request it is. Since #167 the record stays when the account is deleted, with a number that leads to nobody |
| `kind` | `EXPORT`, and `DELETE` since #167 |
| `status` | `STARTED`, then `DONE` or `FAILED` |
| `asked_at` | When the shopper asked |
| `answered_at` | When it was made or failed, and empty while it is `STARTED` |

The database itself refuses:

- a kind or a status that is not one of those;
- a request without `answered_at` that is not `STARTED`, and one with it that is;
- an answer before its question;
- **any change of a row but its one answer:** a trigger refuses a new owner, kind or time of asking, and a second answer of a row that was answered already.

`pk_app` may read and add rows, may change only `status` and `answered_at`, and may not delete one.
An index on `user_id` and `asked_at` serves the count and the list.

## The limit

**Five a day for each account, a day in India** (`Asia/Kolkata`, where the shop is).
It is counted in `data_requests` and not in the memory of the server, so a restart forgets nothing.
A shopper who needs more than five copies in a day is rare; a script that downloads all day would fill the inbox and the table.
The refusal is 429 with the code `too_many_exports`, and the page says: "You have downloaded five copies of your data today, which is the most for one day. Please try again tomorrow."
There is no `Retry-After`, because the next day begins at midnight in India, which the sentence says.

## The email

Each copy sends one email, `DataExportedEmail(Instant downloadedAt)`, in the look of #103:

- Subject: "You downloaded a copy of your PolluxKart data"
- "On 22 December 2026, 3:05 PM, Indian time, somebody who was signed in to your account downloaded a copy of the data that PolluxKart keeps about you."
- "If it was you, there is nothing to do."
- "If it was not you, choose a new password now. That signs out everybody who uses your account:" and the button "Choose a new password", as in the email about a changed password.

There is no second password before the download (delegated choice): a stranger with the shopper's session could also change the password, so the email is what protects them.

## The audit log

| Action | When | Actor |
|---|---|---|
| `USER_DATA_EXPORTED` | A shopper or an admin downloaded a copy of their data | Themselves |

The subject is the account's id, and nothing else is in the entry.
"History of changes" shows it in the group "Accounts", with the words "Downloaded a copy of their data".
So an admin who looks at a stolen account sees when a copy was made.

## The account page

`/account` gets a part "Your data" under "Your choices":

- "You can download a copy of everything that PolluxKart keeps about you: your account, addresses, devices, cart, wishlist, choices and the history of your account. We email you each time, and you can do it five times a day."
- The button "Download a copy of my data" (`kind="outline"`).
- After the press, the browser saves `polluxkart-my-data-<day in India>.json` and a status line says "Your copy is downloading."
- A refusal shows its sentence above the button, as every form does.

The website writes the file with two spaces before each level, so that it reads well in a text editor.
It saves exactly what the API answered, read and written again; nothing is added or left out.

## Personal data

- **The file is never stored,** not on the server, not in a bucket, and not in a cache: the answer has `Cache-Control: no-store`.
- **The log line of an export is `event=data_exported` with the account's id,** and nothing else. A test captures the logs of every export and looks for each value of the file.
- The audit entry and the record hold ids and times only.
- The email names no data of the file.

## Edge cases

- **An account without anything:** every list is empty, the wishlist too, `cart` and `emailsStopped` are `null`, and Google is not in `sharedWith`.
- **An account that only signs in with Google:** `signsInWithPassword` is `false`, and Google is in `sharedWith`.
- **An admin:** the same file, with `kind` `admin`, the day their app for codes was set up, and the history of what they did in admin. What they did to other accounts says `another account`.
- **Two presses at once:** both are answered, and both count. Ten at once with none before: five files and five refusals.
- **Catalog does not know a version in the cart:** the line keeps its id, with `null` names.
- **A shopper with a suppressed address who changes nothing:** `emailsStopped` says so, and the email about the copy is not sent there, as for every email (#102).

## What is cut

- **Orders, invoices, payments, shipments and reviews** do not exist yet. Each adds its part in its own ticket (see below).
- **An admin screen for data requests.** The history of changes shows each copy.
- **Correcting data** (E07-09, built) and **deleting the account** (#167).
- **CSV files or a PDF.** One JSON file holds everything and opens in any text editor.
- **An emailed link to the file,** which would need a stored file, an expiry and its deletion.
- **Hindi.** The file's sentences are English, as the shop is at launch.

## What a later ticket adds

- **The wishlist (#129):** BUILT (2026-12-22), the part `wishlist` above.
- **Orders (E12, #133 and after):** a part `orders` from a new method of `order`'s interface, with lines, addresses as they were, and status history. `app` adds it to the file.
- **Payments (E13):** what `payment` keeps of each payment, never a card number, and Razorpay in `sharedWith` with what it gets.
- **Shipping (E14):** the couriers that got an address, in `sharedWith`.
- **Invoices (#155):** BUILT (2026-12-25), the part `invoices`: number, order, moment, total, name and address of each. The credit notes have a part of their own since #157, `creditNotes`: number, order, invoice, moment, reason and total of each.
- **Reviews (#160):** the shopper's reviews.
- **Deleting an account (#167):** BUILT (2026-12-27), the kind `DELETE` in `data_requests`. A record outlives its account.
- **The privacy policy (#170):** a link to it in `about`, and the same list of companies.
- **Option 2 of the owner's question,** if it is the answer: see above.

## Decisions

The choices of this ticket are delegated choices in [decisions.md](../../platform/decisions.md), "A shopper's copy of their data (2026-12-22)".
The owner's question about the logs is on #166.
