---
name: polluxkart-security-checklist
description: Use when writing or reviewing anything in PolluxKart that touches sessions, login, password reset, Google sign-in, admin routes, a by-id read, uploads, payment webhooks, prices or totals, rate limits, browser security headers, secrets, dependencies or personal data, and before any security review or OWASP walkthrough. Holds the "second door" rule and the full checklist table.
---

# Security checklist for PolluxKart

**Status: DRAFT (2026-09-13).**
Written before any application code exists, so every path and route below is the approved plan, not built code.
When the repository disagrees with this skill, the repository wins; fix this skill in the same pull request.

Sources: `docs/platform/security.md` (the full policy and limit values), `docs/platform/decisions.md`, `docs/legacy/audit-2026-09.md` sections 1 and 2 (every rule here answers a real hole in the first version).

## Words used below

- **Session token:** a long random string the server gives the browser at login, which proves who is calling on later requests.
- **Hash:** a one-way fingerprint of a value, so the database can check a token without storing the token itself.
- **httpOnly cookie:** a cookie the browser sends to the server but page scripts cannot read, so injected JavaScript cannot steal it.
- **IDOR (Insecure Direct Object Reference):** changing an id in a request shows or changes someone else's data.
- **CSRF (Cross-Site Request Forgery):** another website making the shopper's browser send a request to our API with the shopper's cookies.
- **CSP (Content Security Policy):** a response header that tells the browser which scripts, images and frames a page may load.
- **HMAC:** a code computed from a message and a shared secret, proving the message came from someone who knows the secret.
- **TOTP (Time-based One-Time Password):** the six-digit code an authenticator app shows, which changes every 30 seconds.
- **OAuth and PKCE:** OAuth is the standard behind "Sign in with Google"; PKCE (Proof Key for Code Exchange) stops a stolen sign-in code from being used by anyone else.
- **S3:** Amazon's storage for files.
- **Painting a picture anew:** reading its dots and writing a new file with them. Whatever else was in the old file is gone.
- **SSM Parameter Store:** the AWS service holding production secrets, readable only by our server's AWS role.
- **DTO (Data Transfer Object):** a class that exists only to shape what the API sends or receives.
- **PII (Personally Identifiable Information):** data that identifies a person, such as name, email, phone or address.
- **DPDP Act 2023:** India's Digital Personal Data Protection Act, the law on collecting and handling personal data.

## The second door rule (decided 2026-09-13)

**If one path to some data is guarded, every other path to the same data needs the same guard.**
**A comment claiming a guard is not a guard, and a hidden button is not a guard.**
Real examples of a second door to look for:

- Order detail checks ownership, but the invoice PDF download by invoice id does not.
- The address book checks ownership, but `POST /api/v1/checkout/quote` accepts any `addressId`.
- Product editing sits under `/api/v1/admin/`, but a bulk import route was added somewhere else.
- The admin page hides a button from customers, but the API route behind it has no role check.
- A method carries `// only called by admins` and nothing enforces it.

When you add or change a guard, search every controller, export, download and Next.js server route that reads the same table, and add a test for each path.

## Sessions: verify on every request (built in #92)

