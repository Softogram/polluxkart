# Test plan: E08-01 How the shop sends emails

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #101 (E08-01).
Design: [../low-level/issue-101-email-outbox.md](../low-level/issue-101-email-outbox.md)

## How these run

T1 to T4 run with `make ci-api`: T1 over a real PostgreSQL with a clock that the test moves, T2 against a stand-in that answers like Amazon, and T3 against a real Mailpit in a container. T5 runs with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Ask for an email, then let the job run | It is written down first and sent by the job. The address and the text are then gone |
| T1.2 | Ask twice with one key, also after it was sent | One email |
| T1.3 | Ask while a transaction is open | Refused |
| T1.4 | Read the row of an email that waits | Neither the address nor the link can be found |
| T1.5 | Start again between writing and sending | It is sent |
| T1.6 | SES is down for three days | 30 tries, after 1, 2, 4 up to 60 minutes. Then `FAILED` and one error in the log |
| T1.7 | Run the statement of the runbook on it | It is sent |
| T1.8 | An address that cannot exist | One try, and the next email goes out in the same run |
| T1.9 | SES is down and three emails wait | One try in each run |
| T1.10 | The server dies after sending | It is sent a second time, a minute later, and never a third time |
| T1.11 | Two servers at once, ten rounds of ten emails | Each email once, and both servers sent some |
| T1.12 | Look at the database while an email is being sent | No transaction is open and the row is not locked |
| T1.13 | Another key than the one the email was written with | It waits, and is sent when the key is back |
| T1.14 | Emails that wait for 15 and for 20 minutes | A warning with their number only for the second |
| T1.15 | Records of 30 days and one second | Deleted, but never an email that waits |
| T1.16 | After every one of these | Neither the address nor the link is in any log line |
| T2.1 | An email with a rupee sign | Amazon gets the address, both texts and the sender, signed for Mumbai |
| T2.2 | Eight refusals that Amazon describes | One try each, and the reason names only the kind |
| T2.3 | No answer, or nobody there | Stops after the time limit |
| T3.1 | The same email by SMTP | It looks the same in the inbox, also in Hindi |
| T4.1 | The text of each template | As written here, with the time in India |
| T4.2 | A name with a script, a line break with `Bcc:`, and code for the template tool | Shown as text |
| T4.3 | Every template file | Has a subject, a heading and a language, and no way to put in a value as code |
| T4.4 | A setting that is missing or wrong | The program does not start, names it and does not print the value |
| T5.1 | The whole shop in containers | The API reaches the fake inbox, and its page opens |

## Seen failing

Six mistakes were put into the code, one at a time, and each made at least one test fail:

- no lock between two servers;
- the text is kept after sending;
- the dedupe key is not used;
- the address is in a log line;
- the run goes on although the mail service is down;
- the email is marked as sent before it is sent.

## Not covered

- A real email through SES. The account gets its domain in E06-07, and a nightly test on staging comes with E18-08.
