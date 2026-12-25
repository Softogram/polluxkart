# Runbook

Parent: [platform/](README.md) | Index: [docs/](../README.md)

**Status: CURRENT STATE as of 2026-09-13.**
Operating the store: where it stands today, where private details live, and what to do when something breaks.
Sections for the rebuilt system are filled in as each part ships.

## Current state (2026-09-13)

- The store is in maintenance: `polluxkart.com`, the first version's address, shows a static page and takes no orders.
  The owner keeps the address for the new shop (owner decision, 2026-12-23).
- The first version's backend server is being retired, and its API address removed from DNS.
- No rebuilt service is deployed yet.

## Where private operational details live

This repository is public.
Account ids, resource ids, DNS records, the status of any credential, and step-by-step infrastructure changes are kept in a private operations reference on the owner's machine, outside every git repository:

`~/softogram/POLLUXKART_OPERATIONS.md`

It is not backed up by git, so it must be kept current the same day anything changes.
Never copy its contents into this repository.

## Publishing or updating the maintenance page

Follow `ops/maintenance/README.md` in the repository.

## Board sync GitHub App

**Off since 2026-12-20:** the workflow `board-sync` is switched off, so cards do not move by themselves, and `make board-check` may report differences.
Only the owner decides to switch it on again.
Then: enable the `board-sync` workflow, and give it back its triggers `issues` and `schedule` (see [the design](../design/low-level/issue-33-board-label-sync.md)), with the two tests that refuse them.

The `board-sync` workflow moves cards on the PolluxKart project board to match each ticket's stage label.
GitHub's built-in workflow token cannot change an organisation project, so this uses a GitHub App.

### Create the App (once)

1. In the Softogram organisation, create a GitHub App named `polluxkart-board-sync`.
2. Permissions: repository Issues read and write, Metadata read; organisation Projects read and write. Webhooks off.
3. Install it only on `Softogram/polluxkart`.
4. Store the App's id as the Actions variable `BOARD_SYNC_APP_ID`, and its private key as the Actions secret `BOARD_SYNC_PRIVATE_KEY`.
5. Record the App id and the date the key was created in the private operations reference, never in this repository.

### Rotate the key

Create a new private key on the App, put it in `BOARD_SYNC_PRIVATE_KEY`, then delete the old key on the same day. Record the rotation privately.

### A red `board-sync` run

Open the failed run. If the token step failed, the App is missing, uninstalled, or the key is wrong. If the script step failed, it names the ticket and the problem (no stage label, two stage labels, or "re-apply the approval by hand"). Fix that ticket's labels; the next event or the nightly run will retry. Installation tokens expire within an hour and are not stored.

## Branch rulesets

The files in `.github/rulesets/` are the source of truth.
Apply them from a clone with an admin GitHub login.
The rules of `development` have been on since September 2026, and those of `main` since 2026-12-20.
Neither branch requires a check, because `make pr-check` asks for the heavy ones, and `make ci` fails if a file asks for one.

Nothing on GitHub refuses a pull request into `main` that does not come from `development`.
Run `make pr-check PR=<number>` before a release. Only the owner can merge it.

Writing the files to GitHub:

```
make rulesets-apply RULESETS=development
make rulesets-check
```

That also writes the four repository merge settings (squash on, merge commits on, rebase off, "Update branch" on).

Later rule changes: open a pull request, merge it, then apply the named rulesets that changed.
`make rulesets-apply` with no `RULESETS` applies all three.
`make rulesets-apply-dry-run` prints the planned writes and changes nothing.

The `rulesets-drift` workflow is switched off, so run `make rulesets-check` after every change.
When it reports a difference, either someone edited a ruleset in the website, or a merged change has not been applied yet.
Run `make rulesets-check` with an admin login to compare bypass lists too, then apply if the files are right.

In a genuine emergency the owner can switch a ruleset's enforcement off in GitHub settings, merge, and switch it on again. `make rulesets-check` shows the gap if it is left off.

## Handling secrets

- Development keys go only in a local `.env`, which git ignores.
- Server secrets go only in AWS SSM Parameter Store.
- If a secret is ever pasted into git, a document, a chat, a ticket or a log, rotate it the same day, then record the rotation in the private operations reference.

What to do when a scan finds something, by where it was caught:

