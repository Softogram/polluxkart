# Infrastructure

Parent: [high-level/](README.md) | Index: [docs/](../../README.md)

**Status: PROPOSED (2026-09-13).** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](../../platform/decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it. AWS Mumbai is an owner decision; the components below are proposals.
Account ids, resource ids and live DNS records are deliberately absent; they belong in the private operations reference described in [../../platform/runbook.md](../../platform/runbook.md).

## Environments

| Environment | Address | Deploys from | Purpose |
|---|---|---|---|
| Local | `http://localhost:8000`, and `https://localhost:8443` for Safari, through Docker Compose, see [infra/compose](../../../infra/compose/README.md) | your working tree | Development and `make ci`, with stubs for every vendor |
| Staging | `staging.` in front of the shop's address, behind basic auth except webhooks, not indexed | every merge into `development` | A real domain for email, Google sign-in and Razorpay test webhooks; nightly end-to-end runs |
| Production | The shop's address, from [shop.json](../../../shop.json); the owner renews it in #353 | merges into `main`, after manual approval | The store |

Staging and production are built from the same Terraform module with different sizes.

## What one environment contains

```mermaid
flowchart TB
  subgraph vpc[VPC in ap-south-1]
    subgraph public[Public subnet]
      ec2[EC2 Graviton: Caddy, web, api containers]
    end
    subgraph private[Private subnets]
      rds[(RDS PostgreSQL 18)]
    end
  end
  r53[Route 53 DNS] --> ec2
  ec2 --> rds
  ec2 --> s3m[(S3 media)]
  ec2 --> s3i[(S3 invoices, private, versioned)]
  cf[CloudFront media domain] --> s3m
  ec2 --> ses[SES]
  ses --> sqs[SQS queue: bounces and complaints]
  ec2 --> sqs
  ec2 --> ssm[SSM Parameter Store]
  ec2 --> cw[CloudWatch logs and alarms]
  ecr[ECR images] --> ec2
```

| Resource | Setting and reason |
|---|---|
| EC2 | Graviton (ARM) for price; an Elastic IP; no SSH port, access through Systems Manager; automatic recovery if the host fails; set up by a cloud-init script so a replacement is identical |
| RDS PostgreSQL 18 | Private subnets only; encrypted; deletion protection; 14-day point-in-time restore; single availability zone while the app runs on one server |
| Backups | AWS Backup copies weekly snapshots to a second region |
| S3 media | Private, and served only through CloudFront at the media domain, with `X-Content-Type-Options: nosniff`. Only the API puts files there. Its role may put them and not delete them (#108) |
| S3 invoices | Private, versioned, kept for the GST retention period; downloads only through an API endpoint that checks whose order it is (built in #156). A bucket of its own, named in `POLLUXKART_INVOICE_STORE`, without CloudFront. The API's role may put files there and read them, and not delete them |
| SES | Domain verified with DKIM, SPF and DMARC (email authentication records) |
| SQS | One queue for each environment with the bounces and complaints that SES reports, through an SNS topic. It keeps them for 14 days, and a second queue takes what the shop could not read five times. Only the shop's server may open them (#102) |
| SSM Parameter Store | Every secret as an encrypted parameter, read at deploy time |
| CloudWatch | Container logs kept 30 days; alarms routed to the owner by email and SMS |
| Route 53 | DNS for the domain, plus health checks on the site and the API |
| Terraform state | An S3 bucket with state locking, created once by a bootstrap step |

## Deploy pipeline

1. The contributor runs `make ci` locally before the pull request, and `make ci-heavy`, which runs the heavy checks on GitHub Actions, before the merge and before a release.
2. A merge into `development` builds the `api` and `web` images for ARM, tags them with the commit id, and pushes them to ECR.
3. GitHub signs in to AWS through OIDC (short-lived credentials; no stored keys) and asks Systems Manager to run `ops/deploy.sh` on the staging server.
4. The script writes the environment file from SSM, pulls the exact images, runs Flyway migrations as a one-shot container with the migration role, starts the new containers, waits for readiness, and runs a smoke test.
5. If readiness or the smoke test fails, it restarts the previous images automatically.
6. A merge into `main` repeats steps 3 to 5 on production with the images already proven on staging, after a manual approval in GitHub.

**Migrations are forward-only and backward-compatible:** a change is split into "add the new shape" and, in a later release, "remove the old shape", so the previous image still works if a rollback happens.

## Backups and restore

- Point-in-time restore on RDS for 14 days, plus weekly cross-region copies.
- `make restore-drill` restores to a new temporary database, runs checks (row counts, the latest order, invoice number continuity), records how long it took, and deletes the temporary database.
- The drill runs once before launch and every quarter after.

## Monitoring and alerts

| Alert | Why |
|---|---|
| API error rate above normal | Something is broken for shoppers |
| Webhook signature failures | A misconfigured secret, or someone forging payment events |
| Payments stuck for more than 30 minutes | Reconciliation is not keeping up |
| Site or API health check failing | The store is down |
| Database CPU, storage or connections high | Capacity trouble ahead |
| Server disk above 80% | Logs or images filling the disk |
| Monthly spend above budget | Cost surprise |

Each unexpected error of the API and the website goes to Sentry as a report with its stack trace and without personal data.
The code is built (#178, [the design](../low-level/issue-178-error-monitoring.md)), and is off until a server sets `POLLUXKART_SENTRY_SEND` to `true`.
Then the server also needs Sentry's address from the secrets store, the name of its environment, and the commit id of the image that runs.
The server must be able to reach `*.ingest.de.sentry.io` over HTTPS. When it cannot, the shop works on and the log says `error_report_not_sent`.

## DNS and certificates

- Caddy obtains HTTPS certificates through a DNS challenge, so certificates exist before DNS points at a new server and there is no gap at cutover.
- CAA records restrict which certificate authorities may issue for the domain.
- Before launch, the DNS time-to-live is lowered a day ahead, then the apex and `www` records move from the maintenance CloudFront setup to the production server.

## Retiring the first version (2026-09-13)

The first version's backend server, its API DNS record and the old website files are being removed, with a disk snapshot kept briefly as a safety net.
The website bucket keeps old file versions for 30 days.
Exact resources and status are in the private operations reference.

## What is deliberately not done at launch

| Not yet | Trigger to add it |
|---|---|
| A second application server behind a load balancer | Sustained load a single server cannot handle, or a need for zero-downtime host maintenance |
| Database across two availability zones | Once the app itself runs on more than one server |
| A web application firewall in front of the site | Abuse or bot traffic the rate limits cannot absorb |
| Kubernetes or ECS | Several services running as separate programs |

## See also (do not follow recursively)

- [../../platform/cost.md](../../platform/cost.md) - what this costs
- [../../platform/security.md](../../platform/security.md) - secrets and access rules
