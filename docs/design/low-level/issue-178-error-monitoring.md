# E18-04 Reports of unexpected errors, sent to Sentry without personal data

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-26), in `api/app/` and `web/src/lib/api/`.**
Nothing is sent yet: the owner makes the account at Sentry when staging is built (#85), and until then the setting stays off.
Ticket: #178 (E18-04), part of epic #28.
Test plan: [../test/issue-178-error-monitoring.md](../test/issue-178-error-monitoring.md)

## Words used below

- **Sentry:** a company that collects reports of errors, puts equal ones together, and writes an email when a new one comes.
- **Report:** what we send to Sentry about one error. Sentry calls it an event.
- **Exception:** how a program says that it cannot go on. It has a type, such as `NullPointerException`, and a message.
- **Stack trace:** the list of functions that were running when it happened, the nearest first. Each line of it is a **frame**.
- **Personal data:** whatever tells who somebody is, such as a name, an email, a phone number, an address, or an internet address (IP).
- **Allow-list:** a list of what may pass. Everything that is not on it stays behind. The opposite, a list of what may not pass, lets through whatever nobody thought of.
- **DSN (data source name):** Sentry's word for the address of a project, with the key that lets somebody send reports to it.
- **SDK (software development kit):** the library that a company offers for using its service.
- **Request id:** the number of one request, which stands on all its log lines and on the error page (#62).
- **Minified code:** the website's code as browsers get it, with short names and no line breaks.
- **Source map:** a file that says which line of our code each place of the minified code came from.
- **Session replay:** a film of what a visitor saw and did, which Sentry can record.
- **CSP (Content Security Policy):** a header that tells the browser which addresses a page may talk to.

## What was already decided before this document

All by the owner on 2026-12-22, in answers on #178:

- **Sentry, on its free plan only,** with the reports kept in the EU, and named in the privacy policy (#169).
- **Personal data is taken out of every report before it leaves the shop.**
- **At the monthly limit, reports pause until the next month.** There is no paid plan.
- **Errors in shoppers' browsers are reported too.**
- Only the owner has access, and gets the messages (delegated choice, same day).

## Why

Without reports, the shop learns of an error when a shopper complains, and most never do.
The log has every error of the API, but nobody reads it, and it has nothing of what breaks in a browser.
An outside service sees whatever we send, so what we send has to be right by its construction and not by everybody's care.

## The change

### What a report holds, and nothing else

`ErrorReport` is the allow-list. A value without a place in it cannot be sent, and a value of another form than its place wants is left out.

| Field | Such as | Its form |
|---|---|---|
| Time, environment, commit id | `staging` | From the settings |
| Which program | `api`, `browser`, `website` | One of the three |
| Each exception, and up to 4 causes | `java.lang.IllegalStateException` | A name of code: no spaces |
| Its frames, the nearest 60 | class, function, file, line | Names of code and numbers |
| `event`, `code`, `listener`, `job`, `logger` | `request_failed` | Names that we gave |
| `method`, `route` | `/api/v1/orders/{number}` | The pattern of the address, never the address |
| `request_id` | a UUID | Only one that we made. A caller may name its request, also with a phone number |
| `page` | `/orders` | The folders of our own pages |
| `reference` | `3023618742` | The number on the shopper's error page |
| `browser` | `Chrome on Android` | A name from our own list |

**The message of an exception is not in it.**
Messages are written for our log, and can repeat what somebody typed: `Unrecognized token 'Asha'`.
No filter can tell that from a harmless one.
The report has the request id instead, and the log line with that id has the message.

**Sentry must not add anything either.** By itself it notes the internet address that a report came from.
Each report says `infer_ip: never`, and the address would be our server's anyway.

### The API

1. `ReportedLines` listens to our log. **Every line at the level `ERROR` is one report.**
   Our rule for that level is "a person must look at it", so there is no second place where somebody has to remember Sentry.
   An expected refusal, such as a 404 or a 409, is logged as `INFO`, and is no report.
   Hibernate logs every refusal of the database too, also one that our code expects and answers with a 409. It does so as `WARN`, and a test notices when a new version changes that.
2. `ErrorReports` decides whether it goes out, and hands it to one thread of its own. **The request never waits.**
   At most 100 reports wait there. When there are more, the new one is dropped.
3. `SentryGateway` sends it. It waits 2 seconds for a connection and 5 for the whole answer, follows no redirect, and never tries again.
   When Sentry says 429 (too many), it is quiet for as long as Sentry's `Retry-After` header says, or for 60 seconds.
   A report that did not arrive is a `WARN` line, `error_report_not_sent`, and never an `ERROR`, which would be reported too.

### How many

The free plan takes 5,000 errors a month, and one broken page can fail a thousand times an hour.

| Limit | Number |
|---|---|
| The same failure | once an hour |
| All reports of the API | 100 a day |
| All reports of the website | 50 a day |

That is 4,650 in the longest month, so the limit of the plan is not reached by one copy of the shop.
Staging shares the plan and sends little. If both together reach the limit, reports pause until the next month, as the owner decided.
Two failures are the same when the program, the names and the nearest line of our own code are the same.
The counts are in memory, so a restart begins them anew.

### The website

The website never talks to Sentry. **It tells our own API, at `POST /api/v1/error-reports`,** and the API passes it on by the same way as its own.

- **In the browser,** `instrumentation-client.ts` listens for errors that nobody caught, and `app/error.tsx` tells of the ones that took a page away.
- **On the server,** Next.js calls `onRequestError` in `instrumentation.ts`.
- `lib/api/error-report.ts` takes the kind of the error and the frames in our own files out of it, and never the message.

Not reported, because it is no fault of our code or is reported already:

| What | Why |
|---|---|
| A call that the API answered with an error | An expected answer, or the API has reported its own |
| A connection that broke off in a browser | The shopper's network |
| An error with a `digest` in the browser | It happened on our server, which told of it |
| Errors without a frame in our own files | Browser extensions, and scripts of others |

`page` is only the first folder, such as `/orders`, because the rest can be the number of an order. An address that does not exist becomes `/other`.

The endpoint is open to everybody, like every address that a browser calls without an account:

- Every field has a form that no email address and no sentence fits. Anything else is a 400, and what it said is logged nowhere.
- One internet connection may send 10 in 10 minutes, then it gets a 429.
- The log line is a `WARN`, `website_error`, because a stranger can make one up, and must not be able to wake anybody.
- Made-up reports can use up the website's 50 a day, and never the API's 100.
- It needs no CSRF token (the proof that a call comes from our page), because it changes nothing for anybody, and a page that broke may have none.

### Reading the minified code

A report from a browser says `0-pc448.js`, line 1, column 3482.
The build now writes source maps next to the scripts, and Sentry fetches them from our own address to show our own lines.
A shopper's browser never loads one. They make the website's image 8 MB larger.
Our code is public on GitHub, so they give nothing away.

A report from the website's **server** names only the minified place.
Its maps are not public. Putting them into the image did not help: Node's `--enable-source-maps` changed no line of the trace in a trial, because Next.js writes its own.
The page, the kind of the error, and the reference number in the log are enough to find it.

### Settings

| Setting | On a laptop and in checks | On a server |
|---|---|---|
| `POLLUXKART_SENTRY_SEND` | `false` | `true` |
| `POLLUXKART_SENTRY_ADDRESS` | empty | The DSN, from the secrets store |
| `POLLUXKART_SENTRY_ENVIRONMENT` | `local` | `staging` or `production` |
| `POLLUXKART_SENTRY_COMMIT` | empty | The commit id of the image |

- `SEND` has no default, so a server cannot forget it: the shop does not start without it.
- With `true`, each of the others must be right, or the shop does not start and names the one that is wrong.
  An error monitor that is silently off is found out on the day it is needed.
- The address must be in the EU region (`.ingest.de.sentry.io`). Sentry fixes the region when the account is made, and never moves it.
- With `local`, a stand-in on the same machine is allowed too, so that a developer can look at a report ([infra/compose/README.md](../../../infra/compose/README.md)).
- The website has no setting. It always tells the API, and the API decides.

### When the shop itself is down

The website's server cannot reach the API then, so its error stays in its own log.
That is no gap: the alarm on the health check (#177) says that the shop is down, louder and sooner.

## What it costs

| | |
|---|---|
| Money | Nothing |
| Each page for shoppers | 1 KB more script. The largest page is at 172 KB of the 180 allowed |
| New libraries in the shop | None. Sentry's own Java library is in the tests only, where it reads our reports as Sentry does |

## What else was possible

| Instead | Why not |
|---|---|
| Sentry's own SDK in the API and the website | It collects what its newest version finds useful. Since version 11 the one for JavaScript sends internet addresses, headers, cookies, query strings and bodies unless each is switched off, and filters them by a list of what may not pass. We would check it anew after every update. In a browser it weighs 31 KB, and the checkout has 8 left |
| Browsers send to Sentry directly | Sentry would see each shopper's internet address, the CSP would open to another company, and ad blockers stop it |
| Keep the message, and take out what looks personal | A filter for emails finds emails, and no names |
| Keep the errors in our own database, with a page in admin | Nobody is told of them, and it is down when the database is |

## Not in this ticket

- **The account at Sentry, and the real address.** The owner makes it when staging is built. The steps are in the [runbook](../../platform/runbook.md), "Error reports".
- **The check on staging with an error made on purpose.** It is written down in #85.
- **The privacy policy names Sentry:** #169.
- Alarms (#177), measuring speed with Sentry (it calls that tracing), and session replay, which records screens full of addresses.

## Sources (read on 2026-12-26)

- [What Sentry's library for Next.js collects](https://docs.sentry.io/platforms/javascript/guides/nextjs/data-management/data-collected/)
- [Where Sentry stores data](https://docs.sentry.io/organization/data-storage-location/): reports in the region that was chosen. Accounts of its users, keys and usage numbers are in the USA also then.
- [The plans and their limits](https://docs.sentry.io/pricing/)
- [The form of a report](https://develop.sentry.dev/sdk/data-model/envelopes/), and [when to be quiet](https://develop.sentry.dev/sdk/expected-features/rate-limiting/)
