# E03-13 Scheduled jobs with locking and job run logging

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-19), in `api/app` and `api/shared-kernel`. Waiting for review.**
Ticket: #67 (E03-13), part of epic #13.
Test plan: [../test/issue-67-scheduled-jobs.md](../test/issue-67-scheduled-jobs.md)
Depends on: #60 (E03-06) and #62 (E03-08).

## Words used below

- **Job:** something the program does again and again by itself, such as giving back stock that nobody paid for.
- **Lock:** a mark that says "somebody is doing this now". Whoever finds it goes away.
- **ShedLock:** a library that keeps such marks in a database table, so that several servers see them.

## What was already decided

- All services run together in one program at launch and may be split later (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).

## The change

### A service provides a `Job`, and the program does the rest

`Job` in `shared-kernel` has four parts: a name, how often, how long at most, and what to do. A service provides one as a bean.

The plan asked three things of every job: an annotation for the schedule, one for the lock, and a call to a common wrapper.
Each can be forgotten, and the mistake shows only when a second server starts.
So `JobSchedule` in `app` starts every `Job` it finds, and `JobRunner` takes the lock and writes the log line. The build refuses Spring's own `@Scheduled`.

### What a run leaves behind

One line: `job_succeeded` with how many things were done and how long it took, or `job_failed` at ERROR with the cause.
Everything the job itself writes carries its name in the field `job`.

### The lock

A row in `platform.shedlock` says which job runs, and until when at the latest.

- The time comes from the database, because two servers never agree on it exactly.
- A server that dies leaves its row behind. After `atMost` it no longer counts.
- When the program stops, it lets a running job finish, for up to 20 seconds. Otherwise the job would stay locked after every release.

### When runs start

Every job runs once at the start, then at its interval.
With a first run only after the interval, a daily job would never run in a week with daily releases.

### Time

The build refuses code that asks the computer for the time, such as `Instant.now()`. It must ask the `Clock` bean, which a test can move.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A job takes longer than its interval | The runs that would overlap are left out |
| A job takes longer than `atMost` | A second run may start beside it. So `atMost` is much longer than any real run, and doing a thing twice must do no harm |
| The database is down | The job does not run, and leaves one `job_failed` each time |
| Another server has the lock | Nothing is done, and nothing is written |
| Two jobs with one name, or a name in another form | The program does not start |

## What is deliberately not covered

- Jobs at a certain hour, such as every night at three. None is planned. The first one adds it, and decides about the time zone.
- Alarms (E18-03).

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-19), recorded in [decisions.md](../../platform/decisions.md), "Jobs that the program runs by itself". The owner can change them.

1. **Where is the history of runs kept?** In the logs only.
2. **Does a failed run repeat sooner?** No, the next one does what is left.
