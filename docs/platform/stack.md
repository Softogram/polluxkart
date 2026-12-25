# Technology stack

Parent: [platform/](README.md) | Index: [docs/](../README.md)

**Status: PROPOSED (2026-09-13), with the backend platform versions confirmed on 2026-09-27 and Spring Boot moved to 4.2 on 2026-12-19.** Written from the plan the owner approved on 2026-09-13. Owner decisions are marked in [decisions.md](decisions.md); everything else here is confirmed or changed in its GitHub ticket before anything is built on it.
Versions were checked against official release information on 2026-09-13 and again on 2026-09-27.
The owner decided on Spring Boot, Next.js with TypeScript, AWS Mumbai and the latest versions.
**PostgreSQL as the database, Java 25 LTS and PostgreSQL 18 are owner decisions as of 2026-09-27, and Spring Boot 4.2.x as of 2026-12-19** (decisions.md, "Database: PostgreSQL", "Which \"latest\"" and "Spring Boot 4.2.x").
The E03-01 spike (#55) confirmed the backend library versions on 2026-12-19. They are in "Confirmed backend versions" below.

## Backend

| Piece | Choice | Version | Why |
|---|---|---|---|
| Language | Java | **25 LTS** | The newest long-term support (LTS) release. Java 26 (March 2026) and 27 (due 15 September 2026) are short-term releases that stop getting security fixes after six months. The next LTS is Java 29, expected September 2027. |
| Framework | Spring Boot | **4.2.x** (4.2.1 was current on 2026-12-19) | The current supported line, with Spring Framework 7.1 and Spring Security 7.2. Transactions, security and data access are mature and well documented. |
| Build | Maven | 3.9.x with the Maven wrapper | Boring and readable, and it refuses circular dependencies between modules, which enforces service independence. |
| Web layer | Spring Web MVC | from Boot | Plain request-per-thread code is easier to read and debug than reactive code, and Java's virtual threads handle concurrency. |
| Data access | Spring Data JPA with Hibernate | from Boot | Standard, with `ddl-auto=validate` so the database schema is owned by migrations, not by Hibernate. |
| Migrations | Flyway | from Boot | Versioned SQL files per service schema, run once before the app starts. |
| Module boundaries | Spring Modulith, ArchUnit | 2.2.0, 1.5.1 | Tests that fail the build when one service reaches into another's internals, plus durable in-process events. |
| API documentation | springdoc-openapi | 3.3.0 | Generates the OpenAPI document from code, in the tests only. |
| Rate limiting | Bucket4j core, behind our own filter | 8.23.0 | In-memory limits for one instance. |
| Scheduled jobs | Spring's scheduler with ShedLock, behind our own `Job` | 7.12.0 | A database lock keeps a job from running twice if a second instance is ever added. |
| PDF invoices | Thymeleaf templates with OpenHTMLtoPDF | from Boot, 1.2.9 | HTML templates an accountant can review, rendered to PDF on the server. It joins no letters of India's scripts, so Java draws such a name as a picture (#156). |
| Passwords | Spring Security's Argon2id, computed by BouncyCastle | from Boot, 1.87 | Slow on purpose, and it counts every letter of a long password. |
| Emails | Thymeleaf templates, Amazon's library for SES and SQS | from Boot, 2.61.3 | The same template tool as the invoices. Of Amazon's library only the parts for SES and for SQS, the queue with the bounces, with its smallest HTTP client. |
| Tests | JUnit 5, Testcontainers, AssertJ | from Boot | Integration tests run against a real PostgreSQL in a container. |

### Confirmed backend versions (checked 2026-12-19)

Each library was started and used once in a single throwaway project on Java 25.0.1, against PostgreSQL 18.7 in a container.
"From Boot" means Spring Boot's own version list picks it, so it moves when Spring Boot moves.

| Library | Maven coordinate | Version | Result |
|---|---|---|---|
| Spring Boot | `org.springframework.boot:spring-boot-starter-parent` | 4.2.1 | Works |
| Spring Modulith | `org.springframework.modulith:spring-modulith-bom` | 2.2.0 | Works: boundaries and stored events |
| springdoc-openapi | `org.springdoc:springdoc-openapi-starter-webmvc-api` | 3.3.0 | Works, and no longer brings in Jackson 2 |
| ShedLock | `net.javacrumbs.shedlock:shedlock-spring`, `shedlock-provider-jdbc-template` | 7.12.0 | Works |
| ArchUnit | `com.tngtech.archunit:archunit-junit5` | 1.5.1 | Works |
| Bucket4j core | `com.bucket4j:bucket4j_jdk17-core` | 8.23.0 | Works behind our own filter |
| OpenHTMLtoPDF | `io.github.openhtmltopdf:openhtmltopdf-pdfbox` | 1.2.9 | Works, with the rupee sign from an embedded font |
| Flyway | `spring-boot-starter-flyway`, `org.flywaydb:flyway-database-postgresql` | 12.11.0, from Boot | Works |
| Testcontainers | `org.testcontainers:testcontainers-postgresql` | 2.0.5, from Boot | Works |
| Jackson 3 | `tools.jackson.core:jackson-databind` | 3.1.9, from Boot | Works: paise stay whole numbers, decimals keep their scale |
| Hibernate | `org.hibernate.orm:hibernate-core` | 7.4.18, from Boot | Starts; no entity was mapped in the spike |
| Thymeleaf | `org.thymeleaf:thymeleaf-spring6` | 3.1.7, from Boot | Works for rendering the PDF page, and for the emails since #101 |

What each check did is in [the E03-01 design](../design/low-level/issue-55-backend-versions-spike.md), under "Results".
A desk check on 2026-09-27 found eight of the nine ready and one not: the third-party Bucket4j Spring Boot starter has no Spring Boot 4.1 release, so **rate limiting uses Bucket4j's core library behind a filter this project writes** (owner decision, 2026-09-27).
That check also found three Maven coordinates that have moved house and would otherwise pull a jar last released in 2021 or 2024.
Both are written up in [the E03-01 design](../design/low-level/issue-55-backend-versions-spike.md), which the spike follows.

## Database

| Piece | Choice | Version | Why |
|---|---|---|---|
| Database | PostgreSQL | **18** | The newest stable major version, supported on AWS RDS. PostgreSQL 19 was released on 2026-11-19; move to it once RDS supports it and a restore drill passes on staging. PostgreSQL 18 also generates UUIDv7 ids natively. |
| Hosting | AWS RDS | PostgreSQL 18 | Managed backups, point-in-time restore and patching. |
| Extensions | `citext`, `pg_trgm` | bundled | Case-insensitive emails. `pg_trgm` was meant for the search, which does without it (#110). |

## Frontend

| Piece | Choice | Why |
|---|---|---|
| Framework | Next.js 16 (App Router) | Server-side rendering for fast product pages, search engines and WhatsApp link previews. |
| Language | TypeScript 6, strict mode | The code states the shape of its data, so mistakes show up before running. TypeScript 7 is out, but the lint rules do not support it yet. |
| Package manager | pnpm, lockfile committed | Fast, strict, reproducible installs. |
| Runtime | Node.js 26 LTS, fetched by pnpm | The newest long-term version, with security fixes about a year longer than 24. |
| Styling | Tailwind CSS v4 | Carries the existing theme tokens unchanged. |
| Components | Our own, on the browser's own form fields and dialog. shadcn/ui on Radix only where the browser has nothing that fits | Phones show the lists their owners know, and shoppers download less. |
| Data and forms | openapi-fetch, and for forms the browser's own checks with a small helper of ours (#91). TanStack Query and Table only for an admin page that needs them, and none does yet (#105) | A typed client generated from the API, and forms that show server errors on the right field. Shoppers download no library for it. |
| Tests | Vitest, Testing Library, Playwright, axe, Lighthouse | Unit, component, end-to-end, accessibility and performance checks. |

## Infrastructure and vendors

| Piece | Choice | Why |
|---|---|---|
| Cloud | AWS, Mumbai region (`ap-south-1`) | Already in use, close to shoppers. |
| Compute | EC2 Graviton with Docker Compose | One server per environment is enough at launch; auto-recovery and a scripted rebuild cover failure. |
| Reverse proxy | Caddy | Automatic HTTPS certificates and a short readable config. |
| Infrastructure as code | Terraform | Staging and production built from one definition, rebuildable in minutes. |
| Images | S3 behind CloudFront | Cheap storage, fast delivery. |
| Email | AWS SES, and Mailpit on our own computers | Transactional email at very low cost, and a fake inbox that sends nothing on. |
| Secrets | AWS SSM Parameter Store | Encrypted, readable only by the server, never in git. |
| Payments | Razorpay | Indian cards, UPI, net banking; plus cash on delivery handled by the store. |
| Sign-in | Google OAuth client | Sign in with Google without Firebase. |
| Error monitoring | Sentry (free plan, EU region), with a small sender of our own in the API (#178) | One report for each unexpected error, and a list of what may be in it, so no shopper's data. |
| Analytics | Google Search Console at launch; Plausible optional | No cookie banner needed; business numbers come from our own database. |
| CI | `make ci` on the laptop for the light checks, and `make ci-heavy` on GitHub Actions for the heavy ones, before every merge and every release (2026-12-25) | The laptop stays cool, and a public repository pays nothing. |

## Upgrade policy

- Patch releases of Spring Boot, PostgreSQL minor versions and Next.js are applied within a month, through Dependabot pull requests.
- A new Spring Boot minor line (such as 4.2) is adopted once its first patch release is out.
- Java moves only between LTS releases.
- Major version updates for Maven, pnpm and Docker are not proposed by Dependabot; each goes through its own planned ticket (owner decision, 2026-09-14).
- PostgreSQL moves a major version once RDS supports it and a restore drill passes on staging.

## Sources for the version checks (2026-09-13)

- Spring Boot 4.1.1 release: https://endoflife.date/spring-boot
- Amazon RDS supports PostgreSQL 18: https://aws.amazon.com/about-aws/whats-new/2025/11/amazon-rds-postgresql-major-version-18
- PostgreSQL 19 Beta 3 in the RDS preview environment: https://aws.amazon.com/about-aws/whats-new/2026/08/postgresql-19-beta-3-amazon-rds-database-preview-environment/
- JDK 27 release date: https://www.infoq.com/news/2026/08/java-27-so-far/

## See also (do not follow recursively)

- [decisions.md](decisions.md) - the reasoning behind each choice, dated
- [../design/high-level/infrastructure.md](../design/high-level/infrastructure.md) - how the infrastructure pieces fit
