# Test plan: E03-05 Validated configuration that fails at boot

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-19). Every row passed.**
Ticket: #59 (E03-05).
Design: [../low-level/issue-59-validated-configuration.md](../low-level/issue-59-validated-configuration.md)

## How these run

- `./mvnw -B verify` in `api/`. Since E03-06 (#60) the program needs a database to start, so Docker must be running.
- `SettingsTest` starts the real program with its settings handed over as environment variables, as on a server. Each test then spoils one.

## Flow 1: starting

| Id | Case | Expected |
|---|---|---|
| S1.1 | The values in `.env.example` | All accepted |
| S1.2 | Each of the shop's three settings missing, one at a time | Does not start, and names that setting |
| S1.3 | Each of the three set to spaces | Same |
| S1.4 | Both database settings missing | Names both, and points to `.env.example` |
| S1.7 | The migrate command without its password | Does not start, and names it |
| S1.5 | An address without `https://`, with `http://`, with a slash at the end, with a space in it | Does not start, and names the setting |
| S1.6 | A database address in the wrong form, and one with a password in it | Same |

## Flow 2: secrets stay secret

| Id | Case | Expected |
|---|---|---|
| P2.1 | Every wrong value in S1.5 and S1.6 | Appears nowhere in the output |
| P2.2 | A start that works and one that fails, with a known password set | The password appears nowhere in the output |
| P2.3 | A `Secret`, alone and inside a record | Prints `[secret]` |
| P2.4 | A `Secret` made from nothing, an empty text or spaces | Refused |

## Flow 3: nobody can forget a part

| Id | Case | Expected |
|---|---|---|
| F3.1 | `.env.example` compared with the settings in the code | The same list, in both directions |
| F3.2 | A settings record without `@Validated`, and one whose name does not start with `polluxkart.` | The build rule refuses both |
| F3.3 | The computer is set to Indian time | The program still runs in UTC |

## Flow 4: tried by hand, 2026-12-19

| Id | Case | Result |
|---|---|---|
| H4.1 | `SettingsFailureAnalyzer` switched off | 12 tests fail, and the made-up password shows in the output. So the class is needed |
| H4.2 | The packaged program with no settings | Stops with exit code 1 and names the missing settings |
| H4.3 | The packaged program with `.env.example` | Starts and answers |

## What is deliberately not covered, and why

- **A real database.** The settings are checked for their form only. E03-06 connects with them.
