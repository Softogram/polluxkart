# Security

Parent: [platform/](README.md) | Index: [docs/](../README.md)

**Status: PROPOSED (2026-09-13).** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it. What is built says so, with its ticket.
Every rule here answers a real failure found in the first version, listed in [../legacy/audit-2026-09.md](../legacy/audit-2026-09.md).

## The rules, in one table

| Area | Rule | Answers legacy finding |
|---|---|---|
| Sessions | Random token in an httpOnly, Secure, SameSite=Lax cookie named with the `__Host-` prefix; only its SHA-256 hash is stored; the user and role are reloaded on every request; 30 days without a visit, 180 days at most (built in #92) | Token in localStorage; role trusted from the token for 24 hours |
| Admin access | Every admin endpoint lives under `/api/v1/admin/**` and the security configuration requires the admin role for the whole path, which a test tries for every address and every kind of visitor (#100); admins enter a code from an app on their phone each time they sign in, and can do nothing before that; admin sessions end after 30 minutes without a visit and after 12 hours in any case (built in #97) | Admin actions open to any signed-in user |
| The second door | If one path to some data is guarded, every other path to the same data needs the same guard, and a test proves it | Product edits guarded in admin routes but open in public routes |
| Ownership | Every read or change by id checks the resource belongs to the caller; a test tries another user's order, invoice and address | Possible IDOR on payments |
| Password reset | Single-use token emailed to the verified address, stored hashed, valid 30 minutes; using it revokes every session; responses are identical whether the email exists | Anyone could reset anyone's password |
| New accounts | An account begins only with the link in our email and the password from the form. So nobody can register somebody else's address and wait | Prevents a pre-registered attacker keeping access |
| Sign in with Google | Our own checks of `state`, `nonce` and PKCE through Spring Security; the address must be confirmed; an account belongs to Google's number for a person, and not to the address; an account that exists is linked only if Google handles the emails of its address (built in #96) | Not applicable before |
| Passwords | Stored with Argon2id; 8 to 128 characters; the most common ones are refused | Any 6 characters were accepted, checked only on the website at sign-up |
| Setup and debug | No setup, debug or data-wiping endpoints; somebody becomes an admin with a command on the server, recorded in the audit log, and with no web address (built in #98) | Public OTP debug endpoint; default admin setup key; seed wipe endpoint |
| Rate limits | Sign-in by IP and email; reset and verification by email and IP; order creation by user; a global per-IP limit; 429 responses | No rate limiting |
| CSRF | Cookie-based CSRF token checked on every state-changing request, webhooks exempt because they are signature-verified, and a report of an error on the website because it changes nothing (#178) | Not applicable before; required with cookies |
| Responses | Built from explicit response records listing allowed fields; entities never serialized | Password hashes leaked by removing the wrong field name |
| Money | Totals always recomputed on the server; the client's expected total is only compared | Client-computed totals |
| Payments | Signature checked in constant time; payment fetched from Razorpay to confirm amount and capture; webhook signature over the raw bytes; events deduplicated by id; missing keys stop the app from starting | Webhook check broken; checks skipped when keys missing |
| Uploads | Admins only, at one address, up to 4 MB. The server checks the size that a picture claims, then paints it anew and stores only its own painting, never the file itself; never SVG; served only from an address of their own, `media.` in front of the shop's (built in #108) | Stored XSS through uploads served from the API origin |
| Search | Only letters and digits of what was typed reach the database, always as a parameter (#110) | Raw user input in database regular expressions |
| Browser | Content Security Policy on every page; only first-party scripts plus Razorpay on checkout; `frame-ancestors 'none'` | Third-party builder scripts that forwarded logs to framing pages |
| Headers | HSTS, `X-Content-Type-Options: nosniff`, `Referrer-Policy`, no server version headers | None set |
| Documentation | The program contains no API docs at all; the tests write them into a file | Public Swagger UI in production |

## What every answer of the API carries

Built in #64 (2026-12-19), and checked by `RequestRulesTest`.

| Header | Value | What it prevents |
|---|---|---|
| `X-Content-Type-Options` | `nosniff` | The browser guessing that data is a script |
| `Referrer-Policy` | `strict-origin-when-cross-origin` | Other sites learning which page a visitor came from |
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'` | An answer opened as a page from loading or doing anything |
| `Cache-Control` | `no-store`, unless the endpoint sets its own | Personal answers staying in a browser or cache |
| `Strict-Transport-Security` | 30 days, this address only, and only over HTTPS | A visit without encryption after the first one |

The website's pages carry the same, with a policy of their own, see below.
A request may be at most 128 KB, and 4 MB at the one address where admins upload pictures (#108).

## What a browser may do on our pages

Built in #73 (2026-12-20), and checked by `web/tests/addresses.test.ts`.
The policy is in `web/src/proxy.ts`, and covers every page.

| Rule | Value | What it prevents |
|---|---|---|
| Scripts | Files of ours, and scripts in the page that carry a number which is new for every answer | A script that somebody smuggled into a page, for example through a product text |
| Pictures | Our own address, and the one of the pictures of products | A picture from elsewhere, whose address can carry data away |
| Everything else that is loaded or called | Our own address only | Sending data to somebody else |
| Looks | Files of ours, and looks written on a single element | A smuggled style sheet that hides or fakes things |
| Forms | Send to our own address only | A form that sends a password elsewhere |
| Showing our pages inside another website | Never | Tricking people into clicking something they cannot see |

Razorpay's addresses join on the checkout page only (E13-01).

## How often is too often

Built in #65 (2026-12-19). Each ticket in the last column attaches its own limits.
The reasons are in [decisions.md](decisions.md), "How often is too often".

| What | Counted per | Limit | Attached by |
|---|---|---|---|
| Every request | internet connection | 600 a minute | #65 |
| Sign-in | email | 10 in 15 minutes | #92 |
| Sign-in | internet connection | 100 in 15 minutes | #92 |
| Asking for a password reset | email | 3 an hour | #94 |
| Asking for a password reset | internet connection | 20 an hour | #94 |
| Choosing a new password with a link | internet connection | 100 in 15 minutes | #94 |
| Changing the password or deleting the account, or trying to | user | 10 in 15 minutes for both together | #95, #167 |
| Signing in with Google | internet connection | 100 in 15 minutes | #96 |
| Registering, or asking for that email again | email | 3 an hour | #91 |
| Registering, or asking for that email again | internet connection | 20 an hour | #91 |
| Entering the password after opening the link | link | 10 in 15 minutes | #91 |
| Entering the password after opening the link | internet connection | 100 in 15 minutes | #91 |
| Authenticator app code | user | 5 in 15 minutes | #97 |
| Choosing offers and news by email, or stopping them | user | 20 an hour | #168 |
| A copy of the shopper's data | user | 5 a day in India, counted in the database | #166 |
| Making a new cart | internet connection | 100 an hour | #125 |
| Placing an order | user | 10 an hour | E12-04 |
| Telling us of an error on the website | internet connection | 10 in 10 minutes | #178 |

An internet connection is one IPv4 address, or the first half of an IPv6 address, which is what one household gets.
A refusal is 429 `rate_limited`, and its `Retry-After` header says how many seconds to wait.
A sixth copy of the data in a day is 429 `too_many_exports` instead, without `Retry-After`, because the next day begins at midnight in India.

## Secrets

- Secrets never enter git, in three layers.
`.env` files are git-ignored.
gitleaks, an open-source secret scanner, checks the staged changes in the pre-commit hook and, in `make ci`, the branch's own commits plus every tracked file as it is now.
GitHub's own secret scanning and push protection watch the whole history and every push.
Every run redacts what it finds, so no log ever repeats a secret.
- A false alarm is allowed by one entry in `.gitleaks.toml`, added by anyone through a pull request, each with a description starting `YYYY-MM-DD:` and a reason (owner decision, 2026-09-14).
A check enforces the dated reason. Inline `gitleaks:allow` comments are refused, and an entry narrowed by commit id is refused because squash merging changes commit ids.
- The person pushing may bypass a GitHub push protection block by giving a reason; GitHub alerts the owner either way, and only the owner receives those alerts (owner decision, 2026-09-14).
Owner-only approval of a bypass needs GitHub's paid Secret Protection add-on, which is not bought.
- Development uses test-mode keys in a local `.env`, copied from `.env.example`, which lists every setting.
- The backend has no default for any setting, except for the public addresses of Google, and does not start when one is missing, blank or malformed. The message names the setting and never prints a value.
- Production secrets live in AWS SSM Parameter Store as encrypted values and reach the server at deploy time.
- CI deploys through short-lived AWS credentials (GitHub OIDC), never stored access keys. Since 2026-12-25 GitHub Actions runs only the heavy tests, so how to deploy is a question for the owner before it is built.
- Any secret that ever reaches a commit (pushed or not), a pushed branch, a document, a chat, a ticket or a log is treated as public and rotated the same day (owner decision, 2026-09-14).
A key the pre-commit hook blocked before any commit existed does not need rotating, only removing.
- The repository is public: account ids, live resource ids and credential status belong in the private operations reference described in [runbook.md](runbook.md), never in this tree.

## Links with a secret

The secret in a link of ours stands after a `#`, such as `/verify-email#...` (#91). A browser never sends that part to a server.
So it is in no access log, and no other website learns it. The page reads it and sends it in the body of a request. The database holds only its SHA-256 hash.

## Audit log

Every action of an admin, and everything that matters for the safety of an account, leaves an entry: who, what, to what, when, and the values before and after (#104).
The running shop may add entries and read them. The database refuses it to change or delete one, so a break-in there cannot hide its traces.
Entries hold ids and no personal data. Only fields from a fixed list can be written down, and no secret is on it.
Nothing is written for a plain sign-in. The log lines `signed_in` and `request_refused` have those.

## Personal data

- Personal data (names, emails, phones, addresses) never appears in logs; request ids are logged instead.
Database errors are cut short for the same reason, because PostgreSQL explains a duplicate by repeating the row's values.
- A shopper's IP address may be logged for a security event only, such as repeated failed sign-ins (delegated choice, 2026-12-19).
- An email that waits is encrypted in the database, and its address and text are erased once it is sent (delegated choice, 2026-12-20).
- A report of an error to Sentry holds only what is on a fixed list, and nothing personal is on it (#178).
A request id leads from the report to our own log. Browsers never talk to Sentry, so it learns no shopper's IP address.
- Addresses on orders are snapshots, so deleting an account empties the account without changing an order or an issued invoice (#167).
- A shopper can export their data (#166) and delete their account (#167); orders, invoices and credit notes stay for 8 years.
To delete it they enter the password, or signed in with Google within the last ten minutes, so an open browser is not enough. Everything that names them goes in the same moment, and the database refuses to write anything new for a deleted account.
- The address for the last email of a deleted account waits for some moments in a table, and at most a week when the email cannot be written.
- Details of the legal duties: [../product/compliance.md](../product/compliance.md).

## Dependencies and scanning

- Dependabot, GitHub's dependency update bot, opens one grouped pull request per ecosystem per week (owner decision, 2026-09-14).
They need GitHub Actions, which is switched on again since 2026-12-25.
It covers GitHub Actions, Maven and pnpm. Docker images need no entry, because their names hold only the main version and each build takes the newest repaired one.
- Major version updates are skipped for Maven, pnpm and Docker and go through a planned ticket instead. GitHub Actions majors are still proposed.
- Dependabot security updates are on, so a published vulnerability gets its own pull request straight away. The major-version rule does not hold those back.
- **A Dependabot pull request is merged once `make ci` has passed on its branch, on the laptop** (owner decisions, 2026-09-23 and 2026-12-20). No check runs for it on GitHub.
An agent may do that merge; a major version bump still goes to the owner.
GitHub's auto-merge is not switched on, so nothing merges itself.
- Known vulnerabilities stop `make ci` when they are high or critical: `pnpm audit` for the website's libraries (#76), and `osv-scanner` for the backend's (#81).
- `make images` stops a release when an image's system packages have a high or critical hole with a repair for that release of the system, and reads every layer of both images for secrets (#86, [decisions.md](decisions.md), "The images for the servers").
- CodeQL, GitHub's code scanner, runs in advanced setup: `.github/workflows/codeql.yml` and `.github/codeql/codeql-config.yml`, reviewed like any other change.
It does not run, because its workflow is switched off (owner decision, 2026-12-20).
- CodeQL does not scan `legacy/`. It is the first version, kept as reference and never deployed.
- GitHub closes the Dependabot alerts from `legacy/` by itself. See "Alerts from `legacy/`" below.
- GitHub Actions pinned to full commit SHAs with read-only default permissions, checked by the `workflow-pins` check in `make ci`.
- An OWASP ZAP baseline scan runs nightly against staging.

## Alerts from `legacy/`

A **Dependabot alert** is GitHub's warning that a listed library has a known weakness.
An **auto-triage rule** is a setting of the repository on GitHub that closes matching alerts by itself.

Two such rules stand under Settings, Advanced Security, Dependabot rules (owner decisions, 2026-10-01).
Claude made them on 2026-12-23 with the owner's login, because the owner asked for it.

| Rule | Matches | Action |
|---|---|---|
| `legacy reference code: backend` | `manifest:legacy/backend/requirements.txt` | Dismiss, indefinitely |
| `legacy reference code: frontend` | `manifest:legacy/frontend/package.json` | Dismiss, indefinitely |

- **What they hide:** every alert for a library of those two files, whatever its severity.
That is safe only because the first version is never deployed.
- **Why two:** one rule joins its filters with "and", so one rule that names both files would match nothing.
- **The path is written in full.** A wildcard, such as `manifest:legacy/*`, is accepted and never matches.
- **A closed alert is not gone.** The alerts page lists them with the filter `resolution:auto-dismissed`.
- Alerts for any other file, such as those of `api/` and `web/`, stay open as usual.

How to check that the rules still work: [runbook.md](runbook.md), "Alerts from `legacy/`".

## Infrastructure

- No SSH port on servers; access through AWS Systems Manager.
- The database sits in private subnets, reachable only from the application server.
- Two database roles: one for migrations, one for the running app, which cannot alter tables.
- Root account protected with MFA; CI and servers use roles, not long-lived keys.

## Before launch

An OWASP ASVS Level 2 walkthrough (a standard checklist of web application security requirements) using the security skill, with every item either met or written up with the reason.

## See also (do not follow recursively)

- [../services/identity/README.md](../services/identity/README.md) - accounts, sessions and sign-in
- [../services/payment/README.md](../services/payment/README.md) - Razorpay verification
