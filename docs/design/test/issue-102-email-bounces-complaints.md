# Test plan: E08-02 What happens after an email bounces

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #102 (E08-02).
Design: [../low-level/issue-102-email-bounces-complaints.md](../low-level/issue-102-email-bounces-complaints.md)

## How these run

All run with `make ci-api`. T1 uses a real PostgreSQL and a queue in memory, T2 a stand-in that answers like Amazon, and T3 the program as somebody starts it on the server.

| Id | Case | Expected |
|---|---|---|
| T1.1 | An email bounces for good, then a second one to the same address | The second is not sent. It is `SUPPRESSED`, and its address and text are erased |
| T1.2 | The same, when the second email was waiting already | Not sent |
| T1.3 | An email to somebody else | Sent |
| T1.4 | The report has other capital letters than the account | Not sent |
| T1.5 | The mailbox was full | The next email is sent, and the log has one line |
| T1.6 | A complaint without a reason, with the reason `abuse`, and one of the kind `not-spam` | The first two stop our emails, the last does not |
| T1.7 | The same report ten more times, a day later | Nothing changes |
| T1.8 | Seven texts that are no report, each followed by a good one | The good one counts. The other stays in the queue, with an error in the log |
| T1.9 | Amazon's test of the queue | Taken out, without an error |
| T1.10 | Look at the database when a report leaves the queue | The address is there already |
| T1.11 | 250 reports | 200 in the first run, the others in the next |
| T1.12 | Allow an address again, twice | The next email is sent. The second time changes nothing |
| T1.13 | After every one of these | No address is in any log line |
| T2.1 | Read the queue, also an empty one | Asks the queue of the setting, signed for Mumbai, for ten reports |
| T2.2 | Take a report out | Names the receipt of that report |
| T2.3 | Amazon refuses | An error after one try |
| T3.1 | `allow-email`, twice, with another address on the list | "Done", then "Nothing has changed". The other address stays |
| T3.2 | The setting without a queue, or with half of one | The program does not start and names the setting |

## Seen failing

Twenty-four mistakes were put into the code, one at a time, and the tests noticed every one. Among them:

- a full mailbox stops all emails, or a mailbox that is gone gets more of them;
- a report leaves the queue although nobody could read it, or never leaves it;
- the list of addresses is not asked before sending;
- the text of an email that was not sent stays in the database;
- the log repeats the report, with the address in it;
- `allow-email` takes every address off the list;
- the program starts without the name of the queue.

One of them, a run that never ends, was noticed only because the tests did not finish in time.

## Not covered

- Real reports. Amazon's two test addresses can be used once the mail service is set up (E06-07), and then in a nightly test (E18-08).
- The topic and the queue themselves. They come with the servers (#84, #85).
