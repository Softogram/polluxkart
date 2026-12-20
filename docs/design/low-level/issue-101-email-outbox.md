# E08-01 How the shop sends emails

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/notification/`. Waiting for review.**
Ticket: #101 (E08-01), part of epic #18.
Test plan: [../test/issue-101-email-outbox.md](../test/issue-101-email-outbox.md)

## Words used below

- **Outbox:** a table with the emails that are still to be sent.
- **SES:** Amazon's mail service.
- **SMTP:** the language in which mail servers speak with each other.
- **Mailpit:** a fake inbox. It takes every email and shows it on a page, and sends none of them on.
- **Dedupe key:** a name for what an email is about. Two requests with the same name give one email.

## What was already decided

- The shop runs on AWS in Mumbai, and people sign in with an email address and a password (owner decisions, 2026-09-13).
- notification is called by other services and calls none (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)).
- A mail service is never called while a database transaction is open (the third-party skill, Rule 5).

## The change

A service that wants an email sent calls `NotificationApi`:

```java
notification.send("identity.confirm_address/" + tokenId, address, new ConfirmAddressEmail(link, validUntil));
```

| Step | Who | What happens |
|---|---|---|
| 1 | `Notifications` | Fills in the template, encrypts the result and writes one row. The caller goes on |
| 2 | `SendEmails`, every 5 seconds | Takes the row that waited longest, and at the same moment sets the time of its next try |
| 3 | `EmailSender` | Hands the email to SES, or to Mailpit on our own computers. One try, 5 seconds at most |
| 4 | `SendEmails` | Marks the row as sent, and erases the address and the text |

**Nothing is lost.** When the server dies before step 4, the row comes up again a minute later by itself. So a crash needs no repair, and no row can get stuck.

**Nothing is sent twice by two servers.** Step 2 is one statement with `FOR UPDATE SKIP LOCKED`, so a second server takes another row.

**The text is finished in step 1.** A mistake in a template reaches the caller at once, and an email that waits survives a release with other templates.

### The table

`notification.email_outbox`, as in [data-model.md](../high-level/data-model.md).
`content` holds the address and the text, encrypted with AES-256-GCM. The key is the setting `POLLUXKART_NOTIFICATION_CONTENT_KEY`.
Each text is tied to its dedupe key, so somebody who can write to the database cannot give one shopper's link to another.

### The templates

Two files for each email in `api/notification/src/main/resources/email/`: `.txt`, whose first line is the subject, and `.html`.
Thymeleaf fills them in and treats every value as text. A test refuses the ways around that.

### The settings

| Setting | On our own computers | On a server |
|---|---|---|
| `POLLUXKART_NOTIFICATION_TRANSPORT` | `smtp://localhost:1025` | `ses://ap-south-1/123456789012/bounces`, where the last two name the queue of #102 |
| `POLLUXKART_NOTIFICATION_SENDER` | A made-up address | Chosen in E06-07 |
| `POLLUXKART_NOTIFICATION_CONTENT_KEY` | A made-up text | 32 random bytes |

The program does not start when one is missing or wrong.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| SES is down, too slow or too busy | The run ends, because the next email would fail too. The email is tried again after 1, 2, 4 up to 60 minutes |
| It still fails after 30 tries, 24 hours | `FAILED`, and an error in the log, `email_given_up`. [runbook.md](../../platform/runbook.md) says what to do |
| SES says that the address cannot exist | Given up at once. The next email is sent in the same run |
| SES took the email, and the server died before it knew | It arrives twice |
| The key was changed while emails waited | They wait until the old key is back |
| A caller puts an email address into the key | Refused, because keys are logged |
| The mail service repeats the address in its error | Only the kind of error is logged, such as `400 MessageRejected` |

## What later tickets must do

- **Each ticket that sends an email:** add a method and a record to `NotificationApi`, two template files, and a test that compares the text.
- **#91 (registration):** send the first email, read it in a browser test from Mailpit, and tell the shopper how long the link works.
- **#102 (bounces, done):** the status `SUPPRESSED`, and the list of addresses that get no emails.
- **#103 (templates):** the brand, the final wording, and the lines that identify the business.
- **#87 (servers):** the two settings for staging and production, and the right to send for the server's role.
- **E18-03 (#177):** alarms on `email_given_up`, on `outbox_backlog`, and on a missing `job_succeeded` of `email_sending`, `email_backlog` and `email_cleanup`.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How the shop sends emails". The owner can change them.

1. **How often and for how long is an email tried?** 30 times in 24 hours.
2. **May an email arrive twice in rare cases?** Yes.
3. **How long do records stay?** The address and the text until the email is sent, the rest for 30 days.
4. **Which failures alert the owner?** An email that was given up, and one that waits for more than 15 minutes.
