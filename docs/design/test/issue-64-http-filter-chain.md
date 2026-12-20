# Test plan: E03-10 HTTP filter chain

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #64 (E03-10).
Design: [../low-level/issue-64-http-filter-chain.md](../low-level/issue-64-http-filter-chain.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `RequestRulesTest` starts the whole program and sends real HTTP requests, as a browser or an attacker would.
- `TestRoutes` opens made-up addresses under `/api/v1/test/` for other tests. This ticket's tests use the real rules.

## Flow 1: every answer

| Id | Case | Expected |
|---|---|---|
| A1.1 | An answer of 200, 400, 401, 403, 404 and 413 | All carry the same headers once each, and the request id. None names the server or its version |
| A1.2 | The proxy says that the visitor came by HTTPS | The HTTPS-only header is there. Otherwise it is not |
| A1.3 | An endpoint sets its own time to keep the answer | Only that one counts |

## Flow 2: changes

| Id | Case | Expected |
|---|---|---|
| C2.1 | `GET /api/v1/csrf` | A cookie with the right name and settings |
| C2.2 | POST, PUT, PATCH and DELETE with the value in both places | Passes this check, and the next one asks who is calling |
| C2.3 | The same with nothing, only the cookie, only the header, or two different values | 403 `csrf_invalid` |
| C2.4 | A webhook without a token, and three addresses that look like one | The webhook passes, the others do not |

## Flow 3: closed unless named

| Id | Case | Expected |
|---|---|---|
| D3.1 | Every address the program has, called by a stranger | 401, except the three on the list. At least one admin address is among them |
| D3.2 | An address that does not exist, and one outside `/api` | 401 |
| D3.3 | A controller refuses by itself | 401 as well |

## Flow 4: size

| Id | Case | Expected |
|---|---|---|
| S4.1 | Exactly 128 KB, with and without an announced length | Arrives whole |
| S4.2 | One byte more, both ways | 413, and the controller never ran |
| S4.3 | The caller leaves in the middle, both ways | One line at INFO |

## Flow 5: other websites and proxies

| Id | Case | Expected |
|---|---|---|
| P5.1 | A request, and a permission question, from another website | No permission in the answer |
| P5.2 | Code that gives another website permission | The build refuses it |
| P5.3 | The proxy passes on a visitor's address | That address counts |
| P5.4 | The visitor put a made-up address in front | It is ignored |
| P5.5 | Eight addresses, some just outside the trusted ranges | Only our own are trusted |
| P5.6 | The log of a start | Never mentions a password |

## Tried by hand, 2026-12-19

- Three protections were weakened one at a time, and tests failed each time: rules only for `/api`, headers after the size check, and webhooks not exempt.
- Chrome 159 on `http://localhost` keeps the cookie and lets our page read it. A page made from an API answer could not send a request, because our policy forbids it.
