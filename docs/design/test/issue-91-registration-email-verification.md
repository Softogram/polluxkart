# Test plan: E07-01 How somebody gets an account

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #91 (E07-01).
Design: [../low-level/issue-91-registration-email-verification.md](../low-level/issue-91-registration-email-verification.md)

## How these run

T1 and T2 run with `make ci-api`: T1 through real HTTP over a real PostgreSQL, with a clock that the test moves. T3 runs with `make ci-web`, and T4 with `make ci-e2e`.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Fill in the form, open the link, enter the password | One account, one `UserRegistered`, and no registration is left |
| T1.2 | Read the database while it waits | Neither the password nor the link can be found |
| T1.3 | Register an address that has an account | The same answer after the same slow work, nothing is written, and the other email is sent |
| T1.4 | The same address in other capitals | The same account |
| T1.5 | Use the link twice, after 24 hours, or with one letter changed | `link_expired`, and nothing changes |
| T1.6 | The right link with another password | `wrong_password`, and no account |
| T1.7 | A stranger registers the same address, before or after | The owner's link and password work, and the stranger's password does not |
| T1.8 | Two links of one address at the same moment | One account |
| T1.9 | A fourth email to one address within an hour, with and without an account | 429 with `Retry-After`, the same in both cases |
| T1.10 | A 21st address from one connection within an hour | 429 |
| T1.11 | An 11th password for one link within 15 minutes | 429 |
| T1.12 | Missing and malformed addresses, passwords of 7 and 129 characters | Refused, with the field and the reason. No email |
| T1.13 | A password of 128 characters | Works |
| T1.14 | Either request without proof that it comes from our pages | `csrf_invalid` |
| T1.15 | A day later | The cleanup has deleted who never opened the link |
| T1.16 | A 101st link from one connection within 15 minutes | 429 |
| T1.17 | After every one of these | Neither address, password nor link is in any log line |
| T2.1 | Two long passwords that differ in the last letter | They are different |
| T2.2 | A Hindi letter written in two ways by two keyboards | The same password |
| T2.3 | Common passwords in any capitals, and the address itself | Refused |
| T2.4 | Many checks at once | Four at a time |
| T3.1 | A form with mistakes | Nothing is sent. Each field says what is wrong, and the first one has the focus |
| T3.2 | Mistakes that only the API finds | They appear at the same fields |
| T3.3 | A second press while the first is on its way | Nothing more is sent |
| T3.4 | Register, send again, use another address | As designed, and the new heading is read out |
| T3.5 | A refusal with a waiting time | The page says how many minutes |
| T3.6 | The shortest password on the website and in the API | The same number |
| T3.7 | Open `/verify-email` without a secret | It says that the address is not complete, and asks for no password |
| T3.8 | Send a form before our script runs | The password is not in the address |
| T3.9 | Both pages | A title, a description, and nothing for search engines |
| T4.1 | Phone, iPhone and laptop: register, read the email in the fake inbox, open its link, enter the password | The account is ready. axe finds nothing on the way |
| T4.2 | Register the same address again in the browser | The same page, and the other email arrives |
| T4.3 | A mistake in the form, with the keyboard alone | The focus is on the field, and the reason is there |
| T4.4 | The local shop over HTTPS | It opens, and does not make browsers use HTTPS for other programs on `localhost` |

## Seen failing

Seventeen mistakes were put into the code, one at a time, and each makes at least one test fail. Among them:

- addresses are compared with capitals;
- the link works without the password, or for ever;
- the link can be read in the database;
- one of the limits is missing;
- an address that has an account answers faster;
- the website reads the secret from the part of the address that servers see;
- a form that is sent before our script runs writes the password into the address.

Two of them went unnoticed at first, the limit for links from one connection and the faster answer. T1.3 and T1.16 cover them now.

The browser test failed by itself on the iPhone at first, because Safari kept none of our cookies without HTTPS. That is how the second address of `make up` came about.

## Not covered

- A real email in a real inbox. That comes with E06-07 and E18-08.
- Whether a person could measure the difference between the two answers of `/register`. Both do the same slow work first, and a test that measures time would fail now and then without a reason.
