# Test plan: E10-06 Reservation expiry: the sweeper for reservations that never got an order

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every case below passes, and planted mistakes showed that each test can fail.**
Ticket: #124 (E10-06).
Design: [../low-level/issue-124-reservation-sweeper.md](../low-level/issue-124-reservation-sweeper.md)

## Words used below

- **Reservation:** units that the shop holds for one order (#123).
- **Grace period:** 15 minutes after a hold ends, before the sweeper gives the units back.
- **Movable clock:** a clock that stands still until a test moves it, so that no test waits for time to pass.
- **Start gate:** a latch that holds every thread of a race until all are ready, and then lets them go at once.
- **Round:** one race with fresh reservations. A race runs several rounds, because one burst can pass by luck.

## Where the tests are

The sweeper has no page and no address, so there is nothing for `make ci-web` or `make ci-e2e`.
Every test runs inside the whole program, over a real PostgreSQL with the rights of the running shop.

- `api/app/src/test/java/com/polluxkart/inventory/internal/ReservationExpiryTest.java` builds `Reservations` and the job by hand with a movable clock, as `EmailOutboxTest` does, so that it moves time without a new Spring context. The clock of each test starts days after the one before it, and a first run gives back whatever earlier tests left active, so that no test counts another's reservations. T1.1 to T1.7, T1.9 to T1.11, and T2.
- `api/app/src/test/java/com/polluxkart/ReservationExpiryJobTest.java` takes the shop's own job, with the shop's own clock, and runs it through `JobRunner` as the schedule does. Its reservation is written straight into the database with a hold that ended 90 minutes ago. T1.8, T3.1 and T3.3.

## Which reservations (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | An active reservation of two versions, the clock moved past its hold and grace | Released: run counts 1, status `RELEASED`, held units back, one `RELEASE` movement for each line with its order, one `ReservationExpired` with its id, order and hold. A commit after it answers `NOT_ALLOWED` with `RELEASED` |
| T1.2 | The clock exactly at the end of hold and grace; then one microsecond later | Left alone; then released |
| T1.3 | The clock past the hold but within the grace | Left alone |
| T1.4 | A committed, a released and a consumed reservation, the clock a day past their hold | All left alone, no movement, no event |
| T1.5 | A second run after the first | Counts 0, and adds no movement |
| T1.6 | 150 expired reservations | One run releases all 150 |
| T1.7 | A crash between reserving and saving the order: the last 3 units reserved, and nothing after it | Others are out of stock until the clock is past hold and grace; then a run gives the stock back, and the next order can reserve |
| T1.9 | `expire` itself, for a reservation whose hold has not ended, a committed one a day later, and an id that does not exist | Gives back none of them, and publishes nothing. This look under the lock is what a race against a commit reaches |
| T1.10 | A stand-in that finds a full page every time and can give back none of it, which only a later mistake could cause | The run ends, within 5 seconds, and counts 0 |
| T1.11 | The look that picks them, at the end of a hold, a microsecond later, and for one of two | Never the end itself, the one a microsecond past it, and the one that waited longest first |
| T1.8 | A run through `JobRunner` that gives some back; then one that finds nothing | One `WARN` line `reservations_expired` with the count and the job's name, then `job_succeeded` with the same count, and the id of the order or the reservation nowhere in the output. A run that finds nothing writes only `job_succeeded` with 0 |

## Races (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Two sweepers, both built without the lock of `JobRunner`, run at once over 20 expired reservations, 5 rounds | Each reservation released once: one `RELEASE` movement for each line, one event. The two counts add up to 20 |
| T2.2 | The sweeper and a commit of one expired reservation, at once, 10 rounds | Exactly one wins. Released: the commit answers `NOT_ALLOWED` with `RELEASED`, and one event. Committed: the sweeper counts 0, and no event. The numbers match the status every time |
| T2.3 | The sweeper and a release by order of one expired reservation, at once, 10 rounds | One `RELEASE` movement for each line; the release answers `DONE`; an event only when the sweeper was first |

## The job (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T3.1 | The jobs of the running shop | One is called `reservation_expiry`, runs every minute, and counts as dead after 5 minutes |
| T3.2 | `ReservationExpired` | Goes through JSON and back unchanged (`ServiceContractsTest`) |
| T3.3 | The new index | `stock_reservations_active_until` exists, on `held_until`, for active reservations only |

## What ran

On 2026-12-21 the 13 tests of `ReservationExpiryTest` and the 4 of `ReservationExpiryJobTest` passed, with the tests of reservations of #123, `ServiceContractsTest`, `ServiceBoundariesTest`, `MigrationsTest`, `JobRunnerTest` and `JobScheduleTest`.

## Seen failing

24 mistakes were planted in the code one after another, and the tests ran against each.
Among them: 14 and 16 minutes of grace and none at all, the end of a hold counted as past, committed reservations looked at too, the look under the lock without the time or without the status, a release that moves the status and keeps the units held, no event or one with the wrong time, one page only, a run that never stops, every setting of the job, and each part of its log line.

19 were noticed at once.
Four showed a gap that is now closed:

- **14 or 16 minutes of grace went unnoticed,** because the tests took the grace period from the job itself and moved with it. They now write out 45 minutes.
- **The end of a hold counted as past went unnoticed,** because the look under the lock still refused it. T1.11 now tests the look of the database at that very edge.
- **The newest first went unnoticed,** because a run gives them all back anyway. When a run is cut off, the stock stuck longest should come back first. T1.11 tests that too.

One was no mistake: a page of 10 in place of 100 changes how many looks a run takes, not what it gives back.

## What a failure looks like

- **The database fails in the middle of a run:** the reservation being released is undone, the run fails, `JobRunner` writes `job_failed` (#67), and the next run carries on.
- **The job stops running:** the heartbeat alarm of E18-03 notices the missing `job_succeeded`.

## Not covered

- ShedLock itself, which keeps a second server from running the job at the same time: `JobRunnerTest` of #67.
- The order service's expiry job and its listener for `ReservationExpired`: E13-05.
- Alarms: E18-03.
