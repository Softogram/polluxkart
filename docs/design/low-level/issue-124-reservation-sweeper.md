# E10-06 Reservation expiry: the sweeper for reservations that never got an order

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/`.**
Ticket: #124 (E10-06), part of epic #20.
Test plan: [../test/issue-124-reservation-sweeper.md](../test/issue-124-reservation-sweeper.md)

## Words used below

- **Reservation:** units that the shop holds for one order, built in #123. It is `ACTIVE`, `COMMITTED`, `RELEASED` or `CONSUMED`.
- **Hold time:** how long an active reservation waits for its order to be paid or confirmed. It ends at `held_until`.
- **Grace period:** extra waiting time after a hold ends, before the sweeper gives the units back.
- **Sweeper:** a job that gives back the units of active reservations whose hold and grace period are over.
- **Job:** something the program does again and again by itself, built in #67. `JobRunner` starts it, makes sure that only one server runs it at a time with a lock in the database (ShedLock), and writes one log line for each run.
- **Heartbeat:** the log line `job_succeeded` that each good run writes. An alarm that misses it notices a job that stopped.
- **Event:** a message that one service publishes, so that others can act on it later, without a call between them.

## Why

Placing an order crosses services (`docs/design/high-level/service-boundaries.md`, "Placing an order across services").
Order first asks inventory to hold the units, which inventory saves at once, and only then saves the order.
When the program dies between the two, the units stay held for an order that does not exist.
Nobody would ever give them back, and the shop would show the phone as sold out for good.
This is what happened in the first version, whose reservations never ended (`docs/legacy/audit-2026-09.md`, section 3.2).

The order service's own expiry job (E13-05) looks after orders that exist: it asks the payment service whether the shopper paid, and only then confirms the order or cancels it and releases its stock.
The sweeper is the last safety net under it, for reservations that order cannot see.
It never reads order data (Rule 7 of `service-boundaries.md`): it only knows that a reservation is still active long after its hold ended.

## The change

### The job

`ReservationExpiry` in `inventory/internal` is a `Job` (#67), called `reservation_expiry`.

| | Value | Why |
|---|---|---|
| Name | `reservation_expiry` | The name that `Job` and the observability skill already use for it. Alarms look for it, so it never changes |
| Every | 1 minute | A cheap look at an index; stock that nobody holds any more is free again within a minute of its grace period |
| At most | 5 minutes | After this long a run counts as dead, and another server may begin one. A real run takes far less |
| Grace period | 15 minutes | See below |

Each run:

1. Takes the time once: `before` is the shop's clock minus 15 minutes.
2. Looks for up to 100 reservations that are `ACTIVE` and held until before `before`, the oldest first.
3. Releases each one in a transaction of its own, as described below.
4. Looks again, until a look finds fewer than 100.
   When none of a full look could be given back, because others moved them all in between, it stops and leaves the rest to the next run, so that a run can never go round for ever.
5. Logs one `WARN` line `reservations_expired` with the count, when it released any, and says how many it released.

`JobRunner` then writes `job_succeeded` with the same count, which is the heartbeat.
A failure stops the run, and `JobRunner` writes `job_failed`; the next run finds what is still to do.

### Releasing one reservation

`Reservations.expire(id, before)` does it, next to `release` of #123, and the same way:

1. Takes the lock of the reservation's row (`SELECT ... FOR UPDATE`), so that a commit, a release or a second sweeper waits for it.
2. Looks again under the lock: still `ACTIVE`, and still held until before `before`. When it is not, because a commit or a release came first, it changes nothing and says so.
3. Moves it to `RELEASED`, and writes one `RELEASE` movement for each line, in lock order, with its order.
4. Publishes `ReservationExpired` in the same transaction.

The look in step 2 is the whole guard against releasing twice.
Two copies of the job, an order that commits at the same moment, or a run that overlaps the one before it after `atMost`, all meet at the lock of the row.
The first decides, and every later one finds the reservation moved and leaves it alone.
ShedLock only saves the work of a second copy; it is not what keeps a unit from being given back twice.

### The event

```java
ReservationExpired(ReservationId reservation, OrderId order, Instant heldUntil)
```

A record in `com.polluxkart.inventory.api` (Rule 2), published only by the sweeper, never by a release that order asked for.
Nobody listens yet.
The order service will (E13-05): an order still waiting for payment whose reservation expired has lost its stock, and a late payment for it takes the "late capture" path of `order-lifecycle.md`.

### The index

A new migration adds `stock_reservations_active_until`, an index on `held_until` of the active reservations only.
Each run looks only at those, and they are few, because a reservation leaves `ACTIVE` within its hold.

### Why 15 minutes of grace

The order service's expiry job must always act before the sweeper.
It runs after the hold ends, asks the payment service, which asks Razorpay, and may have to try again when Razorpay is slow or down for a moment.
Fifteen minutes leaves room for several of its runs and a short outage of Razorpay.
When Razorpay is down for longer, the sweeper releases the stock of an order that may have been paid, and that payment takes the "late capture" path: order reserves again, or refunds when the stock is gone.

Units of a crashed order stay held for at most 30 minutes of hold, 15 of grace, and 1 until the next run: 46 minutes.

### Constants, not settings

The grace period and the schedule are constants in the code, as every other job's schedule is.
Two copies of the program with different settings would disagree about when a reservation has expired, and a setting that nobody changes is one more thing that can be wrong.
Changing them is a pull request.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| An active reservation, past its hold and grace | Released, held units back, one `RELEASE` movement for each line, one `ReservationExpired` |
| An active reservation within its grace period | Left alone |
| A committed, released or consumed reservation, however old | Left alone: the sweeper looks only at `ACTIVE` ones |
| Two servers run the job at the same moment | ShedLock lets one run. Should both run, each reservation is released once, by the first to lock it |
| Order commits a reservation while the sweeper releases it | The first to lock the row wins. A commit after the release answers `NOT_ALLOWED` with `RELEASED` |
| Order releases it at the same moment | One `RELEASE` movement for each line; both see it released |
| More than 100 have expired | One run releases them all, 100 at a time |
| The database fails in the middle | The reservation being released is undone, those before it stay released, and the run fails. The next run carries on |
| The program dies between reserving and saving the order | The reservation stays active, and the first run after its hold and grace releases it |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Reservation expiry". The owner can change them.

1. **How long is the grace period?** 15 minutes. Also possible: 5 minutes, which frees stuck stock sooner but releases a paid order's stock more often when Razorpay is slow; or an hour, which blocks crashed stock for longer.
2. **How often does the sweeper run?** Every minute. Also possible: every 5 minutes, which saves very little, because a run that finds nothing reads one small index.
3. **Should the owner be alerted whenever the sweeper releases stock?** No, a log line is enough for now: `reservations_expired` at `WARN`, with the count. Each release fixes itself, and an alert for something already fixed teaches people to ignore alerts. The heartbeat alarm, which catches a sweeper that stopped, comes with the alarms (E18-03). Also possible: an alarm on `reservations_expired`, added in E18-03 with one line of Terraform.

Two more, from building it:

4. **Constants, not settings,** so that two copies of the program never disagree.
5. **The job is called `reservation_expiry`,** the name that the code and the skills already gave it.

## What later tickets must do

- **E13-05 (order's payment expiry):** run before the sweeper, within the 15 minutes of grace. Listen to `ReservationExpired`, and treat an order whose reservation expired as one without stock.
- **E18-03 (alarms):** a heartbeat alarm for `reservation_expiry`: no `job_succeeded` in 3 minutes.
