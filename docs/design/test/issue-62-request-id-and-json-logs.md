# Test plan: E03-08 Request id and structured JSON logging

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #62 (E03-08).
Design: [../low-level/issue-62-request-id-and-json-logs.md](../low-level/issue-62-request-id-and-json-logs.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `RequestIdTest` starts the whole program and sends real HTTP requests.
- `Logs` reads the program's output back as JSON. Later tickets use it for their own flows.

## Flow 1: the request id

| Id | Case | Expected |
|---|---|---|
| R1.1 | A request that works, an unknown address, a bug in a controller, a bug in a filter, a filter that refuses | The header, the error body and exactly one log line carry the same id |
| R1.2 | A caller sends a safe id | It is kept |
| R1.3 | A caller sends an empty, short or long one, or one with a space, a quote, an accent or a line break | It is replaced by a new one |
| R1.4 | A request ends, normally or with a failure | The thread no longer has the id |
| R1.5 | A request hands work to another thread | That line has the same id, and afterwards the thread has back what it had |

## Flow 2: every line is JSON

| Id | Case | Expected |
|---|---|---|
| J2.1 | The program starts and stops | Every line is one JSON object with a time, a level and a message |
| J2.2 | The program refuses to start | The same, and one ERROR line names the setting |
| J2.3 | Code that prints a line, or a stack trace | The build refuses it |

## Flow 3: personal data stays out

| Id | Case | Expected |
|---|---|---|
| P3.1 | An email and a phone number in the address of a refused request | Neither is logged. The line has the code, the method and the route |
| P3.2 | The shop writes an email that is already there, alone and in a batch | The error names the broken rule and not the email |
| P3.3 | A migration meets two rows with the same email | The same |
| P3.4 | The check itself: a planted email, also in capitals and encoded as in a web address, and an address with quotes | It finds each one, and accepts an ordinary line |

## Flow 4: answers that break off

| Id | Case | Expected |
|---|---|---|
| B4.1 | A failure after half of the answer was sent | One ERROR line, and nothing after the half answer |
| B4.2 | The shopper leaves while the answer is being sent | No ERROR and no WARN |

## Tried by hand, 2026-12-19

- The packaged program, run as `migrate`, as the shop, and without a password: all 51 lines were JSON.
- `LOGGING_STRUCTURED_FORMAT_CONSOLE=` gives plain text.
- Three protections were switched off one at a time, and a test failed each time: hiding row values in migrations, the id on the web server's error page, and the check for an answer already on its way.
- P3.2 failed before the setting for the shop's connections was added: the email was in the error.
