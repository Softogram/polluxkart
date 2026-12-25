---
name: polluxkart-observability
description: Use when adding or changing logging, a request id, a health check, a scheduled job, a CloudWatch metric filter or alarm, or reports of errors to Sentry in PolluxKart's Spring Boot API or Next.js app, or when deciding whether something should page the owner or only be logged.
---

# Logs, health checks and alerts in PolluxKart

**Status: JSON logs and the request id (#62), the health checks (#63), scheduled jobs (#67) and reports to Sentry (#178) are built, 2026-12-26.** The code is in `api/app`: `RequestIdFilter`, `LoggingConfiguration`, `ProblemResponses`, `HealthConfiguration`, `StoreHealth`, `HealthController`, `JobRunner`, `ErrorReports`, `ReportedLines` and `SentryGateway`.
Every Terraform resource below is the plan, not built code.
When the repository disagrees with this skill, the repository wins; fix this skill in the same pull request.

Sources: `docs/platform/architecture.md` (deployment on EC2 with Docker and Caddy), `docs/platform/runbook.md` (what to do when an alarm fires), `docs/platform/decisions.md`, `docs/legacy/audit-2026-09.md` section 5.

## Words used below

- **Structured log:** a log line written as JSON with named fields, so tools can filter by field instead of searching text.
- **Request id:** a unique id given to one incoming request and written on every log line that request produces, so its whole story can be found at once.
- **MDC (Mapped Diagnostic Context):** a per-thread set of fields the logging library adds to every log line automatically, such as `requestId`.
- **PII (Personally Identifiable Information):** data that identifies a person, such as name, email, phone, address or IP address.
- **Actuator:** Spring Boot's built-in operations endpoints, such as health checks.
- **Liveness:** "is the process running and not stuck"; if this fails, restarting helps.
- **Readiness:** "can the app serve requests right now", which for us means the database is reachable; if this fails, send no traffic, but restarting does not help.
- **CloudWatch Logs:** AWS's log storage, where our containers' output ends up.
- **Metric filter:** a CloudWatch rule that counts log lines matching a pattern and turns the count into a number over time.
- **Alarm:** a CloudWatch rule that notifies people when a number crosses a threshold.
- **Sentry:** a hosted service that groups crashes and errors and shows their stack traces.
- **ShedLock:** a Java library that makes sure a scheduled job runs on only one server at a time.

## The rules on one screen

1. Every log line is JSON, and every line written while serving a request carries `requestId` (decided 2026-09-13).
2. No PII, tokens or secrets in any log, error report or alarm message.
3. Liveness never touches the database; readiness does (decided 2026-09-13).
4. Alarms match the stable `event` or `level` field, never message wording.
5. Every alarm links to a section of `docs/platform/runbook.md`, and anything that does not need a human soon is logged, not alarmed.

## Structured JSON logs

Spring Boot writes structured logs natively, so no extra logging library is needed.

```yaml
logging:
  structured:
    format:
      console: logstash   # one JSON object per line; field names below assume this format
  level:
    root: INFO
```

Add facts as named fields with SLF4J's fluent API, never glued into the message.

```java
// Wrong: a PII leak and unsearchable text
log.info("Order placed by " + user.getEmail() + " for Rs " + total);

// Right: ids and amounts as fields; the message is a fixed phrase
log.atInfo()
   .addKeyValue("event", "order_placed")
   .addKeyValue("orderId", order.id())
   .addKeyValue("userId", order.customerId())
   .addKeyValue("totalPaise", order.totalPaise())
   .log("order placed");
```

- `event` is a snake_case name that never changes once alarms or queries use it.
- Never use `System.out.println` or `printStackTrace()`; the first version's debug prints are how personal data reached its logs. The build refuses both (`BoundaryRule.NOTHING_PRINTS_PAST_THE_LOGGER`).
- To read the log yourself, start the program with `LOGGING_STRUCTURED_FORMAT_CONSOLE=` (empty), which gives plain text.

## Request id (decided 2026-09-13)

`RequestIdFilter` runs before everything else, so even a request refused early has an id.
It puts the id in the MDC, in the `X-Request-Id` response header, and in the error body, and takes it off the thread afterwards.

- An incoming id is accepted only if it matches the safe pattern, so nobody can inject fake log lines through the header.
- The Next.js server sends its own `X-Request-Id` when it calls the API, so one id covers the page render and the API work behind it.
- The same id goes into every Problem Details error body as `requestId` (see `polluxkart-error-handling`), and error screens show it as a reference.
- `SessionFilter` adds who is asking as `caller`, a random id and not a personal detail. The field `userId` of an event says whom the event is about, which may be somebody else when an admin acts.
- MDC does not follow work to another thread, so a `TaskDecorator` in `LoggingConfiguration` copies it across. That covers `@Async` methods and event listeners. A thread you start yourself is not covered, so do not start one.
- A listener that is tried again later has no request, so it logs the order, payment or invoice id instead. A failed try is `event=listener_failed` at `WARN`, and giving up is `event=event_given_up` at `ERROR`; both carry the `listener`.

To follow one request in CloudWatch Logs Insights (the query page for CloudWatch Logs):

```
fields @timestamp, level, event, message
| filter requestId = "0192f7c4-2b1e-7a3d-9c55-1f0e8a6b2d11"
| sort @timestamp asc
```

## No PII in logs

**Never log:** emails, phone numbers, names, addresses, IP addresses outside security events, passwords, session or reset tokens, cookies, `Authorization` headers, TOTP codes or secrets, Razorpay signatures, presigned URLs (they contain a signature), request or response bodies, or vendor webhook payloads.
**Log instead:** our ids (`userId`, `orderId`, `orderNumber`, `paymentId`), counts, amounts in paise, status values and durations.

- Settings records hold secrets as `Secret`, which prints as `[secret]`, so logging the object is safe.
- The links in our emails carry their secret after a `#` (`/verify-email#...`), which browsers never send, so no access log can hold it. Never put one into the path or the query string.
- **Every flow that handles personal data has a test that ends with `Logs.assertNeverMention(output, email, ...)`.** It also finds the value in other capitals, or encoded as in a web address.
- A database error must not repeat a row's values, so every PostgreSQL connection sets `logServerErrorDetail=false`. Without it, a duplicate email is printed in the stack trace.
- The message of a `ServiceException` is logged. Put our ids in it, never a person's details.
- Going over the limit for a whole connection is a security event: one line a minute, with the address in `client`.
- Log the route, such as `/orders/{id}`, and never the address itself, which can hold an email or a token.
- CloudWatch log groups have an explicit retention period set in Terraform, never "keep forever", because logs are personal data under the DPDP Act (India's data protection law).

## Log levels

| Level | Means | Examples |
|---|---|---|
| `ERROR` | A bug or failure a human must look at; also sent to Sentry | an unhandled exception (the 500 path), an invoice PDF that failed to store, a job run that failed |
| `WARN` | Unusual and handled, often security relevant | webhook signature failed, vendor call failed after retries and was queued, outbox row retried, payments stuck |
| `INFO` | A business event or job result worth keeping | order placed, payment captured, shipment created, job succeeded |
| `DEBUG` | Detail for local work; off in staging and production | query parameters, branch decisions |

- An expected 4xx error is not an `ERROR`. `ProblemResponses` writes one `INFO` line for it, `event=request_refused` with its `code`, so the reference number a shopper reads out always leads somewhere. Add a `WARN` with its own `event` only when it is a security signal.
- Never log one line per item inside a loop at `INFO`; log one summary line with counts.
- Each failure is logged once, where it is handled (see `polluxkart-error-handling`).

## Health checks (decided 2026-09-13)

Actuator runs on a separate management port, 8081, which listens on `127.0.0.1` only.
So nothing outside the container can reach it, even if somebody publishes the port by mistake. Checks run inside the container.
The settings are in `api/app/src/main/resources/application.yml`. Only `health` is exposed, and never `heapdump`, `env` or `configprops`, which show secrets and session tokens.

- `/actuator/health/liveness` on port 8081 checks only that the process is alive, never the database, because restarting the app cannot fix a database outage.
- `/actuator/health/readiness` on port 8081 includes the database check.
- `ops/deploy.sh` waits for readiness inside the container before the smoke test, and rolls back if it never arrives.
- The public `GET /api/v1/health` returns only `{"status":"UP"}` with 200, or `{"status":"DOWN"}` with 503, and no component names, versions or details.
- It reuses the readiness result for 5 seconds, so hammering it cannot load the database.
- The database check is ours (`dbHealthIndicator`), because Spring Boot's has no time limit and hangs when the database goes silent. Any further check in `readiness` needs a time limit too, and belongs there only when the store cannot sell without it.
- A Route 53 health check (AWS's outside-in probe) calls the public endpoint over HTTPS.

## Shipping logs to CloudWatch

Docker's `awslogs` logging driver sends each container's output straight to CloudWatch Logs.

```yaml
# the server's compose file used by ops/deploy.sh (planned)
services:
  api:
    logging:
      driver: awslogs
      options:
        awslogs-region: ap-south-1
        awslogs-group: /polluxkart/production/api
        mode: non-blocking     # if CloudWatch is slow, drop log lines rather than freeze the store
        max-buffer-size: 8m
```

- Terraform creates the log groups (`api`, `web`, `caddy`) with retention, so the driver never creates them.
- The EC2 instance role allows only `logs:CreateLogStream` and `logs:PutLogEvents` on those groups.
- EC2 does not report disk usage by itself, so the CloudWatch agent is installed only to publish the disk metric.

## Metric filters and alarms

Metric filters match the JSON `event` or `level` field, then alarms fire on the resulting numbers.

```hcl
# infra/terraform/modules/app-env/alarms.tf (planned)
resource "aws_cloudwatch_log_metric_filter" "webhook_signature_failed" {
  name           = "webhook-signature-failed"
  log_group_name = aws_cloudwatch_log_group.api.name
  pattern        = "{ $.event = \"webhook_signature_failed\" }"
  metric_transformation {
    name      = "WebhookSignatureFailed"
    namespace = "PolluxKart/${var.environment}"
    value     = "1"
  }
}
```

Alarms send to an SNS topic (AWS's notification service) that reaches the owner by email and SMS (decided 2026-09-13).

| Alarm | Source | Fires when | Why a human is needed |
|---|---|---|---|
| Site down | Route 53 health check on `/api/v1/health` | 3 failed checks in a row (Route 53's default) | shoppers cannot buy |
| API errors | metric filter `level = "ERROR"` | 5 or more in 5 minutes | a bug is hitting real requests |
| Webhook signature failures | metric filter `event = "webhook_signature_failed"` | 1 or more in 5 minutes | a wrong secret silently stops payment confirmations, or someone is forging events |
| A payment that does not fit | metric filter `event = "payment_mismatch"` (#139) | 1 or more | Razorpay took another amount or currency than the order costs, and nobody confirms the order |
| Money without its order | metric filter `event = "captured_payment_without_order"` or `"payment_captured_twice"` (#139) | 1 or more | a shopper paid for an order that cannot be confirmed, or paid twice |
| Payments stuck | metric filter `event = "payments_stuck"`, summing `count` | any payment unresolved after 30 minutes | a shopper paid and has no confirmed order |
| Job heartbeat missing | metric filter `event = "job_succeeded"` per job | no success in 3 schedule periods, missing data counted as failing | stock stays reserved, emails stop, or payments go unreconciled |
| Email outbox backlog | metric filter `event = "outbox_backlog"` (the job `email_backlog`, #101) | oldest unsent email over 15 minutes | order emails are not reaching shoppers |
| Email given up | metric filter `event = "email_given_up"` | 1 or more | a shopper did not get an email in 24 hours |
| RDS | RDS metrics | CPU over 80% for 15 minutes, free storage under 20%, connections near the limit | the database is about to fail |
| EC2 disk | CloudWatch agent `disk_used_percent` | over 80% | a full disk stops Docker and Postgres clients |
| EC2 status | EC2 status check | failed | triggers auto-recover, and tells the owner it happened |
| SES reputation | SES bounce and complaint rates | 2.5% bounces or 0.05% complaints, half of what makes Amazon take a closer look (#102) | SES may pause all email |
| Bounce report unreadable | metric filter `event = "email_report_unreadable"` | 1 or more | we keep writing to an address that bounces |

- Staging alarms go to email only.
- The first production alarm is proven with a test notification that reaches the owner's phone before launch.

## Reports to Sentry (built in #178, 2026-12-26)

The whole of it: [the design](../../../docs/design/low-level/issue-178-error-monitoring.md). Off everywhere until the owner has an account (#85).

- **Every `ERROR` line of the API is one report.** `ReportedLines` listens to the log, so never call Sentry yourself, and never log an expected refusal as `ERROR`.
- **`ErrorReport` is the list of what may leave the shop.** The message of an exception is not on it, and neither are the fields that you add to a log line, except `event`, `code`, `method`, `route` and `listener`. A new fact needs a form that no email and no sentence fits, a reason in the design, and a line in `ErrorReportsTest.nothingElseIsInAReport`.
- **Never add Sentry's own library to the program or the website.** It collects what its newest version finds useful. It is in the tests only, to read our reports as Sentry does.
- **The website tells our API** (`POST /api/v1/error-reports`, `web/src/lib/api/report-in-browser.ts` and `report-on-server.ts`), and only `SentryGateway` talks to Sentry. No browser does, so the Content Security Policy stays as it is.
- Nobody waits for Sentry: one thread, at most 100 reports waiting, 5 seconds for an answer, no second try. A report that did not arrive is `event=error_report_not_sent` at `WARN`. An error there would be reported too.
- The same failure goes out once an hour, 100 a day of the API and 50 of the website, because the free plan has 5,000 a month.
- `POLLUXKART_SENTRY_SEND` says explicitly whether reports are on. On without a right address, environment or commit id, the shop does not start.
- `event=website_error` is a `WARN`, because a stranger can make one up. **Never put an alarm on it.**
- No tracing, and no session replay, which films screens full of addresses.

## Scheduled jobs

Built in #67. A service provides a bean of the type `Job` from `shared-kernel`, and the program does the rest, so success and failure look the same for every job.

```java
@Component
class ReservationExpiry implements Job {               // built in #124, in inventory
    public String name() { return "reservation_expiry"; }
    public Duration every() { return Duration.ofMinutes(1); }
    public Duration atMost() { return Duration.ofMinutes(5); }   // after this, another server may start one
    public int run() { /* gives back active reservations 15 minutes past their hold, and says how many */ }
}
```

- Never use `@Scheduled`. It runs on every server at once and leaves no line, and the build refuses it.
- `JobRunner` takes a lock in `platform.shedlock` (ShedLock), and writes `event=job_succeeded` with `count` and `durationMs` at `INFO`, or `event=job_failed` with the exception at `ERROR`. Do not catch and log in the job.
- Every line written during a run carries the field `job`.
- A failed run is not repeated at once. The next one finds what is still to do, so a job never relies on the run before it.
- Doing a thing twice must do no harm: a run can be cut off, and can overlap with a new one after `atMost`.
- The heartbeat alarm catches the failure errors cannot: a job that silently stopped running.
- A job that finds a problem it cannot fix logs a named `WARN` event with a count, such as `payments_stuck` from the reconciliation job.
- Jobs at launch include reservation expiry, payment reconciliation and the email outbox; each gets a heartbeat alarm when it is added.

## Alert or only log

| Alert (a human acts soon) | Only log (look when investigating) |
|---|---|
| Site or readiness down | Any single 4xx, including 401, 403 and 404 |
| Sustained `ERROR` logs | A single 429, or a failed login |
| Any webhook signature failure | A vendor call that failed once and succeeded on retry |
| A payment stuck over 30 minutes | Validation failures |
| A job heartbeat missing | A job that ran and found nothing to do |
| Email backlog, SES reputation | A duplicate webhook that deduplication ignored |
| RDS, disk, EC2 status | Slow requests below the performance budget |

An alarm that fires often and needs no action gets fixed or removed, because an owner who learns to ignore alarms will ignore the real one.

## Not built yet (2026-09-13)

- **Distributed tracing** (following one request across several processes, with OpenTelemetry): everything runs in one process, so the request id is enough; revisit when the first service is split out.
- **Metrics dashboards:** alarms come first; a dashboard is added only when a real question needs one.

## Checklist before you open a pull request

- [ ] New log lines are structured, use a fixed message plus named fields, and carry an `event` name if anything will query or alarm on them.
- [ ] No new log line, Sentry event or alarm text contains PII, tokens, signatures, presigned URLs or bodies.
- [ ] The level matches the table: no `ERROR` for expected 4xx, and nothing logged twice.
- [ ] Work moved to another thread keeps `requestId`, or logs a business id instead.
- [ ] Liveness still does not touch the database, and nothing new is exposed on Actuator or the public health endpoint.
- [ ] A new scheduled job is a `Job` bean, and has a heartbeat metric filter and alarm in Terraform.
- [ ] A new alarm has a runbook section in `docs/platform/runbook.md`, and its metric filter matches an `event` or `level` field.
- [ ] A new `ERROR` line is one that a person must look at, because it becomes a report. A new field of a report has a reason and its own form.
- [ ] No em dash anywhere in the change.
