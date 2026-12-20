# Test plan: E03-13 Scheduled jobs

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #67 (E03-13).
Design: [../low-level/issue-67-scheduled-jobs.md](../low-level/issue-67-scheduled-jobs.md)

## How these run

- `./mvnw -B verify` in `api/`, with Docker running.
- `JobRunnerTest` runs made-up jobs against a real database. A second runner on the same database stands for a second server.
- `JobScheduleTest` starts the whole program and lets it run three quick jobs by itself.
- In every other test no job runs by itself, because it would change rows under the test.

## Flow 1: one run

| Id | Case | Expected |
|---|---|---|
| J1.1 | It works | One line with the count and the duration, and the job's own lines carry its name |
| J1.2 | It fails | One ERROR line with the cause, nothing is thrown, and the next run works |
| J1.3 | The database is down | The job does not run, and one line says why |

## Flow 2: several servers

| Id | Case | Expected |
|---|---|---|
| J2.1 | Two servers start one job at the same moment, 20 times | It runs 20 times, and never twice at once |
| J2.2 | Two different jobs | Do not wait for each other |
| J2.3 | A dead server's row whose time is up, and one whose time is not | The job runs, and does not run |

## Flow 3: the program itself

| Id | Case | Expected |
|---|---|---|
| J3.1 | A job that always fails, and one slower than its interval | Both go on, and the slow one never overtakes itself |
| J3.2 | The program stops during a run | The run finishes, and no lock stays behind |
| J3.3 | Two jobs with one name, a name in another form, no interval | Does not start |

## Flow 4: rules of the build

| Id | Case | Expected |
|---|---|---|
| J4.1 | A method with `@Scheduled` | Refused |
| J4.2 | `LocalDate.now(zone)` and `System.currentTimeMillis()` | Refused. The same with the clock passes |

## Tried by hand, 2026-12-19

Three protections were weakened one at a time, and tests failed each time: no lock, a failure thrown on, and a stop that does not wait.
The packaged program has no job yet, so there was nothing more to see there.