| Where it was caught | It is a real secret | It is a false alarm |
|---|---|---|
| Pre-commit hook | Remove it from the file and unstage it. No commit exists, so no rotation is needed | Add an allow-list entry to `.gitleaks.toml` with a dated reason, in the same pull request |
| `make ci` | It is already in a commit, so rotate it the same day, record the rotation in the private operations reference, and remove it in a new commit | Allow-list entry with a dated reason |
| GitHub push protection | Do not bypass; remove it. If it was bypassed, it reached GitHub, so rotate the same day | Bypass with "false positive", then add an allow-list entry so gitleaks agrees |
| A GitHub secret scanning alert (the owner's email) | Rotate the same day, then close the alert as revoked | Close the alert as a false positive, with the reason |

Removing a secret in a later commit does not undo the leak: the earlier commit stays readable on GitHub.
Rewriting history to hide it is forbidden here and would not help, because forks and caches keep it.
Full details: [tools/secrets/README.md](../../tools/secrets/README.md).

## Dependency updates and code scanning

Dependabot opens one grouped pull request per ecosystem every Monday morning, and a separate one as soon as a vulnerability is published for a dependency in use.

- **Nothing has checked a Dependabot pull request,** because no check starts by itself. Run `make ci` and `make ci-heavy` on its branch, read what changed, then merge. An agent may do it; a major version bump goes to the owner (owner decisions, 2026-09-23 and 2026-12-20).
- **A grouped pull request that breaks a check** is closed, or split by commenting `@dependabot ignore <dependency>` so the rest can go in. Do not merge it red.
- **A security update needing a new major version** still arrives, because a known hole outweighs an upgrade surprise. It gets the same checks.
- **A CodeQL alert** can appear in the Security tab only after a run, and the `codeql` workflow is switched off. For one that is there already: Fix it, or dismiss it with a reason starting with today's date.
- **A Dependabot alert under `legacy/`** is closed by GitHub itself. See below.
- **A CodeQL alert under `legacy/`** can only be an old one, because CodeQL does not scan it. Dismiss it with reason "won't fix" and the comment "YYYY-MM-DD: legacy/ is the first version, kept as reference and never deployed".

Applying the settings, with an admin login, after the files merge:

```
make rulesets-apply RULESETS=development
make rulesets-check
```

The `codeql` workflow is switched off (owner decision, 2026-12-20). That command turns CodeQL default setup off. It must be off before the `codeql` workflow can upload results, because GitHub refuses results from advanced setup while default setup is on.

### Alerts from `legacy/`

Two rules on GitHub close them ([security.md](security.md), "Alerts from `legacy/`").
No file in the repository shows whether the rules still stand, so look at the alerts.
This only reads:

```
gh api "repos/Softogram/polluxkart/dependabot/alerts?state=open&per_page=100" --paginate \
  --jq '.[] | "\(.number) \(.dependency.manifest_path) \(.security_advisory.severity)"'
```

Keep `--paginate`, because one page does not hold every alert.

- **No line:** all is well.
- **A line with a path outside `legacy/`:** a real alert. Handle it as any other.
- **A line with a path under `legacy/`:** a rule is deleted, switched off or no longer matches, or `legacy/` has a new dependency file that no rule names.
  Look at Settings, Advanced Security, Dependabot rules, and compare each path letter for letter.
  Only the owner, or an agent that the owner asks, changes a rule.

When `api/` or `web/` gets its first alert, check that it stays open.
To read what the rules closed, open the alerts page with the filter `resolution:auto-dismissed`.

## Change the shop's name or address

The shop is PolluxKart at `https://polluxkart.com` (owner decision, 2026-12-23).
If the owner ever changes one of them:

1. Put them into `shop.json`, at the top of the repository.
   The address begins with `https://` and has nothing after the name.
2. Run `make shop`, which writes them into the API and the website.
3. Run `make ci`.
   It refuses a name that does not fit, and names every file that still writes an old one.
4. When it says that "a" stands before a name that begins with a vowel, write "an" there.
5. Look at the front page on a phone's screen, at one email, and at the preview picture of a link, at `/opengraph-image` of the shop on your laptop.
6. The logo's drawing holds no letter of the name (#354), so the browser tab, the iPhone's icon and the picture in emails stay as they are.

On the servers, `SITE_PUBLIC_URL` and `POLLUXKART_SITE_PUBLIC_URL` of the real shop hold the same address as `shop.json`.
While they differ, search engines are kept out.
Orders placed from then on begin with two letters of the name in `shop.json`.

## Make somebody an admin

The person creates an account on the website first, and confirms their address with the link in our email.
Then, on the server, opened with AWS Systems Manager Session Manager (a terminal in the browser that needs no open port), in the folder of the shop's compose file:

```
docker compose run --rm --no-deps api make-admin their@address
```

- Check the address before you press Enter. Whoever has that account gets the admin area.
- "Done" means that they are signed out everywhere, and an admin when they sign in again.
- "No account has this address" means that they have not created one yet, or that the address is misspelled.
- It works again later, for another admin. Have at least two, so that one can help the other.
- On your own computer, it is `make admin EMAIL=their@address`.

The addresses of the admins never go into this repository.
No page of the shop makes or removes an admin, so that nobody who gets into one admin's account can let a stranger in or shut the others out.

## Somebody stops being an admin

When somebody leaves the shop, or their account may be in the wrong hands, in the same folder on the server:

```
docker compose run --rm --no-deps api remove-admin their@address
```

- "Done" means that they are signed out everywhere, their app for codes is forgotten, and they are a shopper when they sign in again. Their orders and addresses stay.
- "Nothing has changed, because they are no admin." means that the address belongs to a shopper already.
- If their password may be known to somebody else, also ask them to choose a new one with "Forgot your password?".
- To close the account completely, an admin then disables it on the page "Accounts" in the admin area.

## An admin lost their phone

The phone shows the codes that every admin enters when they sign in. Without it, they cannot get in.
First make sure that it is really them who asks, for example by calling them. Then, in the same folder on the server:

```
docker compose run --rm --no-deps api forget-authenticator their@address
```

- They are signed out everywhere, and set up an app on the new phone when they sign in again. Ask them to do it at once, because until then their password alone is enough.
- If the phone was stolen, they should choose a new password first, with "Forgot your password?".
- The same helps when the setting `POLLUXKART_IDENTITY_AUTHENTICATOR_KEY` was lost or changed. Then every admin needs it.

## When something breaks (to be completed as systems ship)

Each entry will say how to notice it, how to confirm it, and what to do.

| Situation | Where the steps will live |
|---|---|
| Site down or health check failing | Deploy and rollback steps, Phase 3 |
| A deploy made things worse | `make rollback`, Phase 3 |
| Database problem or data loss | Restore drill, Phase 6 |
| Webhook signature failures, or Razorpay's messages that wait | [Below](#razorpays-messages-fail-or-wait) |
| Payments stuck | [Below](#payments-stuck) |
| Emails are late or given up | [Below](#emails-are-late-or-given-up) |
| Emails bouncing | [Below](#emails-bounce-or-are-called-spam) |
| Shoppers see an old price | [Below](#shoppers-see-an-old-price) |
| An email of Sentry about an error, or none for too long | [Below](#error-reports) |
| Suspected security incident or data breach | Incident and breach runbook, Phase 6 |
| Daily shop operations for the owner's family | Packing, shipping, cash on delivery, refunds, Phase 6 |

### Error reports

Sentry is a company that collects reports of errors.
Our shop sends one for every error that nobody expected, without any personal data (#178).

**An email of Sentry arrived.** Open it, and read where the error happened. Then look into our own log, which has more:

| The report has | Do this |
|---|---|
| `request_id` | Search the log of the API for that `requestId`. The line has the exception's message, and the lines before it tell the story |
| `reference` | Search the log of the website for that number. A shopper read the same number on the error page |
| `job` or `listener` | Search the log of the API for that name |
| only `page` and `browser` | It happened on a shopper's phone. Open that page in such a browser |

Then open a ticket. The same failure is reported once an hour at most, so one email can stand for many shoppers.

**No reports come, and that seems wrong.** Look for `event=error_report_not_sent` in the log of the API. Its field `reason` says why:

| `reason` | What it means | What to do |
|---|---|---|
| `sentry answered 429` | The free plan's 5,000 reports of this month are used up, or too many came at once | Nothing. Reports go on by themselves, at the latest next month (owner decision, 2026-12-22). Repair what fails so often |
| `sentry answered 401`, `403` or `404` | The address is wrong, or its key was switched off | Compare `POLLUXKART_SENTRY_ADDRESS` with the project's settings at Sentry |
| `ConnectException`, `HttpConnectTimeoutException`, `TimeoutException` | Sentry could not be reached, or is slow | Look at Sentry's status page. The shop is not slowed by it, and the log has every error |

When there is no such line either, `POLLUXKART_SENTRY_SEND` may be `false`.

**Set it up, once for each environment.** Only the owner has the account (delegated choice, 2026-12-22).

1. Make an organisation at Sentry on the free plan, and **choose the European Union as its data region. That choice can never be changed.**
2. Make one project, and leave these settings of it as they are: fetching source maps on, session replay and tracing unused.
3. Put the project's address, which Sentry calls the DSN, into `POLLUXKART_SENTRY_ADDRESS` in the secrets store. Never write it into a ticket or this repository.
4. Set `POLLUXKART_SENTRY_ENVIRONMENT` to `staging` or `production`, `POLLUXKART_SENTRY_COMMIT` to the commit id of the image, and `POLLUXKART_SENTRY_SEND` to `true`, and start the API again. It refuses to start when one is wrong.
5. **Check it on staging with an error made on purpose.** Give a table that nobody needs there for a minute another name, open the page that reads it, and give it its name back:

```sql
ALTER TABLE catalog.brands RENAME TO brands_away;   -- now open /api/v1/brands?email=test@example.com
ALTER TABLE catalog.brands_away RENAME TO brands;
```

One report must arrive with the environment, the commit id and the stack trace, and without the email address anywhere in it.

### Emails are late or given up

**Notice it:** a log line with `event=outbox_backlog` (an email has waited for more than 15 minutes) or `event=email_given_up` (one was not sent after 30 tries in 24 hours).
Each failed try before that is a line with `event=email_failed`. Its field `reason` says what stopped it:

| `reason` | What it means | What to do |
|---|---|---|
| `429 TooManyRequestsException`, `500 ...`, `503 ...` | Amazon's mail service is busy or has a fault | Nothing. The emails go out when it works again |
| `SdkClientException`, `ApiCallTimeoutException` | Amazon could not be reached, or the server has no role | Check the server's connection, and that it has its role |
| `400 SendingPausedException`, `400 AccountSuspendedException` | Amazon stopped our account, mostly because too many emails bounced | Read the message in the SES console, and answer it |
| `400 MailFromDomainNotVerifiedException`, `400 MessageRejected` | Amazon does not accept our sender address, or the account is still limited to test addresses | Check the domain and the account's limits in the SES console |
| `403 AccessDeniedException` | The server's role does not have the right to send | Give it that right |
| `400 BadRequestException` | This one address cannot exist | Nothing. It is given up at once |
| `written with another key` | `POLLUXKART_NOTIFICATION_CONTENT_KEY` was changed while emails were waiting | Set the old key again until no email waits, then change it |

**Send the given-up emails after all,** once the cause is gone. They go out within the hour:

```sql
UPDATE notification.email_outbox SET status = 'PENDING', attempts = 0 WHERE status = 'FAILED';
```

After 30 days they are deleted, and this finds nothing any more.
A link in an old email may have expired. The page that it opens then offers a new one.

### Emails bounce or are called spam

A bounce is an email that comes back. Amazon reports it, and also who pressed "This is spam".
The shop then sends nothing more to that address, by itself. It matters because Amazon stops all our emails when there are too many.

**Notice it:** Amazon's numbers are in the SES console under "Reputation metrics". Above 5% bounces or 0.1% complaints, Amazon takes a closer look at us.
In the log, each report is a line with `event=email_bounced` or `event=email_called_spam`. Its field `emailKey` says which email it was, such as `identity.confirm_address/` and an id.

| What you see | What it means | What to do |
|---|---|---|
| Many lines with `identity.confirm_address/` in a short time | Somebody enters made-up addresses to register | One connection can do that 20 times an hour at most. If it goes on, open a ticket, because registering then needs a check that a person is there |
| Many lines about orders | Old addresses, or an email that people do not want | Read the last emails with the eyes of a shopper |
| `event=email_report_unreadable` | Amazon wrote something that we do not know | Read it in the second queue in the SQS console, and open a ticket |
| No `event=job_succeeded` of `email_reports` | The shop cannot reach the queue | Check that the server's role may receive and delete messages there. Nothing is lost for 14 days |

**A shopper says that no email arrives.** First ask them to look into their spam folder, and to check that the address is spelled correctly. Then, on the server, in the folder of the shop's compose file:

```
docker compose run --rm --no-deps api allow-email their@address
```

- "Done" means that the address was blocked, and gets emails again. Ask them to try once more.
- "Nothing has changed" means that the shop never blocked it. Look for the email in the log instead.
- If it still does not arrive, Amazon may have the address on a list of its own. Look in the SES console under "Suppression list", and remove it there.
- Do this only for an address whose owner asked for it. If it bounces again, it is blocked again.

### Razorpay's messages fail or wait

A webhook is a message that Razorpay's servers send the shop by themselves, such as "this payment was captured" (#140).
The shop checks each one's signature with the webhook secret, keeps it, and then asks Razorpay about its payment.
Razorpay tries a message again for 24 hours when the shop does not answer with 2xx, and then switches the webhook off and emails the owner.

**Notice it:** these log lines of the API.

| Line | What it means | What to do |
|---|---|---|
| `event=webhook_signature_failed`, now and then | Somebody sent a message without the right signature. Nothing of it was kept | Nothing |
| `event=webhook_signature_failed` for every message | The webhook secret of the shop and the one in Razorpay's dashboard differ, so no message confirms an order | Set the same secret in both, see below |
| `event=webhook_unexpected` | Razorpay signed a message that the shop cannot read, or one without its event id. It is kept, and answered with 200 | Read the row, and open a ticket |
| `event=payment_not_checked` | Razorpay did not answer the shop's question about a payment. The shop asks again after 1, 2, 4 minutes and so on | Nothing, unless it goes on |
| `event=event_given_up` and `listener=payment.settle_razorpay_event` | Razorpay did not answer for about two hours | Look at Razorpay's status page. The page's own check still confirms what shoppers report |

**The rows:** `SELECT event, outcome, received_at FROM payment.payment_events ORDER BY received_at DESC LIMIT 20;`
An empty `outcome` waits for Razorpay's answer. `NOT_OURS` names no attempt of the shop, `KEPT` is an event that the shop does not act on, and `UNREADABLE` is one that a person reads.
Rows are deleted after 90 days.

**Change the webhook secret,** when it leaked or the two differ:

1. Make a new one with a random generator, at least 16 characters, and not the key secret.
2. Type it into the webhook's settings in Razorpay's dashboard.
3. Put it into `POLLUXKART_RAZORPAY_WEBHOOK_SECRET` in the secrets store, and start the API again.

Between steps 2 and 3, messages are refused with 400, and Razorpay sends them again later, so do both within minutes.
Record the change in the private operations reference.

**Razorpay switched the webhook off:** find the cause above first, then switch it on in the dashboard.
Razorpay does not send again what it gave up on. The page's check confirmed what shoppers reported meanwhile, and the job `payment_reconciliation` asks Razorpay about every attempt that is not captured, so it finds a payment taken meanwhile by itself ([below](#payments-stuck)).

### Payments stuck

A payment is stuck when Razorpay holds a shopper's money for an order and has not taken it, or when Razorpay does not answer about it.
"Authorized" means that the shopper's bank set the money aside for us; "captured" means that Razorpay took it, and only then is the order confirmed.
Razorpay takes authorized money by itself within minutes, because automatic capture is on: that is Razorpay's default, and the shop relies on it.

The job `payment_reconciliation` asks Razorpay every 5 minutes about each attempt to pay that began more than an hour ago and is not captured (#143).
It confirms an order whose money Razorpay took, also when Razorpay's message about it was lost.
It never takes and never gives back money by itself.

**Notice it:** these log lines of the API.

| Line | What it means | What to do |
|---|---|---|
| `event=payments_stuck`, with `count` | That many attempts have money that Razorpay holds and has not taken, or no answer from Razorpay. Written at every run while there are any | Nothing while it is 1 or 2 and goes away within the hour. Otherwise, see below |
| Many `event=payment_not_checked` at once | Razorpay does not answer. The job asks again every 15 minutes | Look at Razorpay's status page. Nothing is lost while it waits |
| `event=job_failed` with `job=payment_reconciliation` and the words "must come after the run" | A mistake in the shop's rule of when to look again. The run stops at that attempt, so that Razorpay is never asked about it without end, and later runs stop at it again | A developer's bug: open a ticket with the line. Nothing is taken or given back meanwhile |
| `event=payment_given_up` | Four days after the payment, Razorpay still calls the money authorized, although it gives such money back after three. The order is then cancelled, and the shopper was told that their money goes back to them | Look at that payment in Razorpay's dashboard, see below |

**The stuck attempts:**

```sql
SELECT p.order_id, p.attempt, p.status, p.razorpay_order_id, c.stuck_since
  FROM payment.attempt_checks c JOIN payment.payments p ON p.id = c.attempt_id
 WHERE c.stuck_since IS NOT NULL AND p.status <> 'CAPTURED'
 ORDER BY c.stuck_since;
```

Search for the `razorpay_order_id` in Razorpay's dashboard, under payments.

| What the dashboard shows | What it means | What to do |
|---|---|---|
| Captured | Razorpay took the money, and the shop finds it at its next look | Nothing |
| Authorized, for many payments | Automatic capture may be off in the account's settings | Switch it on again, with its time at 3 days. Every payment hangs while it is off |
| Authorized, for one payment | Razorpay gives it back to the shopper by itself, 3 days after the payment | Nothing. Reply to the shopper if they ask |
| Refunded | Razorpay gave the money back. The shop cancels the order, and the shopper was told | Nothing |

**Never capture a stuck payment by hand in the dashboard.**
The order may be cancelled already and its stock sold to somebody else, and the shop takes money only for an order that it can still fill.
If a shopper asks, tell them that Razorpay either takes the money for their order or gives it back by itself, and that their order's page says which.

**The attempts given up:**

```sql
SELECT p.order_id, p.attempt, p.razorpay_order_id, c.given_up_at
  FROM payment.attempt_checks c JOIN payment.payments p ON p.id = c.attempt_id
 WHERE c.given_up_at IS NOT NULL
 ORDER BY c.given_up_at DESC;
```

If Razorpay's dashboard still shows such a payment as authorized, ask Razorpay's support why it was not given back, and name the payment.

### A refund failed

A refund is money that the shop sends back to a shopper through Razorpay, for a payment that Razorpay took (#145).
The shop asks Razorpay for it once and then watches it: the job `refund_reconciliation` looks every 5 minutes at each refund that has not ended.
A refund ends as processed (the money is on its way to the shopper's bank), failed, or refused (Razorpay would not make it).
**The shop never tries a failed or refused refund again by itself,** because something is wrong that a person has to see, and the order's payment stays "refund pending".

**Notice it:** these log lines of the API.

| Line | What it means | What to do |
|---|---|---|
| `event=refund_failed`, with `refundId` | Razorpay says that the refund failed. The money is still the shop's, and the shopper is owed it | See below |
| `event=refund_refused`, with `refundId` | Razorpay refused to make it, for example because the money was given back already in the dashboard, or the payment is older than 6 months | See below |
| `event=refund_differs`, with `refundId` | Razorpay names a refund with the shop's receipt but another payment, amount or currency. Nothing is written, and the job looks again every 15 minutes | A developer's bug or a refund made by hand with the shop's receipt: open a ticket with the line, and do not refund by hand meanwhile |
| `event=refunds_waiting`, with `count` | That many refunds were asked more than 2 days ago and are not processed. The owner promises that a refund starts within 2 working days | See "The refunds that wait", below |
| Many `event=refund_not_checked` at once | Razorpay does not answer about refunds. The job asks again every 15 minutes | Look at Razorpay's status page. Nothing is made twice while it waits |
| `event=job_failed` with `job=refund_reconciliation` and the words "must come after the run" | A mistake in the shop's rule of when to look again. The run stops at that refund, so Razorpay is never asked about it without end | A developer's bug: open a ticket with the line |

**The refund that failed or was refused:**

```sql
SELECT r.order_id, p.attempt, r.amount_paise, r.reason, r.status, r.razorpay_refund_id, r.requested_at, r.ended_at
  FROM payment.refunds r JOIN payment.payments p ON p.id = r.payment_id
 WHERE r.id = '<refundId of the line>';
```

The order's page in admin shows the same under "Refunds", with Razorpay's refund id.
Search for that id, or for the payment, in Razorpay's dashboard, and read why it failed.

| What the dashboard shows | What to do |
|---|---|
| The refund failed, for example because the shopper's card or account is closed | Ask the shopper for a UPI ID or bank account, and pay it back there within 7 working days, as the owner's rule for cash on delivery says. Write down that it was paid, with the date and the order's number |
| The payment is refunded fully already, by another refund | Nothing more is owed. Check that the other refund is the shop's, on the order's page in admin |
| Something else | Ask Razorpay's support, and name the refund |

**Never make a refund by hand in Razorpay's dashboard while the shop's refund is still pending or requested:** the shop could find its own a minute later, and the shopper would get the money twice.
Until a later ticket adds a button to refund again (E20-11), the order stays "refund pending" after a person has paid it back by other means.

**The refunds that wait:**

```sql
SELECT r.order_id, r.status, r.amount_paise, r.requested_at, r.next_check_at
  FROM payment.refunds r
 WHERE r.status IN ('REQUESTED', 'PENDING') AND r.requested_at < now() - interval '2 days'
 ORDER BY r.requested_at;
```

A refund that is pending at Razorpay for days is Razorpay's to finish: ask Razorpay's support, and name it.
A refund that is still requested has never been answered by Razorpay; the job asks again every 15 minutes, so look at Razorpay's status page and at `refund_not_checked`.

### A shipping did not finish

An admin ships a packed order with a courier and a tracking number (#149).
The shop then writes a ship request (a note that shipping began, with the parcel), issues the GST invoice, records the parcel, sells the units held for it, and moves the order to `SHIPPED`.
A failure between those steps leaves the order `PACKED` with its request, so nobody can cancel it, and its page in admin says "Shipping began ... and did not finish" with the button "Finish shipping".
**Finish shipping does every step again, and each one done already is a repeat:** the same invoice number, the same parcel, the units sold once.

**Notice it:** these log lines of the API.

| Line | What it means | What to do |
|---|---|---|
| `event=invoice_without_shipped_order`, with `invoiceNumber`, `orderNumber` and `status` | The daily job `invoices_of_unshipped_orders` found an invoice older than an hour whose order did not leave the shop. GST wants every invoice to belong to goods that left | Open the order's page in admin. Press "Finish shipping" when it shows. Otherwise see below |
| `event=shipped_stock_not_consumed`, with `orderId` and `reservationStatus` | The units of an order that is being shipped are not held for it any more, so they could not be sold. The shipping stops before the move, and the order stays `PACKED` | A developer's bug: open a ticket with the line. Do not press "Finish shipping" until it is answered |
| `event=job_failed` with `job=invoices_of_unshipped_orders` | The check itself failed. It runs again the next day | Look at the line's error. Nothing was changed by it |

**An invoice whose order did not leave, when the page shows no "Finish shipping":**

```sql
SELECT i.number, i.order_number, i.issued_at, o.status, r.asked_at, r.tracking_number
  FROM invoice.invoices i
  JOIN orders.orders o ON o.id = i.order_id
  LEFT JOIN orders.ship_requests r ON r.order_id = i.order_id
 WHERE i.number = '<invoiceNumber of the line>';
```

An invoice is never deleted and its number never given again, so the answer is never to remove it.
An order that is cancelled or that came back with an invoice needs a credit note (#157), which a later ticket adds; until then, write the invoice's number down for the chartered accountant.
Any other case is a developer's bug: open a ticket with the invoice's number.

### Shoppers see an old price

The website keeps copies of what the API said. After a change of a product, the API tells the website which copies are old.

**Notice it:** a log line of the API with `event=event_given_up` and `listener=catalog.tell_website`. The API then tried eight times in about two hours.

**What it means:** no lasting harm. Each copy is renewed after five minutes anyway. Orders, once they are built, take the price from the API and never from a copy.

| What to look at | What to do |
|---|---|
| Does the website answer at all? | If not, that is the real problem. The reports go out again when it is back |
| `POLLUXKART_WEBSITE_ADDRESS` of the API | It names the website inside our own network, such as `http://web:3000`, and not the address that shoppers use |
| `POLLUXKART_WEBSITE_SECRET` of the API, and `REVALIDATE_SECRET` of the website | Both must be the same. Change them together, and start both again |

## See also (do not follow recursively)

- [../design/high-level/infrastructure.md](../design/high-level/infrastructure.md) - environments, deploys, backups
- [security.md](security.md) - the rules for secrets and personal data
