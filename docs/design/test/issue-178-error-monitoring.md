# Test plan: E18-04 Reports of unexpected errors, sent to Sentry without personal data

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-26).**
One check waits for staging: an error made on purpose there, which arrives in the owner's real account (#85).
Ticket: #178 (E18-04).
Design: [../low-level/issue-178-error-monitoring.md](../low-level/issue-178-error-monitoring.md)

## Words used below

- **Report, frame, minified code, source map:** as in the design.
- **Stand-in for Sentry:** a small server inside the tests (`SentryStandIn`), which keeps every byte it gets, and can refuse, break, stay silent, or stop in the middle of an answer. **Nothing in any test reaches the real Sentry.**
- **Unit test:** a test of one piece of logic, with no database and no network.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in a throw-away container, and asks it over HTTP.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `ErrorReportTest` in `api/app` | `make ci-heavy` |
| Integration | `ErrorReportsTest`, and the changed `SettingsTest` and `WhoMayCallWhatTest` in `api/app` | `make ci-heavy` |
| Website, small parts | `error-report.test.ts`, `report-in-browser.test.ts`, `report-on-server.test.ts` in `web/src/lib/api/`, and `web/src/app/error.test.tsx` | `make ci` |
| Website, as it is built | `web/tests/addresses.test.ts` | `make ci` |
| Browser | `web/e2e/error-reports.spec.ts`, on an Android phone, an iPhone and a laptop | `make ci-heavy` |

## The acceptance criteria

| The ticket asks | Shown by |
|---|---|
| One report for an unexpected error, with environment and commit, and without email, name, address, cookie, token, query string or body | A1, A2, B1 |
| None for an expected 404 or 409 | A4 |
| An error in a browser is reported without personal data, and session replay is off | A9, W2, B1, B2. There is no code of Sentry in the page that could film anything |
| Staging and production do not start when reports are on without an address. Nothing is sent from a laptop or a check | S1, A15 |
| Requests succeed while Sentry cannot be reached | A7, A8 |

## The API with a stand-in for Sentry (`ErrorReportsTest`)

"Asha pays" is a request with her email, name, card and phone number in the query string, the body, a cookie, the `Authorization` header and the browser's name, and with a caller's own request id. The exception's message repeats some of them.

| Id | Case | Expected |
|---|---|---|
| A1 | Asha pays, and an exception with a cause is thrown | One report, with environment, commit, request id and route, our own frame marked as ours, and both exceptions. None of Asha's details is in any byte that arrived. The log line with the same request id has the message |
| A2 | The names of all fields in that report, and of all headers | Exactly the written list. A new field fails this test, and needs a reason |
| A3 | Sentry's own Java library reads a report of an exception, of a log line and of the website | It knows every field |
| A4 | Refusals: 401, 403, 404, 405, and 409, also from a constraint of the database | No report |
| A5 | The same failure twice, then an hour later | One report, then a second one |
| A6 | A job that fails; an `ERROR` line without an exception | One report with the job's name; one with the name of its event |
| A7 | Sentry answers 500, says nothing, or stops halfway | The shopper's answer comes at once, the log has the warning `error_report_not_sent`, and the warning is no report |
| A8 | Nobody is at Sentry's address | The same |
| A9 | An error of a browser is told to the API | 204; one report with page, browser and the full address of the script, so that Sentry finds its map; a `WARN` line in the log |
| A10 | An error of the website's server | One report with its reference number |
| A11 | Eleven spoiled reports: an email as the name, a query string in the page, digits in the page, a sentence, and more | 400 each, and no report |
| A12 | Eleven from one connection; then 100 made up of the website | The eleventh is 429; after 50 of the website none of it goes out, and the API's next one does |
| A13 | Sentry answers 429 with `Retry-After`, without it, and with nonsense in it | Quiet for exactly that long, otherwise 60 seconds, and then it sends again |
| A14 | The program stops while 20 reports wait for a slow Sentry | All of them still arrive |
| A15 | Reports are off | Nothing is sent, and the error is in the log |
| A16 | The budgets of a day, times 32 | Less than the 5,000 a month that are free |
| A17 | A library logs an error with text about Asha, and names no event | A report with the name of the library, and nothing of the text |
| A18 | Sentry's answer names another address | Nothing goes there, because it may be outside the EU |
| A19 | Everything breaks at once while Sentry says nothing | What finds no place is dropped, nobody notices, and the program still stops within 10 seconds |

## The allow-list (`ErrorReportTest`)

| Id | Case | Expected |
|---|---|---|
| L1 | A usual value for each fact | Kept |
| L2 | An email, a full name, a phone number with its country, an internet address, an address with a query string, and a sentence, for **every** fact | Left out |
| L3 | A request id that a caller chose | Left out |
| L4 | A class, function or file whose name is a sentence | `?` in its place |
| L5 | 500 frames and 10 causes | The nearest 60, and the first 5 |
| L6 | Two failures with another nearest line of ours; the same with other lines of a library | Two failures; one |

