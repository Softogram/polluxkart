# E03-10 HTTP filter chain: security headers, body size limit and CSRF

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #64 (E03-10), part of epic #13.
Test plan: [../test/issue-64-http-filter-chain.md](../test/issue-64-http-filter-chain.md)
Depends on: #61 (E03-07).

## Words used below

- **Filter:** code that every request passes before any controller.
- **CSRF (Cross-Site Request Forgery):** another website makes a shopper's browser send a request to us, and the browser adds the shopper's cookies.
- **CORS (Cross-Origin Resource Sharing):** a server's permission for another website to read its answers.
- **HSTS (Strict-Transport-Security):** a header that tells a browser to use only HTTPS for this address from now on.
- **Webhook:** a message that another company's server sends us, such as "this payment went through".
- **Proxy:** the web server in front of ours, Caddy, which handles HTTPS and passes requests on.

## What was already decided

- Sign-in uses cookies, with email and Google (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Razorpay's webhooks arrive without a cookie and are proven by a signature (owner decision, 2026-09-13, same place).

## The change

### In this order

| # | Step | Refuses with | Where |
|---|---|---|---|
| 1 | Request id | | `RequestIdFilter`, #62 |
| | Catches a failure in any later filter | 500 | `UnexpectedErrorFilter`, #62 |
| 2 | Security headers | | `SecurityConfiguration` |
| 3 | Body size, at most 128 KB, and 4 MB for a picture that an admin uploads (#108) | 413 `payload_too_large` | `BodyLimitFilter` |
| 4 | Rate limit | 429 | #65 |
| 5 | Who is calling | | E07-02 |
| 6 | CSRF, for every change | 403 `csrf_invalid` | `SecurityConfiguration` |
| 7 | May this caller use this address? | 401 `unauthenticated`, 403 `forbidden` | `SecurityConfiguration` |

The headers come before everything that can refuse, so every refusal has them too.
Their list is in [security.md](../../platform/security.md).

### Closed unless named

Open to strangers are `GET /api/v1/health`, `GET /api/v1/csrf` and `POST /api/v1/webhooks/**`.
Everything else answers 401, also an address that does not exist, so a stranger cannot find out which ones do.
A test calls every address the program has, and fails when one is open that is not on its own list.

### The token for changes

1. The website calls `GET /api/v1/csrf` once and gets the cookie `__Host-XSRF-TOKEN`. The answer itself holds the same value, because Safari shows a script a new cookie up to 10 milliseconds too late (found in #99).
2. With every change it sends the same value in the header `X-XSRF-TOKEN`.
3. We compare the two. Another website can make the browser send the cookie, but it cannot read it, and it cannot add our header.

A browser accepts a cookie whose name starts with `__Host-` only over a secure connection and only from this exact address.
Without that, a page on `staging.polluxkart.com` could plant a value it knows.

Spring Security has a ready-made setting for this, `csrf.spa()`. It sets the cookie on every answer, and an answer that a cache keeps would hand one visitor's token to all others. So we do not use it.

### A body that does not say how long it is

Most requests announce their length, and a long one is refused unread.
One that does not is read up to the limit first, and handed on from memory.

### Who is really calling

Caddy passes on the visitor's address in `X-Forwarded-For`.
We believe it only from this machine and from Docker's networks, and take the last address that is not one of ours.
An address that a visitor wrote there is not believed.

### No login that nobody asked for

Left alone, Spring Boot invents a user at startup and writes the password into the log. That part is switched off.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The token is missing or old | 403, with a new cookie, so the website can try once more |
| A caller leaves in the middle of sending | One line at INFO, and no ERROR |
| An address with tricks in it, such as `//` or `;` | 400 in our own shape |
| A controller refuses with Spring Security's own exception | 401 or 403, the same as in front of it |
| An endpoint wants its answer kept by caches | It sets its own `Cache-Control`, which then counts alone |

## What later tickets must respect

- **E05-01 (compose file):** the Docker network needs an address between 172.16.0.0 and 172.31.255.255, and Caddy must replace `X-Forwarded-For` and not add to what a visitor sent.
- **E05-01, for work on your own machine:** Chrome keeps the `__Host-` cookie on `http://localhost`, tried by hand. Safari is known to refuse such cookies without HTTPS and was not tried.
- **E07-07:** admin addresses are closed to everyone until then.

## What is deliberately not covered

- Signing in (E07-02), the rate limit (#65), and the policy for the website's pages (E04-05).
- That a signed-in shopper gets 403 at an admin address. Nobody can sign in yet, so E07-10 tests it.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "What the API accepts, and from whom". The owner can change them.

1. **The largest request?** 128 KB, and 4 MB for a picture that an admin uploads (#108).
2. **HSTS?** On whenever the visitor came by HTTPS, for 30 days. No subdomains, and not on the browsers' built-in list.
