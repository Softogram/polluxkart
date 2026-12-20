# E03-11 Rate limiting

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app` and `api/shared-kernel`. Waiting for review.**
Ticket: #65 (E03-11), part of epic #13.
Test plan: [../test/issue-65-rate-limiting.md](../test/issue-65-rate-limiting.md)
Depends on: #64 (E03-10).

## Words used below

- **Rate limit:** how often something may happen in a period, such as 600 requests a minute. Whoever goes over it is refused for a while.
- **IPv4 and IPv6 address:** the number under which a device reaches us. IPv4 is the older, shorter kind, often shared by many. With IPv6, one household gets a whole block of them.
- **Proxy:** the web server in front of ours, Caddy, which passes requests on and tells us the visitor's address.

## What was already decided

- Sign-in at launch is email and password, and Google (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Rate limiting uses Bucket4j's core library behind a filter of our own (same place, see the entry about it).

## The change

### One limit for everything

`RateLimitFilter` is step 4 of the [filter chain](issue-64-http-filter-chain.md), before anything costs a database lookup.
It allows each connection `POLLUXKART_LIMITS_REQUESTS_PER_MINUTE` requests. The program does not start without that number.

| Who asks | Counted as |
|---|---|
| An IPv4 address | Itself |
| An IPv6 address | The first half of it, so a household cannot use a new one for every request |
| Our own servers | Not counted. The website builds pages for everyone and would soon be refused itself |
| Something that is no address | One visitor, all together. The proxy never sends this |

### Tighter limits for single things

A service knows things that a filter does not, such as which email signs in. It counts for itself:

```java
limiter.count(SIGN_IN_PER_EMAIL, email);
```

`Limit` and `RateLimiter` are in `shared-kernel`, so no service sees the library or where the numbers are kept.
Who reaches which limit is in [security.md](../../platform/security.md), "How often is too often". The tickets named there attach them.

### How it counts

Attempts come back one by one. With 3 in 15 minutes, one returns every 5 minutes.
So nobody can use up 3 at the end of one period and 3 more at the start of the next.

Each limit keeps its own list of at most 50,000 callers, and forgets a caller after one quiet period.
With one common list, a flood of made-up addresses could push out the count that protects a shopper's password.
A full list took about 15 MB when measured.

### What the caller sees

429 `rate_limited` in our usual shape, with `Retry-After` in whole seconds, rounded up.

### What the log shows

A flood leaves one line a minute for each connection, with its address in `client`.
A refusal by a service is one line each time, with the name of the limit, and never with the email or id.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The program restarts | Every count starts again. An attacker gains one more period |
| More than 50,000 callers of one limit | The least used ones are forgotten, and may start again |
| A thousand requests at the same moment | Counted exactly, tested |
| Many shoppers share one address | 600 a minute is meant to be enough. The setting can be raised without a new release |
| Somebody keeps trying one email | Its owner may be refused too. Google sign-in and the reset link still work |

## What later tickets must respect

- **E05-01:** as in #64, Caddy must replace `X-Forwarded-For`. If it passed nothing on, every visitor would look like our own server, and nobody would be limited.
- **E04:** when the website asks for one visitor, it must pass on that visitor's address.
- **E07-01, E07-02, E07-04, E07-07 and E12-04** attach their limits, each with a test of the attempt after the last.

## What is deliberately not covered

- A second copy of the API. Each would count for itself, so it needs a common store first (E20-10).
- A helper that tests a route's limit. The first route with one writes it.

## Questions on the ticket, and how they were settled

All are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "How often is too often". The owner can change them.
