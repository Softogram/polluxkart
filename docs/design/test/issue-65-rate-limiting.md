# Test plan: E03-11 Rate limiting

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #65 (E03-11).
Design: [../low-level/issue-65-rate-limiting.md](../low-level/issue-65-rate-limiting.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `RateLimitTest` starts the whole program with five requests a minute, and sends real requests as different visitors.
- `InMemoryRateLimiterTest` tests the counting alone. Both move a clock by hand, so no test waits.

## Flow 1: the limit for everything

| Id | Case | Expected |
|---|---|---|
| R1.1 | The sixth request in a minute | 429 with `Retry-After: 12`, our usual shape, a request id and the security headers |
| R1.2 | Somebody else at the same moment | Passes |
| R1.3 | After 12 seconds | One passes, the next is refused |
| R1.4 | A change without a token, over the limit | 429 and not 403, so nothing else was checked |
| R1.5 | Six addresses of one IPv6 household, and one of another | The sixth is refused, the other household passes |
| R1.6 | Twenty requests from our own server | All pass |
| R1.7 | Two visitors whose address nobody can read | Counted together |
| R1.8 | Twenty refusals in one minute | One log line, with the address. A minute later, one more |

## Flow 2: a limit of a service

| Id | Case | Expected |
|---|---|---|
| R2.1 | Once too often | 429 with the right `Retry-After`. The log names the limit, and never the email |
| R2.2 | A limit without a name, a number or a period | Cannot be made |

## Flow 3: counting

| Id | Case | Expected |
|---|---|---|
| R3.1 | One millisecond before an attempt comes back, and exactly then | Refused, then allowed once |
| R3.2 | Another person, and another limit for the same person | Counted separately |
| R3.3 | 1,000 at the same moment, 50 allowed | Exactly 50 pass |
| R3.4 | Twice as many callers as are kept | The list stays within its size |
| R3.5 | A flood against one limit | The counts of another one stay |
| R3.6 | A caller who has been away for a period | Forgotten |

## Flow 4: the setting

| Id | Case | Expected |
|---|---|---|
| R4.1 | Missing, blank or negative | The program does not start, and names the setting |

That a visitor cannot invent an address is tested in [#64](issue-64-http-filter-chain.md), rows P5.3 to P5.5.

## Tried by hand, 2026-12-19

- Four protections were weakened one at a time, and a test failed each time: the limit placed last, IPv6 addresses counted alone, our own servers counted, and no largest size.
- The packaged program with 600 a minute: of 1,000 fast requests by one visitor, 603 passed (three had come back meanwhile) and 397 were refused, with one log line. All 1,000 from our own server passed.
- 60,000 made-up addresses: memory in use grew by about 15 MB.
