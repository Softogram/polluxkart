# Test plan: E16-15 The review tests wait only for their own events

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-29). Every row passed; R1 failed as expected, on the code before this change.**
Ticket: #441 (E16-15).
There is no design of its own: the ticket holds the plan, because only tests change.

## Words used here

- **Event:** a message that one part of the backend sends to the others, such as "an admin published a review".
- **Listener:** the code that handles an event, such as `audit.write`, which writes the entry of the audit log.
- **Publication:** the row in `platform.event_publication` that says which listener still has to handle which event, and whether it did.
  It is unfinished while its status is `PUBLISHED`, `PROCESSING` or `RESUBMITTED`.

## Why

Every test class of the backend shares one database, and the classes run in an order that changes from one run on GitHub to the next.
`ReviewModerationTest` waited until no publication of `audit.write` was unfinished, in the whole table.
On a run of #408 a class before it had left one unfinished, so every such wait ran out after 20 seconds.

## How these run

L1 to L5 run in `ListenersTest`, against the shared database.
R1 and R2 run on the laptop with `-Dsurefire.runOrder=alphabetical`, after a throw-away class `AaaLeftoverTest` that leaves one publication of `audit.write` unfinished, as the class on GitHub did.
Everything runs again in the backend checks on GitHub.

| Id | Case | Expected |
|---|---|---|
| L1 | Unfinished publications about another id, and a finished one about the test's own | The wait ends at once and counts one |
| L2 | The test's own publication is finished half a second later | The wait ends after it, and counts one |
| L3 | The test's own publications have failed, or were given up (`ABANDONED`) | Both count as finished |
| L4 | The test's own publication is never finished | The wait runs out, and its message names the id, the listener, the status and the type of the event |
| L5 | A wait without an id | Refused |
| R1 | The old `ReviewModerationTest` after `AaaLeftoverTest` | Its three waits for `audit.write` run out, as on GitHub |
| R2 | `ListenersTest`, `ReviewModerationTest` and `ReviewsTest` after `AaaLeftoverTest` | Every test passes |

## Seen failing

R1 failed on the laptop exactly as on GitHub: `aDecisionThatDoesNotFitChangesNothing:273`, `aReviewOfOneStarIsPublishedAndCountedOnce:120` and `twoAdminsAtTheSameMomentTakeTurns:228`, each "not fulfilled within 20 seconds".
After the change, R2 passed: `ListenersTest` 5 of 5, `ReviewModerationTest` 8 of 8 in 12.7 seconds (72.5 before), `ReviewsTest` 14 of 14.

Four mistakes were planted in `Listeners`, one at a time, and `ListenersTest` noticed each:

| Mistake | Noticed by |
|---|---|
| The wait looks at every event of the listener, about anything | L1 |
| An event that was given up (`ABANDONED`) counts as unfinished | L3 |
| The message of a wait that runs out does not say what it waited for | L4 |
| A wait without an id is let through | L5 |

All four were noticed, and `ListenersTest` passes without a mistake.

## What is deliberately not covered

- Which class left the unfinished publication on GitHub: its database is gone when the run ends.
  If a wait runs out again, its message names the publication.
- The other tests that wait for every publication of a listener stand in #442.