## The settings (`SettingsTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | `staging` and `production` with reports on, and no address | The shop does not start, and names the setting |
| S2 | Another region, no encryption, another company's address, a stand-in in production, another environment, a commit that is none | The same, and no value is printed |
| S3 | `POLLUXKART_SENTRY_SEND` missing or no truth value | The same |
| S4 | A stand-in with `local` | Accepted, and the key is not printed |

## The website

| Id | Where | Case | Expected |
|---|---|---|---|
| W1 | `error-report.test.ts` | Stack traces as Chrome, Node, Safari and Firefox write them | The same frames |
| W2 | the same | A message, a function name and an error's name with a person in them | None of it is told |
| W3 | `report-in-browser.test.ts` | An error on `/orders/PK2612-00042?email=...#token` | One report, with the page `/orders` |
| W4 | the same | A refusal of the API, a broken connection, a browser extension, another website, the server's own error | No report |
| W5 | the same | The report does not arrive | No second error |
| W6 | the same | The first folder of every page in `src/app` | Is on the list of pages, so none is reported as `/other` by mistake |
| W7 | `report-on-server.test.ts` | An error on the server, an answer of the API, an API that is gone | Told; not told; told, and harmless when it does not arrive |
| W8 | `addresses.test.ts` | The built website breaks on a product, asked with an email, a cookie and a browser's name | Status 500, and reports without any of them |
| W9 | the same | A 404, and a session that ended | No report |
| W10 | the same | The script of a page | Has a source map at the address that it names |
| W11 | the same | Every page for shoppers | Still at most 180 KB of scripts |

## In real browsers (`error-reports.spec.ts`)

Each takes away something that our code needs, on a page with an email in its address.

| Id | Case | Expected |
|---|---|---|
| B1 | A press of a button fails | One report that the real API takes, without the email, and the page stays |
| B2 | A part of the page fails as it opens | The shopper reads "Something went wrong on our side.", and it is reported once |

## Tried by hand in the running shop

On 2026-12-26, with `make up` and a stand-in for Sentry on the laptop. Nothing reached the real one.

| What was done | What came |
|---|---|
| B1 and B2 on an Android phone, an iPhone and a laptop | Reports from Chrome and from Safari's engine, each with the browser, the page and the place in our code. The laptop's failures were the phone's, so they were not sent a second time |
| A table with another name for a minute, and requests with an email in the address, a cookie and a made-up browser's name, as the [runbook](../../platform/runbook.md) says for staging | One report for each address that failed, with the commit id and the stack trace, and with nothing of the email, the cookie or the name |
| The same with a Sentry that says nothing, and with none at all | The same answers after 10 to 40 milliseconds, as with one that answers. The log says `error_report_not_sent` |
| A page of the website that failed because the API did | The API's report only, not a second one of the website |

## Planted mistakes

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed.

**The API: 60 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| What may leave the shop: a fact of any form, a name that is a sentence, a new field, a new header, the message of the exception, the text of a line of the log | L1 to L6, A1, A2, A17 |
| Which line of the log is a report: also a warning, also a refusal, no name of the job, no route | A1, A4, A6 |
| How many and how fast: the same failure again and again, one budget for both, a request that sends it itself, a stop that drops what waits, a full queue that throws | A5, A7, A12, A14, A16, A19 |
| How Sentry is asked: no time limit, no silence after 429, a redirect that is followed, a report that did not arrive as an error of the log | A7, A13, A18 |
| What the website tells: any name, any page, any function, no limit for one connection, only with a token of our page | A9 to A12 |
| The settings: on without an address, another region, a stand-in in production, off when it is not said | S1 to S4 |

**The website: 32 mistakes, all noticed in the end.**

| Mistakes, for example | Noticed by |
|---|---|
| What an error tells: its message as its name, any function, Safari's form not read | W1, W2 |
| Which error is told: a refusal of the API, a browser extension, the same one each time | W3, W4, W7 |
| The page: the whole address, a page that is missing on the list | W3, W6 |
| The built website: its server says nothing, no source maps | W8, W10 |

**Nine went unnoticed at first,** and each made a test sharper:

- Three in the website: a refusal whose stack trace names our own code, and a second error when the report itself fails, in the browser and on the server.
- Six in the API: A14, A17, A18 and A19 came out of them, and a row of A4. Reports that are off had two guards that hid each other, so one was taken out.

A seventh in the API showed code that did nothing: a rule for a logger of Hibernate, which writes no errors in this version. The rule is gone, and A4 notices if a new version changes that.

**GitHub noticed one more, and it was no planted one.** The test that each credit note is told of once counted on the order in which two threads deliver events.
It and its twin for invoices now look at the list of what is to be delivered, which is written together with the paper.

**A test of our own failed now and then,** and the planted mistakes showed it. A13 moved the clock on while a report still waited for its thread, and a stop left that thread running for a moment.
A13 now asks the sender directly, a stop waits until its thread has ended, and `ErrorReportsTest` passed ten times in a row.

## See also (do not follow recursively)

- [../low-level/issue-62-request-id-and-json-logs.md](../low-level/issue-62-request-id-and-json-logs.md) - the request id and the log that a report leads to
