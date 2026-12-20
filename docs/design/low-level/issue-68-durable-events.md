# E03-14 Durable events between services

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app`. Waiting for review.**
Ticket: #68 (E03-14), part of epic #13.
Test plan: [../test/issue-68-durable-events.md](../test/issue-68-durable-events.md)
Depends on: #60 (E03-06) and #67 (E03-13).

## Words used below

- **Event:** a note that something happened, such as "order 12 was confirmed".
- **Listener:** the code that does the work that follows, such as sending the email.
- **Durable:** it survives a restart, because it is in the database.
- **Spring Modulith:** the library that stores events and calls the listeners.

## What was already decided

- Services are independent, and run together at launch (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Side effects travel as events ([service-boundaries.md](../high-level/service-boundaries.md), Rule 5, and Rule 7 for who may listen to whom).

## The change

Spring Modulith writes one row for each event and listener into `platform.event_publication`, in the transaction that makes the change.
After that transaction is saved, the listener runs on another thread. The row is marked as finished only if it succeeds.

The library leaves four things to the program:

| Part | What it does |
|---|---|
| `EventRetry`, every minute | Tries failed events again, finds those of a server that died, and gives up in the end |
| `EventCleanup`, every day | Deletes events that were finished 30 days ago |
| `EventConfiguration` | Logs a failed listener as a warning. Spring would log an error each time, although it is tried again |
| `ListenerShutdown` | Lets running listeners finish when the program stops |

### The pauses

| Try | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 |
|---|---|---|---|---|---|---|---|---|
| Minutes after the one before | at once | 1 | 2 | 4 | 8 | 16 | 32 | 64 |

At most 50 events are tried again each minute, because listeners share the database connections with the shoppers.

### Stopping

Spring closes the database before it waits for listeners.
A test showed the result: the listener finished its work, could not save it, and the event had to wait for a later try.
`ListenerShutdown` therefore waits for them first, for up to 20 seconds, after the web server has answered its last requests.
It counts a listener from the moment it has work, also when its thread has not started yet. Spring itself forgets those, and a command that stops right after its change would lose them until a later try (found in #98).

### Lasting ids

A stored event finds its listener by an id. Left out, the id is made from the names of the class and the method, and renaming either would leave waiting events with nobody to go to.
So the build asks every listener for an id of its own.
It also refuses the other ways to listen or to run in the background, because a restart would lose their work.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The change is undone | There is no event |
| The server dies during a listener | Another server, or the same one after its start, tries again after 5 minutes |
| A listener needs more than 5 minutes | It may run a second time beside the first. Twice must have one effect anyway |
| The event's class is gone after a release | The library passes over it with a warning, for ever. `EventRetry` gives it up after a day and reports it |
| The stored text no longer fits the class | That run of the job fails, the next one goes on with the others, and the event is given up after eight tries |
| The listener is gone | Given up after eight tries |
| Many events of one broken listener wait | The others still get their turn |

## What is deliberately not covered

- Real events. Each comes with the ticket that needs it.
- A button in admin for an event that was given up. `api/README.md` has the statement for the database.
- The alarm for `event_given_up` (E18-03).

## Questions on the ticket, and how they were settled

All three are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "What happens to an event between services". The owner can change them.

1. **Is there a message broker at launch?** No.
2. **How long is a finished event kept?** 30 days.
3. **What if a listener keeps failing?** Eight tries in about two hours, and then a person is told.
