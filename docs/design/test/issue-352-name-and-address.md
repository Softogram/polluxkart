# Test plan: E02-09 The shop's name and web address in one setting each

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-23), every row passed in the full check of #352.**
Ticket: #352 (E02-09).
Design: [../low-level/issue-352-name-and-address.md](../low-level/issue-352-name-and-address.md)

## Words used below

- **The setting:** `shop.json`, with the shop's name and its web address.
- **Unit test:** a test of one piece of logic, with no database and no network.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.
- **Trial with another name:** the setting is changed, everything is built and tested, and the setting is changed back.

Tests compare with the setting and not with a written name, so they still hold after the owner has chosen.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| The tool | `tools/shop/test_shop.py` | `python3 -m unittest discover -s tools/shop` |
| Website | `web/tests/another-name.test.tsx`, `web/tests/addresses.test.ts`, `Logo.test.tsx`, and every test that reads the name on a page | `pnpm test` in `web/` |
| Emails | `EmailTemplatesTest`, `SesEmailSenderTest`, `FakeInboxTest` | `./mvnw -B test` in `api/` |
| The rest of the API | `ApiErrorsTest`, `RequestRulesTest`, `DataExportTest`, `OrderNumberTest`, `OrderRulesTest`, `SharedKernelStaysSmallTest` | `./mvnw -B test` in `api/` |
| Whole shop | `infra/compose/test_stack.py` and `web/e2e/` | `make ci-e2e` |

`make ci` runs them all.

## The tool

| Id | Case | Expected |
|---|---|---|
| S1 | `write` with a new name | Both copies hold it, and a second `write` changes nothing |
| S2 | The setting changed without `make shop`; a copy changed by hand; a copy deleted | `check` names each copy and says "Run make shop" |
| S3 | Names of one word, two words, with `&`, in capitals only, in small letters only, with digits | The two parts of the logo, which together are the name, and two capital letters for order numbers |
| S4 | A name with a quote, `<`, a line break, a space at an end, a letter with an accent, 17 characters, or no name | Refused, with what a name may look like |
| S5 | An address without `https`, with a path or a `/` at its end, or with capitals | Refused |
| S6 | Today's name or address in a page, an email or a class | Refused, with file, line and what to take instead |
| S7 | "PolluxKart", "Pollux Kart", "Pollux" and "Kart" in two tags, `polluxkart.com`, while the setting holds another name | Refused |
| S8 | Names of code, tests, Markdown, other folders, a longer word that holds the name | Accepted |
| S9 | "a" before the name, with a name that begins with a vowel, and with another | Refused only for the vowel |
| S10 | A setting that is missing, broken or holds more than the two values | Refused, with a sentence and no stack trace |

## The website

| Id | Case | Expected |
|---|---|---|
| W1 | The setting holds "Voltbay & Co" and `https://voltbay.example` | The logo in its two colours, titles, description, preview, structured data and messages of failures hold the new name and no "Pollux" |
| W2 | `robots.ts` at the setting's address, at a staging address, at `polluxkart.com`, and without an address | Open only at the first |
| W3 | The preview picture | PNG, 1200 by 630, below 100 KB, in the two colours of the theme, and with the space between two words of the name |
| W4 | The logo against the first version's | The same drawing, with the setting's name in it |
| W5 | Every page built on the server | Titles, main address, sitemap and robots as in the setting |

## The API

| Id | Case | Expected |
|---|---|---|
| A1 | Every email with another name | The name in the heading, the last line and the subject, and no "Pollux" |
| A2 | Every email with a name of one colour | The name once, with no empty second part |
| A3 | An error answer | `type` begins with the setting's address |
| A4 | A shopper's copy of their data | The name in what it is about and in the part of Google |
| A5 | An order number | Begins with the letters of the setting |
| A6 | The database: a number with two other capital letters; with none, one, three, or small ones | Accepted; refused |
| A7 | The sender of an email, through Amazon's service and by SMTP | The setting's name before the address |

## The trial with another name

Done once by hand before the merge, and again by whoever fills in the owner's choice:

1. Put a name of two words and another address into `shop.json`, and run `make shop`.
2. Run `shop-name`, the tests of the website and the tests of the API. All pass with no other edit.
3. Search every page that the website builds, and every email in `api/notification/target/emails`, for "pollux". Only names of code are found.
4. Start the whole shop with it, open every page of a visitor, a shopper and an admin in a browser, place an order, and read its email. "pollux" stands nowhere, and the order's number begins with the new letters.
5. Change `shop.json` back.

**On 2026-12-23, with "Voltbay & Co" and `https://voltbay.example`:** all of it held.
The trial found one mistake in the shop, a space that the preview picture lost, and 14 tests that would have failed under another name. All are repaired.

## Planted mistakes

Each is made alone, and a test must fail: a page that writes the name; an email that writes it; a copy that is behind; `robots.ts` that lets every copy in; the error's `type` with the old address; the sender with the old name; order numbers with fixed letters; the database's rule put back; the logo without its second colour; the preview picture in another colour.
