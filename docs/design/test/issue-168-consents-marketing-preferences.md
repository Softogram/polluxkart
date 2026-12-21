# Test plan: E16-09 Consents and the marketing preference

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-22).**
Ticket: #168 (E16-09).
Design: [../low-level/issue-168-consents-marketing-preferences.md](../low-level/issue-168-consents-marketing-preferences.md)

## Words used below

- **Consent record:** one row of `identity.consents`, one "yes" from its start to its end.
- **Purpose:** what a consent is for: `TERMS_AND_PRIVACY` or `MARKETING_EMAILS`.
- **Withdraw:** to end a "yes". The row stays, with the time it ended.
- **Registration:** what the form to make an account sent, kept until its link is opened (#91).
- **`pk_app`:** the database login of the running shop, with only the rights it needs.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **CSRF token:** the secret that every change must carry, so another website cannot make it.
- **Admin sweep:** `WhoMayCallWhatTest` (#100), which calls every address of the API as every kind of visitor.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **axe:** a checker of accessibility that every browser test runs on each page through `look()`.
- **Planted mistake:** a small wrong change in the code, made on purpose, to see that a test notices it.

Every account is made through the real addresses of the API, or with `addAccount` of `IdentityIntegrationTest` where the test is not about signing up.
Every test reads the table back, and checks the status of each answer, also where the test is about something else.

## Signing up by email (`make ci-api`)

`ConsentsTest`, with Testcontainers, the clock that a test moves, and the inbox of `IdentityIntegrationTest`.

| Id | Case | Expected |
|---|---|---|
| S1.1 | The form with `acceptsTerms: true` and no box, then the link and the password | One record: `TERMS_AND_PRIVACY`, version `draft`, started when the form was sent and not when the link was opened, no end. No `MARKETING_EMAILS` |
| S1.2 | The same with `marketingEmails: true` | Two records, both started when the form was sent, with the same version |
| S1.3 | `marketingEmails: false`, and without the field | No `MARKETING_EMAILS` record |
| S1.4 | `acceptsTerms` missing, `false`, `null`, `"true"` and `1` | 400 `validation_failed` on `acceptsTerms`, no email, no registration |
| S1.5 | A stranger sends the form, with the box ticked, for an address that has an account | 204 as always, the email "you have an account", and the account's records stay as they were |
| S1.6 | Two forms for one address, the first with the box and the second without, and the second link is opened | The choices of the second count. The first link no longer works |
| S1.7 | The form, then 24 hours pass without the link | The registration is deleted with its choices, and no record exists |
| S1.8 | `GET /api/v1/me/consents` after S1.1 and S1.2 | `terms` with `draft` and the time of the form; `marketingEmails` `{given: false, since: null}` and `{given: true, since: <time of the form>}` |

## Signing up with Google (`make ci-api`)

`ConsentsTest`, with the stand-in for Google of #96.

| Id | Case | Expected |
|---|---|---|
| S2.1 | The first sign-in with Google | One record `TERMS_AND_PRIVACY` with `draft` and the time of the sign-in, no `MARKETING_EMAILS` |
| S2.2 | The second sign-in of the same person | No new record |
| S2.3 | An account made with email and password that is linked to Google now | No new record: its record of the form stays the only one |

## The marketing choice (`make ci-api`)

`ConsentsTest`, for a signed-in shopper.

| Id | Case | Expected |
|---|---|---|
| M1.1 | `PUT .../marketing-emails` `{given: true}` | 204. A new record with the current version, the time, and no end. `GET` says `{given: true, since}`. `ConsentsApi.holds` says `true`. One audit entry `USER_MARKETING_EMAILS_ALLOWED` by the shopper, with the account as subject |
| M1.2 | Then `{given: false}` | 204. The same record gets its end, and keeps its start and version. `GET` says `{given: false, since: <the end>}`. `holds` says `false`. One audit entry `USER_MARKETING_EMAILS_STOPPED` |
| M1.3 | Then `{given: true}` once more | A second record. The first keeps its end. The history is both, oldest first, and `GET` follows the newest |
| M1.4 | A choice that is so already: `true` twice, and `false` for somebody who never said yes | 204, and nothing new: no record, no end moved, no audit entry |
| M1.5 | `given` missing, `null`, `"yes"`, `1`, and a body that is no JSON | 400 `validation_failed` or `malformed_body`, and nothing changed |
| M1.6 | Without signing in: `GET` and `PUT` | 401, and nothing changed |
| M1.7 | `PUT` without the CSRF token | 403 `csrf_invalid`, and nothing changed |
| M1.8 | Two shoppers: Priya says yes, Rahul stays without | Rahul's `GET` and `holds` say no, and his records are untouched. Priya's stop does not touch Rahul's yes either |
| M1.9 | 10 presses of `{given: true}` at the same moment | Every answer 204, one record, one audit entry |
| M1.10 | 10 of `{given: true}` and 10 of `{given: false}` at the same moment | Every answer 204, and afterwards at most one record without an end |
| M1.11 | The 21st change in one hour | 429 `rate_limited` with `Retry-After`, and nothing changed. Another shopper still chooses. An hour later it works again |
| M1.12 | Stopping offers of an account that agreed to the terms | Only the record of offers ends. The terms still hold |
| M1.13 | Terms of another version, then ended, written straight into the table | `GET` shows that version, and then no terms at all |
| M1.14 | A stop that the clock places a second before its yes | 204, and the record ends at its own start, never before it |

## The rules of the table (`make ci-api`)

`ConsentsTest`, with rows sent straight to the database as `pk_app`, each breaking one rule only.

| Id | Case | Expected |
|---|---|---|
| D1.1 | A purpose `NEWSLETTER` | Refused by `consents_purpose_known` |
| D1.2 | A version `''`, `'Draft'`, `'a b'` and one of 41 signs | Refused by `consents_policy_version_form` |
| D1.3 | An end before the start | Refused by `consents_ends_after_start` |
| D1.4 | A second record of one purpose without an end | Refused by `consents_one_open_uq` |
| D1.5 | Changing the start, the version, the purpose, the shopper or the id of a record, each together with an end | Refused by `consents_only_end`, or the shop has no right to change that column |
| D1.6 | Ending a record that has ended, taking an end away, and a change of an open record that does not end it | Refused by `consents_only_end` |
| D1.7 | Which rights `pk_app` has | `INSERT SELECT` on the table and `UPDATE` only of `withdrawn_at`. `DELETE` is "permission denied" |
| D1.8 | Deleting an account, as `pk_app` | Its records go with it, and those of another account stay |

## Everything else of the API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| A1.1 | The admin sweep | Both new addresses are for whoever is signed in, and stand in `WhoMayCallWhatTest` |
| A1.2 | `RequestRulesTest` | `PUT /api/v1/me/consents/marketing-emails` needs the CSRF token |
| A1.3 | `ServiceContractsTest` | `ConsentsApi` and `ConsentPurpose` can cross a network |
| A1.4 | The logs of every test of `ConsentsTest` | Never the email address or the password, as `IdentityIntegrationTest` checks after each test |
| A1.5 | The API's description | Holds both addresses and the two new fields of the form, and `make gen-api` leaves nothing to commit |
| A1.6 | The page "History of changes" | Has words and the group "Accounts" for both new actions (`pnpm typecheck` of `words.ts`) |

## The website (`make ci-web`)

Component tests with Vitest and the stand-in API.

| Id | Case | Expected |
|---|---|---|
| W1.1 | `/register` when it opens | The box "Send me offers and news by email" is not ticked, and no box on the page is |
| W1.2 | Sending it without touching the box | The body is `{email, password, acceptsTerms: true, marketingEmails: false}` |
| W1.3 | Ticking the box, then sending | `marketingEmails: true` |
| W1.4 | The sentence above "Create account" | Names the terms and the privacy policy, with links to `/terms` and `/privacy` |
| W1.5 | "Continue with Google", on `/register` and `/login` | The sentence for Google under it, with both links |
| W2.1 | The choice on `/account`, without a yes | "You have not asked for offers and news by email." and the button "Send me offers and news by email" |
| W2.2 | Pressing it | One `PUT` with `{given: true}`, then the page is read again and says "Saved." |
| W2.3 | With a yes | The date in Indian English, and the button "Stop offers and news by email". Pressing it sends `{given: false}` |
| W2.4 | Both buttons | The same kind of button, so neither answer stands out |
| W2.5 | The API refuses or cannot be reached | The reason in words in an alert, and the choice as it was |
| W2.6 | The terms on `/account` | The date and both links. Nothing about the terms when `terms` is `null` |
| W2.7 | The page `/account` in `addresses.test.ts` | Still answers with its title, and asks for `/api/v1/me` and `/api/v1/me/consents` with the visitor's cookie |
| W2.8 | A press that works, then one that the API refuses | "Saved." goes away, and a stop never names a day |

## In real browsers (`make ci-e2e`)

`consents.spec.ts`, against the whole shop in containers, on the phone, the iPhone and the laptop, with `look()` on each page.

| Id | Case | Expected |
|---|---|---|
| E1.1 | Making an account on `/register` | Every box is empty when the page opens, the sentence and its links stand above the button, and the account is made through the link in the inbox |
| E1.2 | `/account` of that account | "You have not asked for offers and news by email." and the terms with today's date |
| E1.3 | "Send me offers and news by email", then "Stop offers and news by email" | Each is one press, the sentence changes and says the date, and after a reload the page still says the same |
| E1.4 | Making an account with the box ticked | `/account` says at once that they asked for offers |
| E1.5 | The first sign-in with Google, from `/login` | The sentence for Google stands under its button, and `/account` shows the terms with today's date and no offers |

## Planted mistakes

`m168.py` for `mutate.py`, and `w168.py` for `mutate_web.py`.
What they print goes into `r168.txt` and `rw168.txt` in the build folder.

The API's are grouped as the build is: the sign-up (13), the choice (8), the reading (12), the addresses and the JSON (3), and the rules of the database (16).
The website's are the form (14) and the account page (16).

## Seen failing

82 mistakes were planted one after another: 52 in the API and 30 in the website.
Each run began with "without a mistake", which nothing noticed, as it must.

Thirteen in the API went unnoticed the first time, and each showed a case that the tests had left out.

- **A limit of 21, and one limit for all accounts together** (M1.11).
  The test counted up to the constant itself, so it moved with it.
  It now counts to 20, and Rahul still chooses after Priya's 21st is refused.
- **The oldest record decides** (M1.3).
  The test of yes, stop and yes again read the records, but not the answer of `GET` after the second yes.
- **Ended terms still shown, and a version other than the agreed one** (M1.13).
  Every account has the version `draft` and no way to end its terms, so nothing told them apart.
  A test now writes terms of `2027-01-15` straight into the table, reads them, ends them, and reads no terms.
- **A stop that also ends the terms** (M1.12).
  The test of the stop used an account without a record of its terms.
  It now stops the offers of an account made through the form.
- **An end before the start, when the clock stands a second behind** (M1.14).
  `greatest(:at, granted_at)` had no test.
  The test moves the clock back a second between the yes and the stop.
- **The trigger without its check of the version, the start, the shopper or the purpose** (D1.5).
  Each change of the test left the end empty, so the rule "only the end" refused it first.
  Each change now writes the end too, so only the rule of its column can refuse it.
- **The trigger without "a change must end the record"** (D1.6).
  A test now sends a change of an open record that does not end it.

The planted mistake "records outlive the account" was reported against a test of `RegistrationTest` only.
Run alone, D1.8 fails on it too, at the delete, with the refusal of the foreign key.

In the website, four went unnoticed and one was not found, because `pnpm format` had broken its line in three.

- **"Saved." left standing when the next press fails** (W2.8).
  The test of a refusal began without a press that worked.
- **The day of a stop shown as the day of asking, the day of the terms as that of the offers, and the other way round** (W2.6).
  The page test used the same moment for both records.
  It now uses two days, one of them in the evening in London, which is already the next day in India.
- **The day of a stop passed on, when it is not shown.**
  This one changed nothing that a shopper sees, so the code changed instead: the page passes the day of the last choice, and only a yes names it.

After that, a test noticed every mistake, in the API and in the website.

The browser tests found one real mistake that no planted one had: every page with the sentence logged a 404 in the browser's console, and failed.
Next.js loads the page of a link before it is clicked, and `/terms` and `/privacy` answer "not found" until #170.
The two links now stand in one piece, `TermsAndPrivacy`, with `prefetch={false}`, which loads them only on a click.

## What is deliberately not covered

- **Asking again for a new version of the texts:** nothing is built for it, because there is only one version (design, "The policy version").
- **The box of option 2 and the page after Google:** not built, until the owner answers.
- **Sending offers:** nothing sends any.
- **A real Google:** the stand-in of #96 answers for Google, as in every other test of signing in with Google.
