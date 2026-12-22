# Test plan: E16-07 A shopper's copy of their own data

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22).**
Ticket: #166 (E16-07).
Design: [../low-level/issue-166-account-data-export.md](../low-level/issue-166-account-data-export.md)

## Words used below

- **Export, or copy:** the one JSON file with a shopper's personal data, made when they ask for it.
- **Part:** what one service gives to the file through its interface, such as the cart.
- **Secret:** something that opens a door, such as a password, the key of a sign-in or the link of an email.
- **Hash:** the scrambled form of a secret that the shop keeps instead of the secret.
- **Request:** one row of `identity.data_requests`, `STARTED`, then `DONE` or `FAILED`.
- **`pk_app`:** the database login of the running shop, with only the rights it needs.
- **Table owner:** the login that made the tables, with every right. `TableOwner` tries a statement as that login, in a transaction that is rolled back.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **CSRF token:** the secret that every change must carry, so another website cannot make it.
- **Admin sweep:** `WhoMayCallWhatTest` (#100), which calls every address of the API as every kind of visitor.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **axe:** a checker of accessibility that every browser test runs on each page through `look()`.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

Every account is made with `addAccount` of `IdentityIntegrationTest`, and its data through the real addresses of the API, as the website sends it.
Only what no address of the API can make is written straight into a table: a consent to the terms for an account made by `addAccount`, a stopped address, an app for codes, and requests of earlier days.

## Two shoppers and their files (`make ci-api`)

`DataExportTest`, with Testcontainers, the clock that a test moves, and the inbox of `IdentityIntegrationTest`.
Priya and Rahul each have data of every kind: a name, two addresses, a device with its own browser, a link for a new password, both agreements, a line in the cart, a stopped address (a bounce for Priya, a complaint for Rahul), and entries in the history.
An admin closed Priya's account for a moment and opened it again.
Rahul's account is linked to Google.
A guest who is not signed in has a cart too.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Priya's file, searched for every value of Rahul: his id, email address, name, phone, address lines, landmark, city, pincode, version in the cart, session, link, hashes, and his number at Google | None is there, in any capitals, nor encoded as a web address or JSON encodes it |
| T1.2 | Rahul's file, searched for every value of Priya | None is there |
| T1.3 | Both files, searched for the admin's id and email address, and the guest's cart | None is there |
| T1.4 | Both files, searched for their own secrets: the password, its hash, the session cookie, the link of the email, and the hashes of the sessions and the links, as hex and as Base64 | None is there |
| T1.5 | Each file holds the shopper's own values | All of them |
| T1.6 | The parts of the file | Exactly these, in this order: `about`, `madeAt`, `account`, `addresses`, `devicesSignedIn`, `linksForANewPassword`, `agreements`, `earlierCopies`, `cart`, `history`, `emailsStopped`, `sharedWith`, `leftOut`, `explained` |
| T1.7 | `account` | The account's number, email address, name, `shopper`, open, a password and no Google for Priya, Google for Rahul, no app for codes |
| T1.8 | `addresses` | Both, the default first, with its state as the code has it |
| T1.9 | `devicesSignedIn` | Only Priya's own device, "Chrome on Android"; Rahul's has "Firefox on Windows" |
| T1.10 | `linksForANewPassword` and `agreements` | One link; the terms and offers by email, each with its start before the file and no end |
| T1.11 | `earlierCopies` | Empty for both, although Priya's copy was made before Rahul's |
| T1.12 | `cart` | One line: the version, the product, the brand, "Black", and two. The guest's cart is not in it |
| T1.13 | `history` | Exactly Priya's three entries, the newest first: offers asked for by `you`, enabled and disabled by `an admin`, all about `your account`, and the change of the status from `ACTIVE` to `DISABLED`. Rahul's two, by `you` |
| T1.14 | `emailsStopped` | Priya's says that emails came back, Rahul's that one was called spam |
| T1.15 | `sharedWith` | AWS in Mumbai for Priya, AWS and Google for Rahul |
| T1.16 | `leftOut` and `explained` | The passwords and keys, the technical logs and who else changed the account are named; every part but `about`, `madeAt` and `explained` has its sentence |
| T1.17 | The logs of the whole test | Never a name, a phone number or an address line. The line `event=data_exported` once for each, with only the account's id |

## Each copy is written down (`make ci-api`)

`DataExportTest`.

| Id | Case | Expected |
|---|---|---|
| T2.1 | A second copy five minutes after the first | `earlierCopies` holds the first, asked and answered at its moment, `made`. The history holds `USER_DATA_EXPORTED` by `you`, and not yet the second |
| T2.2 | The table and the audit log after two | Two requests `EXPORT DONE`, and two entries `USER_DATA_EXPORTED` by the shopper about their account |
| T2.3 | The email | One for each copy, to the account's address, with the key `identity.data_exported/<id of the request>` and the time of the copy |
| T2.4 | An admin's own copy, after they closed Priya's account | `kind` is `admin`, the day the app for codes was set up, and the entry `USER_DISABLED` by `you` about `another account`. Neither Priya's id nor her address, nor the key of the app, is in the file |
| T2.5 | An account with nothing yet | Every part is there; the lists are empty but the one device, `cart` and `emailsStopped` are `null`, only AWS is in `sharedWith` |
| T2.6 | An account made with Google | No password, Google, and Google in `sharedWith` |
| T2.7 | The headers of the answer | `Cache-Control` says `no-store`, and the type is JSON |
| T2.8 | Five copies that fail, through `DataExportApi` itself | Five requests `FAILED`, each with its answer, and a copy after them still works. Its `earlierCopies` says `failed` five times. No email and no entry for those five |
| T2.9 | Rahul answers Priya's request, as made or as failed, and Priya answers hers twice | Each is refused, and the request is answered once, `DONE`, with one email |
| T2.10 | The account's part of a closed admin account, whose app for codes never showed a first code, then after it did | Not open, `ADMIN`, no app; then the app since it was set up. The request that is being answered is not among the earlier ones |

## Who may ask, and how often (`make ci-api`)

`DataExportTest`, the admin sweep and `RequestRulesTest`.

| Id | Case | Expected |
|---|---|---|
| T3.1 | Without a session | 401 `unauthenticated`, and no request is written |
| T3.2 | With the session and without the CSRF token, as another website would send it | 403 `csrf_invalid`, and no request is written |
| T3.3 | A `GET` of the address | 405, and no request is written |
| T3.4 | The admin sweep | The address is for whoever is signed in; an admin without the code gets 403 `totp_required` |
| T3.5 | Five copies of yesterday, five that failed today, and one that never finished | Four more today, then the sixth is 429 `too_many_exports`, without `Retry-After` and without the address or the id in the answer. No request, no email and no entry for the sixth |
| T3.6 | The last second of the day in India, and the first of the next | 429, then 200 |
| T3.7 | Ten at once from ten devices of one account | Five files and five refusals, five requests `DONE` and none `STARTED` |
| T3.8 | Rahul, after Priya's sixth was refused | His copy is made: each account has its own five |

## How the program puts the file together (`make ci-api`)

`DataExportsTest`, without Spring, with stand-ins for the four interfaces.

| Id | Case | Expected |
|---|---|---|
| T4.1 | Every part answers | `begin`, the account, then `finish`, in this order. The file names the time of the clock, and prints as `[data export]` |
| T4.2 | The cart fails | The same failure reaches the shopper, and identity is told `fail`, never `finish` |
| T4.3 | The history fails, and so does writing down the failure | The first failure reaches the shopper, with the second attached to it |
| T4.4 | `begin` refuses | No part is asked for |

## The rules of the table (`make ci-api`)

`DataRequestsTableTest`, with rows sent straight to the database, each breaking one rule only.

| Id | Case | Expected |
|---|---|---|
| D1.1 | A kind `DELETE`, a status `LOST`, an answer before the question, and a `STARTED` with an answer | Refused by `data_requests_kind_known`, `data_requests_status_known`, `data_requests_answered_after_asked` and `data_requests_answered_once_over` |
| D1.2 | A `DONE` without an answer | Refused by `data_requests_answered_once_over` |
| D1.3 | `pk_app` changes the time of asking, the kind, the owner or the id | "permission denied" |
| D1.4 | A second answer of a `DONE` row, its time moved, and `STARTED` as an answer | Refused by the trigger `data_requests_only_answer` |
| D1.5 | The table owner changes the time, the kind, the owner or the id, each together with an answer | Refused by the trigger; the answer alone is allowed |
| D1.6 | Which rights `pk_app` has | `INSERT SELECT` on the table, `UPDATE` only of `answered_at` and `status`, and `DELETE` is "permission denied" |
| D1.7 | Deleting an account | Its requests go with it, and another account's stay |

## Everything else of the API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| A1.1 | `EmailTemplatesTest` | The email's subject, its whole text with the time in India and the link to a new password, and the button in its HTML |
| A1.2 | `ServiceContractsTest` | `DataExportApi`, `CartDataApi`, `AuditHistoryApi`, `SuppressionsApi.of` and their records can cross a network |
| A1.3 | `ServiceBoundariesTest` and `ServiceDependenciesTest` | Identity calls no other service, and `app` only puts the parts together |
| A1.4 | The API's description | Holds the address and every part of the file, and `make gen-api` leaves nothing to commit |
| A1.5 | The page "History of changes" | Has words and the group "Accounts" for `USER_DATA_EXPORTED` (`pnpm typecheck` of `words.ts`) |

## The website (`make ci-web`)

Component tests with Vitest and the stand-in API.

| Id | Case | Expected |
|---|---|---|
| W1.1 | Pressing "Download a copy of my data" | One `POST`, one file `polluxkart-my-data-<day in India>.json` of the type JSON, with exactly what the API answered, two spaces at each level, and no link left on the page. "Your copy is downloading." as a status |
| W1.2 | The file, 40 seconds later | The browser lets it go, and not before |
| W1.3 | A sixth copy | The sentence of the limit in an alert, and no file |
| W1.4 | Not signed in, or the API is away | The reason in words, and no file |
| W1.5 | A press that works, then one that is refused | The status goes away, and one file only |
| W1.6 | The sentence above the button | Names what is in the copy, the email, and five a day |
| W1.7 | `/account` | A part "Your data" with the button, which asks for nothing until it is pressed. It is not there when the page fails |
| W1.8 | `fileDayInIndia` | The next day in India from 18:30 UTC, and the month before the day |
| W1.9 | A press that the API refuses, then one that works | The refusal goes away, and one file is saved |
| W1.10 | The look of the button | The same as the other quiet buttons of the account page, such as "Sign out" |

## In real browsers (`make ci-e2e`)

`data-export.spec.ts`, against the whole shop in containers, on the phone, the iPhone and the laptop, with `look()` on each page.

| Id | Case | Expected |
|---|---|---|
| E1.1 | A new shopper with an address opens `/account` | The part "Your data" with its sentence |
| E1.2 | They press the button | The browser downloads `polluxkart-my-data-<today in India>.json`, and the page says "Your copy is downloading." |
| E1.3 | The file | Their email address, their address, the terms, and AWS. Neither the password nor the value of any cookie that opens the account |
| E1.4 | The inbox | "You downloaded a copy of your PolluxKart data", after the email of the registration |

## Planted mistakes

`m166.py` for `mutate.py`, and `w166.py` for `mutate_web.py`.
What they print goes into `r166.txt` and `rw166.txt` in the build folder, and the second runs into `r166b.txt` and `rw166b.txt`.

The API's are grouped as the code is: the limit (7), the record, the email and the log (8), identity's part (11), cart's (4), audit's (7), the file (9), the email's text (1) and the rules of the database (13).
The website's are the button (17), and the page, the sentence of the limit and the name of the file (5).

## Seen failing

82 mistakes were planted one after another: 60 in the API and 22 in the website.
Each run began with "without a mistake", which nothing noticed, as it must.

Six in the API went unnoticed the first time, and five of them showed a case that the tests had left out.

- **One count of copies for all accounts** (T3.8).
  Only Priya ever reached the limit, so a count that forgot whose copies it counted looked right.
  Rahul now gets his copy after Priya's sixth is refused.
- **A failed copy written down as made, and a request answered by another account** (T2.8, T2.9).
  Through the address, a copy only fails when the database is away, which no test can bring about there.
  The tests now call `DataExportApi` itself, as `app` does.
- **A closed account called open, and an app for codes that never showed a first code** (T2.10).
  A closed account cannot sign in, and the admin of the test had a finished app.
  The test now reads the account's part directly.
- **Everybody's addresses** went unnoticed because the planted change hit the first of two identical queries, the one of the address book, and not the one of the copy.
  Aimed at the copy's own query, T1.1 noticed it.

One more, a deleted account that keeps its requests, broke every test at its start, because each test begins by deleting every account.

Two in the website went unnoticed the first time.

- **An old refusal that stays above the button after a press that works** (W1.9).
- **A button that stands out as the page's main action** (W1.10): no test compared its look.

Before the first run, three gaps were closed that a reading of the tests showed: the history is compared whole and in its order (it had only been searched for some entries), the change of the status is read, and a guest's cart stands in the shop while the copies are made.
Two entries of the history at the same moment had no fixed order, which made the first exact comparison fail now and then; the test now moves its clock a second between them.

After the new tests, every one of the 82 was noticed.