- The session is 32 random bytes from `SecureRandom`, sent as `__Host-pk_session` with `Secure`, `HttpOnly`, `SameSite=Lax` and `Path=/`.
- The `__Host-` prefix makes the browser refuse the cookie unless it is secure, has no domain and has path `/`, so a subdomain cannot overwrite it.
- `user_sessions` stores only the SHA-256 hash; a fast hash is safe here because the token is random, unlike a password.
- A new token is issued at login and after the code of an admin, and logout deletes the row.
- Every new password ends every session of that user, and the open reset links (`PasswordChanges`, #94, #95). Whoever changes it while signed in gets a new session at once.

```java
// Wrong (the first version): the role was frozen into a token at login and trusted for 24 hours
String role = token.getClaim("role");

// Right: SessionFilter asks on every request, and one query reads session, role and status
SignedInUser user = identity.whoIs(new SessionToken(cookie.getValue()));  // null: nobody, or no longer
```

Never cache the user between requests; one indexed query per request is cheap, and a cache brings stale roles back.

## Authorization

Deny by default, and guard the whole admin tree with one rule.
Built in `SecurityConfiguration` (#64). The example shows where it is heading:

```java
http.authorizeHttpRequests(auth -> auth
        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")                // every admin route, one rule; without the code, an admin has another role
        .requestMatchers(HttpMethod.GET, "/api/v1/categories/**", "/api/v1/products/**", "/api/v1/brands/**",
                "/api/v1/search", "/api/v1/delivery-estimate").permitAll()
        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register").permitAll()
        .requestMatchers(HttpMethod.POST, "/api/v1/webhooks/**").permitAll()  // the HMAC is their guard
        .requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
        .anyRequest().hasAnyRole("CUSTOMER", "ADMIN"));                      // anything not listed needs a session
```

- Every admin route lives under `/api/v1/admin/`, with no exceptions.
- `WhoMayCallWhatTest` (#100) calls every address of the program as every kind of visitor, and fails for a new one until somebody says who may call it (see `polluxkart-testing`).
- Every by-id read or write of an owned resource puts the owner in the query itself.

```java
// Wrong: any logged-in shopper can read any order by changing the id
Order order = orders.findById(orderId).orElseThrow(OrderErrors::notFound);

// Right: "not yours" looks exactly like "does not exist", so ids cannot be probed
Order order = orders.findByIdAndCustomerId(orderId, caller.userId()).orElseThrow(OrderErrors::notFound);
```

- Owned resources include orders, invoices, credit notes, payments, addresses, carts, wishlists, reviews and data export files, and each has an IDOR test.
- Request records never bind straight to entities, so a shopper sending `"role": "ADMIN"` changes nothing.
- Search and every other query use bound parameters, never SQL built from strings.

## Admin accounts

- An admin enters a code from an authenticator app each time they sign in (#97). Until then they have the role `NEEDS_CODE`, and everything but `/me/authenticator` and `/auth/code` answers 403 `totp_required`.
- The app's key is encrypted with `EncryptionKey` (a setting, on servers from SSM) and tied to the user. The last used time step is stored, so a code cannot be used again. 5 tries in 15 minutes.
- An admin who lost their phone gets `forget-authenticator <address>`, run on the server. There are no backup codes.
- No debug, setup, seed or data-wipe endpoint exists in any environment, staging included.
- Somebody becomes an admin with `make-admin <address>`, run on the server through SSM Session Manager, never over HTTP (#98). They need an account first, so a typing mistake never invites a stranger.
- `remove-admin <address>` takes the right away again, also from a disabled account (#164). No page makes or removes an admin, disables one, or removes their app: one stolen admin session must not shut the others out.
- Only `AdminCommand` and the service `Admins` can change a role, and a test fails for a third class.
- Every admin write publishes an `AuditEntry` in its transaction (#104): who, what, when, and values from the closed list `AuditedField`. The app's database role cannot update or delete entries.
- Every admin reads the log on "History of changes" (#165), through `GET /api/v1/admin/audit` only. It names admins, says "A shopper" for a shopper, and has no download, because a download would be a second door to the same data.

## Passwords, reset and Google sign-in

- Passwords are hashed with Argon2id (delegated choice, 2026-12-20) by `Passwords` in identity, never with SHA-256. Use it for every check, because it also limits how many run at once.
- Login returns the same `invalid_credentials` for an unknown email and a wrong password, and still runs a hash check for an unknown email so the response time gives nothing away.
- Password reset (#94) uses a single-use token stored as a hash, valid 30 minutes, which revokes every session when used. It signs nobody in, so it cannot skip an admin's second step.
- Reset and registration give identical responses whether or not the email exists, and take as long. Where only one case has work to do, publish an event in both and let a listener do it after the answer, as `PasswordChanges` does.
- There is no account before its address is confirmed, and that takes the link from the email **and** the password from the form (#91). Never let a link alone create an account or sign somebody in: it may be a stranger's registration.
- Every token in a link is hashed, single-use and expiring (`Token`), and stands after the `#` of the address.
- Google sign-in (#96) uses Spring Security's parts for PKCE, `state`, `nonce` and the id token (`Google` in identity), never a hand-written token check.
- A person at Google is known by the stable `sub` claim in `users.google_subject`, never by email alone after the first link.

**Account linking rule (delegated choice, 2026-12-20).**
Google must report `email_verified=true`, or sign-in is refused.
If a local account already has that email, it is linked only when Google handles the emails of the address: `@gmail.com`, or the claim `hd` is set. For any other address, Google's word may be years old.
It also relies on every account having a confirmed address. If that ever changes, its password must be wiped and its sessions revoked first, because someone may have registered the shopper's email to plant a password.
A password that is chosen with a link by email removes the link to Google.
After sign-in, a `next` target must be a relative path on our own site, so a link cannot bounce the shopper to an attacker's site.

## Rate limits (decided 2026-09-13)

Bucket4j, a Java rate-limiting library, counts requests in memory on our single instance.
The numbers are in `docs/platform/security.md`, "How often is too often"; every refusal is 429 `rate_limited` with `Retry-After`.

| Endpoint | Counted per | Stops |
|---|---|---|
| Login | IP and email | password guessing |
| Password reset request | IP and email | email flooding, account probing |
| Registration, also sent again | IP and email | email flooding and SES reputation damage |
| Confirming an address | link and IP | guessing the password, and using up our memory |
| TOTP check | user | guessing six-digit codes |
| Order creation | user | stock hoarding, COD abuse |
| Everything | IP | scraping and floods |

- The client IP comes from `X-Forwarded-For`, which Caddy (our HTTPS web server) overwrites, and Spring trusts it only from Docker's networks and the machine itself, via `server.tomcat.remoteip.internal-proxies`.
- In-memory buckets are correct for one instance only; adding a second instance requires a shared store first, recorded in the ADR.

## Browser protections

- **CSRF:** Spring Security's cookie token (`__Host-XSRF-TOKEN`) plus request header on every POST, PUT, PATCH and DELETE, on top of `SameSite=Lax`; details in `polluxkart-http-api`.
- The Next.js server forwards the CSRF header when it calls the API for the shopper, and the only exempt routes are the webhooks, `/api/v1/webhooks/**`.
- **CSP (#73):** one policy for every page, in `web/src/proxy.ts`, with a nonce: a random value per response that marks which inline scripts are ours.
- It has `default-src 'self'`, `object-src 'none'`, `base-uri 'none'`, `form-action 'self'` and `frame-ancestors 'none'`. `img-src` adds the address of the product pictures (`MEDIA_ADDRESS`, #108). Only `/orders/<number>/pay` adds Razorpay's script, frame and the addresses its script talks to (#138).
- Razorpay's Checkout.js script and frame hosts are allowed on `/orders/<number>/pay` only (#138), and only first-party scripts load anywhere else.
- Other headers of the website are in `web/next.config.ts`: `Strict-Transport-Security`, `X-Content-Type-Options: nosniff`, `Referrer-Policy: strict-origin-when-cross-origin` (`no-referrer` on pages whose URL carries a token), and `Cache-Control: no-store` on authenticated API responses.
- The Next.js internal revalidate route is reachable only on the Docker network and still checks its shared secret with a constant-time compare.

## Uploads (built in #108)

1. The admin's browser makes a JPEG of at most 1600 pixels out of a JPEG, PNG, WebP or AVIF, and sends it to our API. Nothing goes straight to S3, so nothing unchecked is ever stored.
2. `BodyLimitFilter` lets 4 MB through at this one address, and only with a `Content-Length`. Without one it stays at 128 KB, because nobody knows yet who sends it.
3. **`PictureFiles` is the check, and the only one.** It counts the passes of the JPEG and reads its size before it paints, so a small file can fill neither the memory nor the processor. Then it paints the picture anew.
4. **We store our own painting and never the file that came.** So a hidden script, a place or a second file behind the picture is gone, without a list of what to look for.
5. Files are named by the SHA-256 hash of what was sent, and served as `image/jpeg` with `nosniff`.
6. Pictures are served only from an address of their own, `media.` in front of the shop's, never from the API, so a bad file can never run as our page.
7. A picture of any other kind, such as one of a brand, goes through the same class. A kind of file that we cannot paint anew, such as a PDF, needs a design of its own.
8. **The signature on invoices is the one exception to 3 and 6** (#154): whoever has it can sign as the shop, so it lies in the invoice service's database, painted anew by `SignatureFile` with the same checks, and the API gives it only to an admin who entered their code, as `image/jpeg` with `nosniff` and `no-store`. Never give it a public address.

## Payments: webhooks and prices

The webhook HMAC is computed over the exact bytes received, never over re-serialized JSON, which is how the first version broke (audit section 1.6).

```java
@PostMapping("/api/v1/webhooks/razorpay")
ResponseEntity<Void> webhook(@RequestBody byte[] rawBody,
                             @RequestHeader("X-Razorpay-Signature") String signature,
                             @RequestHeader("X-Razorpay-Event-Id") String eventId) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(props.webhookSecret().getBytes(UTF_8), "HmacSHA256"));
    byte[] expected = HexFormat.of().formatHex(mac.doFinal(rawBody)).getBytes(US_ASCII);
    if (!MessageDigest.isEqual(expected, signature.getBytes(US_ASCII))) {  // constant time: no timing hints
        throw PaymentErrors.webhookSignatureInvalid();                       // 400, logged as event webhook_signature_failed
    }
    webhooks.recordIfNew(PROVIDER_RAZORPAY, eventId, rawBody);             // unique event id: a replay changes nothing
    return ResponseEntity.ok().build();
}
```

- A missing webhook secret stops the app at boot (see `polluxkart-error-handling`).
  Built (#140) as `RazorpaySettings.webhookSecret`: at least 16 characters, and never the key secret, so one leak does not open both doors.
- The example's shape is built (#140) as `RazorpayWebhookController` and `RazorpayMessages.receive` in payment. Both headers are optional there, so a missing one answers `webhook_signature_invalid` or keeps the message under its hash, rather than a 400 of Spring's own.
- The checkout verify call checks Razorpay's signature the same way, then fetches the payment and confirms amount, currency, order id and capture before confirming anything.
- **Never trust a price, discount, shipping fee, tax or total sent by the client.**

```java
// Wrong: the browser decides what we charge
gateway.createOrder(request.totalPaise());

// Right: the server computes the quote; the client's number is only a check that nothing moved
Quote quote = checkout.quote(caller, request.cartId(), request.addressId(), request.couponCode());
if (quote.totalPaise() != request.expectedTotalPaise()) throw OrderErrors.priceChanged(quote);  // 409 with the fresh quote
```

## Responses: allowlists, never blocklists

The first version removed a field called `password` while the stored field was `password_hash`, and leaked every hash (audit section 1.5).

```java
// Wrong: returns the entity, so every field added later leaks too
return userRepository.findAll();

// Right: a record listing exactly what the screen needs
public record AdminUserView(UUID id, String email, Role role, UserStatus status, Instant createdAt) {
    static AdminUserView from(User u) { return new AdminUserView(u.id(), u.email(), u.role(), u.status(), u.createdAt()); }
}
```

- No JPA entity is ever returned from a controller, enforced by an ArchUnit rule (a test that checks code structure).
- A test asserts the exact set of JSON keys for every response that describes a user, so a new field needs a deliberate test change.
- Actuator (Spring Boot's operations endpoints) exposes only `health`, on an internal port Caddy never routes to, because `heapdump` and `env` contain secrets and session tokens.

## Secrets (decided 2026-09-13)

- Production and staging secrets live only in SSM Parameter Store under `/polluxkart/<environment>/`, and each server's role reads only its own environment.
- Locally, secrets live only in a gitignored `.env`; `.env.example` is committed with names and placeholder values only.
- No AWS access keys exist anywhere: the server uses its instance role, and GitHub Actions deploys through OIDC (short-lived credentials GitHub requests per run). Since 2026-12-25 GitHub Actions runs only the heavy tests: ask the owner before building a deploy.
- `gitleaks`, a secret scanner, runs in the pre-commit hook (`gitleaks git --pre-commit --staged`, the form that replaced the older `gitleaks protect`) and in `make ci`, through `tools/secrets/scan.py`.
- A false alarm is allowed only by an entry in `.gitleaks.toml` with a description starting `YYYY-MM-DD:` and a reason. Inline `gitleaks:allow` comments are refused.
- **Any secret that ever reaches a commit is public, and is rotated the same day**, whether or not the commit was pushed; follow the rotation steps in `docs/platform/runbook.md`.
A key the pre-commit hook blocked before any commit existed only needs removing (owner decision, 2026-09-14).
- A settings record holds a secret as `Secret`, never as a `String`, because a Java record prints every field by default and one debug log would expose it.

## Dependencies

- `pnpm audit` checks the website's libraries for known vulnerabilities in `make ci` (#76). Those that only build or test it are left to Dependabot.
- `osv-scanner` checks the backend's libraries in `make ci-heavy` (#81), from the list that the build writes. Never point it at the jar files: it gives half of them a wrong name.
- Dependabot opens weekly update pull requests. CodeQL, GitHub's code scanner, does not run (owner decision, 2026-12-20).
- A high or critical finding is fixed before merge, and any ignore entry carries a dated reason.

## Personal data and the DPDP Act

- No PII, tokens, cookies, signatures or presigned URLs in logs; log ids instead (see `polluxkart-observability`).
- Collect only what an order, invoice or delivery needs, and show admins only what the task needs.
- The privacy notice lists every processor (Razorpay, AWS, Google, Sentry) in plain language.
- A report of an error holds only what `ErrorReport` allows (#178). A new field there needs a reason, and never the message of an exception.
- Marketing consent is separate from service consent and never pre-ticked, recorded in `consents`.
- Access, correction and erasure requests go through `data_requests`, and erasure anonymises personal data while invoices are kept for the GST retention period.
- The breach runbook in `docs/platform/runbook.md` holds who to notify under the DPDP rules and how fast.

## The checklist table

| Area | What must be true | How it is proven |
|---|---|---|
| Sessions | Opaque token, hash stored, user and role reloaded every request | Integration test: disable a user, the next request is 401 |
| Authorization | Deny by default, whole admin tree guarded | Generated admin sweep: 401 anonymous, 403 customer |
| IDOR | Owner is part of every by-id query | Customer B test against each of A's resources |
| Second door | Every path to guarded data has the same guard | One test per path, named in the pull request |
| Admin | TOTP required, first admin by a command, audit row per write | `AdminCodesTest` calls every address with the password only |
| No debug routes | No setup, seed, wipe or debug endpoint | Every new route shows up in the committed OpenAPI spec diff, reviewed in the pull request |
| Password reset | Single-use hashed token, 30 minutes, revokes sessions, identical responses | E2E reset via Mailpit, old session dead |
| Google sign-in | PKCE, `email_verified`, keyed by `sub`, linked only where Google handles the emails | `GoogleSignInTest` and `GoogleTest`, with a stand-in for Google |
| Rate limits | Login, reset, registration, TOTP, orders, global per IP | Test the N+1th attempt returns 429 with `Retry-After` |
| CSRF | Token required on unsafe methods, webhook the only exemption | Test a POST without the token returns 403 `csrf_invalid` |
| CSP and headers | One policy for every page, Razorpay only on checkout | `web/tests/addresses.test.ts` checks the headers. Playwright (E05-06) and fails on any CSP violation in the browser console |
| Uploads | Painted anew by `PictureFiles`, limits before painting, media domain | `PictureFilesTest` and `PicturesTest`: HTML renamed `.png`, an SVG, hidden data, an enormous size, thousands of passes |
| Webhooks | HMAC over raw bytes, constant time, deduped by event id | Razorpay's documented examples pass; 10 replays give 1 transition |
| Prices | Server computes every amount | Tampered total returns 409 `price_changed` |
| Responses | Explicit record allowlists, no entities | Exact JSON key set test; ArchUnit rule |
| Secrets | SSM and local `.env` only, gitleaks everywhere | `make ci` gitleaks step; boot fails without required values |
| Dependencies | No known high or critical vulnerability | `pnpm audit` in `make ci`, osv-scanner for the backend, Dependabot, CodeQL |
| Personal data | No PII in logs, DPDP rights handled | Log capture test on register and reset flows |

## Checklist before you open a pull request

- [ ] Every row of the table your change touches is still true, and its proof still runs in `make ci`.
- [ ] Any new guard has a matching guard and test on every other path to the same data.
- [ ] New admin routes live under `/api/v1/admin/` and appear in the sweep output.
- [ ] New owned resources are fetched with the owner in the query and have an IDOR test.
- [ ] No request amount is trusted, and no response is built from an entity.
- [ ] New secrets are in `.env.example` as placeholders, have SSM entries planned, are validated at boot, and are held as `Secret`.
- [ ] No log line added by this change contains an email, phone, address, name, token or signature.
- [ ] The vulnerability checks and gitleaks are clean, with no new unexplained ignore entries.
- [ ] No em dash anywhere in the change.
