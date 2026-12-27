# E08-02 What happens after an email bounces

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/notification/`. Waiting for review.**
Ticket: #102 (E08-02), part of epic #18.
Test plan: [../test/issue-102-email-bounces-complaints.md](../test/issue-102-email-bounces-complaints.md)

## Words used below

- **Bounce:** an email comes back. It is permanent when the mailbox does not exist, and temporary when it is full, for example.
- **Complaint:** somebody pressed "This is spam" on an email of ours.
- **SES:** Amazon's mail service.
- **Queue:** a place at Amazon where messages wait until our program takes them out. Amazon's name for it is SQS.
- **Suppressed address:** one that gets no email from us any more.

## Why it matters

Amazon counts our bounces and complaints. It takes a closer look at a sender with 5% bounces or 0.1% complaints, and may stop all emails of one with 10% or 0.5%.
Nobody could confirm an address, choose a new password or get an order confirmation then.

## What was already decided

- The shop runs on AWS in Mumbai (owner decision, 2026-09-13).
- Emails wait in an outbox, and a job sends them (#101).

## The change

```
SES  ->  a topic (SNS)  ->  a queue (SQS)  <-  the shop asks every minute
```

| Step | Who | What happens |
|---|---|---|
| 1 | Amazon | Puts a report about each bounce and each complaint into our queue |
| 2 | `ReadDeliveryReports`, every minute | Takes the reports, writes the address into `notification.email_suppressions`, and only then removes the report from the queue |
| 3 | `SendEmails` | Looks at that table right before it sends. An email to such an address becomes `SUPPRESSED`, and its address and text are erased |

| Report | What we do |
|---|---|
| A permanent bounce | Suppress the address |
| Any other bounce | One line in the log. Amazon itself has tried again for hours by then |
| A complaint | Suppress the address |
| A complaint of the kind `not-spam` | One line in the log. Somebody took our email out of the spam folder |
| One that we cannot read | An error in the log, without its text. It stays in the queue, and Amazon puts it aside after five tries |

### A queue, and not an address that Amazon calls

The ticket and the first documents planned `POST /api/v1/webhooks/ses`, an address that Amazon calls. We ask a queue instead:

| | An address that Amazon calls | A queue that we ask |
|---|---|---|
| Who can write to it | Everybody on the internet. Each message needs a check of its signature, with a certificate that we have to download first | Only Amazon's mail service. Nothing to check, and nothing to get wrong |
| The shop is down | Amazon gives up after an hour at most, and the report is lost | It waits for up to 14 days |
| Staging, which has a password in front | Needs an exception for this address | No exception |
| How soon we know | At once | Within a minute |
| Cost | None | None. A million questions a month are free, and we ask about 45,000 times |

So the acceptance criteria of the ticket about signatures and subscriptions have nothing left to check.

### The setting

The queue is a part of `POLLUXKART_NOTIFICATION_TRANSPORT`, as in `ses://ap-south-1/123456789012/bounces`: the region, the account and the name of the queue.
So nobody can switch Amazon's mail service on and forget the queue. The program does not start without it.
With the fake inbox of our own computers there are no reports.

### Allowing an address again

A mailbox can come back, and somebody can press "This is spam" by mistake. Then a person on the server runs `allow-email` ([runbook.md](../../platform/runbook.md)).
What was not sent in the meantime stays unsent, because its links have expired.
The command leaves no entry in the audit log. An entry there never holds an address, and notification knows no accounts whose id it could name.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The same report comes twice, or from two servers | The address is in the table once |
| The server dies between writing and removing | The report comes again, and changes nothing |
| Amazon cannot be reached | The run fails, and the next one is a minute later. Reports wait |
| The address has other capital letters than ours | It is the same address |
| An email was already waiting when the report came | It is not sent either |
| Somebody asks for a new password, and their address is suppressed | The page says what it always says, and no email comes. They have to write to us, or sign in with Google |

## What later tickets must do

- **#84 and #85 (servers):** for staging and production each, a topic, a queue and a second queue for what cannot be read.
  SES reports bounces and complaints of our domain to the topic ("feedback notifications"). The topic passes them on as they are ("raw message delivery").
  The queue keeps them for 14 days and puts one aside after five tries. The server's role may receive and delete messages there, and nothing else.
- **E06-07 (#89):** try both with Amazon's test addresses, `bounce@simulator.amazonses.com` and `complaint@simulator.amazonses.com`.
- **E18-03 (#177):** alarms at 2.5% bounces and 0.05% complaints, on `email_report_unreadable`, and on a missing `job_succeeded` of `email_reports`.
- **E16-08 (#167, deleting an account):** BUILT (2026-12-27). The address of a deleted account leaves this list, because it is personal data. A new account of the same address would begin with a new report.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "When an email bounces or is called spam". The owner can change them.

1. **Does a temporary bounce stop emails?** No, only a permanent one and a complaint do.
2. **Can an address get emails again?** Yes, when a person on the server allows it.
3. **Does the shopper see a notice in their account?** Not at launch.
4. **Do security emails still go to a suppressed address?** No.
5. **At which rates are you alerted?** At half of what makes Amazon take a closer look: 2.5% bounces or 0.05% complaints.
