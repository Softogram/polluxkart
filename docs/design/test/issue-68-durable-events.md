# Test plan: E03-14 Durable events

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #68 (E03-14).
Design: [../low-level/issue-68-durable-events.md](../low-level/issue-68-durable-events.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `DurableEventsTest` starts the program with a made-up shop that gives points for every order. Its clock is moved by the test.
- `EventsAcrossRestartsTest` starts and stops the whole program, and lets it deliver events by itself.

## Flow 1: from the change to the listener

| Id | Case | Expected |
|---|---|---|
| V1.1 | The change is saved | The event is stored with it, delivered after it, and equal to what was published |
| V1.2 | The change is undone | No event, and the listener hears nothing |
| V1.3 | The same event twice | One effect |

## Flow 2: when it goes wrong

| Id | Case | Expected |
|---|---|---|
| V2.1 | The listener fails three times | What it did is undone. Tried again after 1, 2 and 4 minutes, and not a second sooner. Warnings with the shopper's request id, and no error |
| V2.2 | It fails eight times | Given up with one ERROR line. The statement in `api/README.md` brings it back |
| V2.3 | A server died before, during, or during a repeated delivery | Delivered after 5 minutes, and not after 4 |
| V2.4 | The event's class is gone, its text does not fit, or its listener is gone | Others are delivered, and each of the three is reported once |
| V2.5 | 150 events wait for their turn | Another event is not held up |

## Flow 3: stop, start and clean-up

| Id | Case | Expected |
|---|---|---|
| V3.1 | The listener failed before a stop | Delivered after the next start |
| V3.2 | The program stops while a listener runs | It finishes, and its work is saved |
| V3.3 | Events of 29 and 31 days | Only the finished one of 31 days is deleted. One that was given up, or still waits, stays |

## Flow 4: rules of the build

| Id | Case | Expected |
|---|---|---|
| V4.1 | `@EventListener`, `@TransactionalEventListener`, `@Async` | Refused |
| V4.2 | A listener without an id, and one with an id that is taken | Refused |

## Tried by hand, 2026-12-19

- Five protections were weakened one at a time, and a test failed each time: the search for a dead server's events, the number of events looked at, giving up on unreadable ones, the growing pause, and the order of a stop.
- The packaged program ran for over a minute against an empty PostgreSQL 18 with one finished event of 40 days and one unreadable event of two days. It deleted the first, reported the second once, and wrote one line a minute after that.
