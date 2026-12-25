# Test plan: E15-01 The shop's tax settings

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-25), every row passed.**
Ticket: #154 (E15-01).
Design: [../low-level/issue-154-store-tax-settings.md](../low-level/issue-154-store-tax-settings.md)

## Words used below

- **GSTIN:** the 15 letters and digits under which the tax office knows a business. The last one is worked out from the others.
- **Unit test:** a test of one piece of logic, with no database, no network and no Spring.
- **Integration test:** a test that starts the whole API against a real PostgreSQL in Testcontainers (a throwaway database in Docker), and asks it over HTTP as a browser would.
- **Component test:** a test that draws one part of the website in a made-up browser (Vitest with Testing Library), with a stand-in for the API.
- **Browser test:** a test that drives real browsers (Playwright) against the whole shop in containers, at the size of a phone, of an iPhone and of a laptop.
- **axe:** a program that looks for what shuts out people with a disability.
- **Planted mistake:** a small wrong change made in the code on purpose, to see that a test notices it.

**Every shop, address and GSTIN in the tests is made up.** The right last character of each number was worked out by a separate program, not by the code under test.
The settings are one row that every test shares, so each test that changes them puts them back as a new shop has them, also when it fails.

## Where the tests are

| Kind | Where | Run by |
|---|---|---|
| Unit | `GstinTest`, `TaxSettingsTest`, `SignatureFileTest` in `api/invoice/`; `NewOrderTest`, `PricingTest` in `api/order/`; `IndianStateTest` in `api/shared-kernel/` | `./mvnw -B test -pl order -am` in `api/` |
| Integration | `invoice/TaxSettingsAdminTest`, `order/ShopStateAtCheckoutTest`, `order/CheckoutQuoteTest`, and the sweep of `WhoMayCallWhatTest`, all in `api/app/` | `./mvnw -B test -pl app -am` |
| Component | `web/src/app/admin/tax-settings/`, `web/src/lib/tax-settings.test.ts`, `jpeg.test.ts`, the history's `words.test.ts` | `pnpm test` in `web/` |
| Browser | `web/e2e/tax-settings.spec.ts` | `make ci-e2e` |

`make ci` runs them all.

## The acceptance criteria of the ticket

| Criterion | Rows |
|---|---|
| An admin with a code views and saves every field, read back from the database | I1, I2, I13 |
| 401 signed out, 403 for a shopper, on every route | I17, and the sweep |
| Invalid input is refused, and the answer names the field | I8 to I11, I16, W4 to W6 |
| Two admins with one version: the second gets a conflict | I6, I7, I15, W7 |
| Every change writes one audit entry with who, before and after | I2, I3, I5, I13, I14 |
| The rules for the prefix, the signature and the GSTIN | G1 to G5, T1 to T5, S1 to S7, I9, I11, I16, I18 |

## The number and the settings (`GstinTest`, `TaxSettingsTest`)

| Id | Case | Expected |
|---|---|---|
| G1 | The check character of made-up numbers of several states | The one that the separate program says |
| G2 | One number with each of the 36 last characters | Only one is right |
| G3 | Each of the first 14 signs replaced by each other one | Always noticed |
| G4 | Two digits that changed places, at the state and near the end | Noticed |
| G5 | The first two digits, and numbers of another form | Those of the state; other forms refused |
| T1 | A right number in its state | Taken |
| T2 | A mistyped number, and one of another state | `gstin_mistyped`, `gstin_of_another_state`, and the reason does not repeat the number |
| T3 | A right number in each of the five territories with UTGST | `state_charges_utgst` |
| T4 | A prefix of 1 to 3 capital letters or digits, and any other | Taken; refused |
| T5 | The error codes | Each begins with its field |

## The signature's file (`SignatureFileTest`)

| Id | Case | Expected |
|---|---|---|
| S1 | A signature is painted anew | The same size, and it looks the same |
| S2 | The same upload twice | The same file, byte for byte |
| S3 | A file with a comment and the place of a photo inside | Nothing of it is kept |
| S4 | A longer side of 200 and of 600; of 199 and of 601 | Taken; `signature_wrong_size` |
| S5 | A PNG, an empty file, a JPEG that ends too early | `signature_unreadable` |
| S6 | A JPEG with more than 20 passes | `signature_unreadable` |
| S7 | The largest picture, full of noise | Fits the limit of the database |

## Over HTTP (`TaxSettingsAdminTest`)

| Id | Case | Expected |
|---|---|---|
| I1 | A new shop | Only the state, Uttar Pradesh; not complete; 404 `signature_not_found`; `InvoiceApi` has no seller |
| I2 | An admin saves every field | 204; read back from the table, from the page and through `InvoiceApi`; one entry in the history |
| I3 | A new name, then a move to Karnataka | One entry each, with only what was different |
| I4 | Small letters, spaces, an empty second line | Put right |
| I5 | The same once more, also typed in another way | The same version, no entry |
| I6 | Two admins save at once with one version | One 204, one 409 `concurrent_update`; the row and the history are the winner's |
| I7 | An old version; no version | 409 and nothing changed; 400 |
| I8 | Each needed field missing, or only spaces | 400 `validation_failed` with the field and `required` |
| I9 | GSTIN, pincode and prefix of another form, nine cases | 400 with the field and `invalid_format` |
| I10 | Each text at its most, and one letter more | Taken; 400 with the field and `invalid_length` |
| I11 | A mistyped number, one of another state, two territories with UTGST | 400 with the code of the field; the answer does not repeat the number |
| I12 | A state that does not exist | 400 |
| I13 | An admin uploads the signature | Kept in the database, painted anew; the page gets the same bytes back with `no-store`; its hash in the history; the version of the fields unchanged; complete |
| I14 | Another signature, then the same again | One entry from the old hash to the new; no trace of the second |
| I15 | Two admins replace one signature at once | One 204, one 409 |
| I16 | A PNG, no picture, 601 and 199 pixels, another type, more than 128 KB | 400, 400, 400, 400, 415, 413; nothing changed |
| I17 | A stranger, a shopper and an admin without a code, on all four addresses | 401 `unauthenticated`, 403 `forbidden`, 403 `totp_required`; nothing changed |
| I18 | The database, as the running shop | Neither adds nor deletes a row; refuses by its rule's name what breaks each of 15 rules |

## The state in the checkout

| Id | Case | Expected |
|---|---|---|
| Q1 | One phone of ₹29,999 at 18%, to Uttar Pradesh and to Karnataka, before and after the shop moves to Karnataka (`ShopStateAtCheckoutTest`) | CGST and SGST of 228806 paise each inside the shop's state, IGST of 457612 to the other one; each time from the next quote on |
| Q2 | An order is placed, then the shop moves | The order keeps its taxes and the state that it was taxed with |
| Q3 | One quote, with 1 line or 10 (`CheckoutQuoteTest`) | One call to `InvoiceApi`, whatever the number of lines |
| Q4 | An order made of a quote (`NewOrderTest`) | The shop's state is the quote's |

## The pages (component tests)

| Id | Case | Expected |
|---|---|---|
| W1 | A new shop, and a complete one | What an invoice still needs, in words; the fields; "There is no signature yet." or the picture |
| W2 | A save | Everything that was typed with the page's version; "Saved."; the page is read again |
| W3 | Nothing typed | Every needed field marked, the first one gets the focus, nothing sent |
| W4 | A GSTIN of 14 or 16 signs or with a hyphen, a wrong pincode, a wrong prefix | Refused at the field before anything is sent |
| W5 | Each of the three codes about the fields | Its sentence at the right field |
| W6 | `validation_failed` | Each mistake at its field |
| W7 | 409 `concurrent_update`, on both forms | The sentence, and what was typed stays |
| W8 | The form's limits | Those of the API's description |
| W9 | A new signature | Made small, sent with its own version |
| W10 | No file, a file that is no picture, one too small or too large | Its sentence at the field |
| W11 | The settings do not come | "That did not work" with its reference |
| W12 | The history | The group "Invoices"; the state in words; a signature as "the picture ab12cd34"; a link to the page |
| W13 | The admin menu and the title | "Tax settings" |

## In real browsers (`tax-settings.spec.ts`)

One test, at the size of a phone, of an iPhone and of a laptop. axe finds nothing on any of its pages.

1. An admin opens "Tax settings" from the admin menu.
2. Types a GSTIN with one wrong letter: the sentence stands at the field, which has the focus.
3. Types a right one in small letters, and another legal name: "Saved.", and the field shows capitals.
4. Chooses a picture that is too small: the reason. Then a PNG of 1200 pixels: "Saved.", and the page shows it 600 pixels wide.
5. Loads the page again: everything that an invoice needs is there.
6. Finds both changes in the history of changes.
7. A browser that is not signed in asks for the signature: 401.

## What the user gets when something fails

| Fails | The person gets |
|---|---|
| The database, when an admin opens the page | "That did not work" with its reference (W11) |
| Somebody else saved first | 409 and its sentence; what was typed stays (W7) |
| The settings cannot be read during a checkout | No quote, and "That did not work" with "Try again", as when another part of the quote fails (#131) |

## The reachability check

I2 sends the change through every filter as an admin, then reads the row from the table, the page and `InvoiceApi`.
I13 does the same for the signature.

## Not covered, and why

- **The refusal to change the prefix in the middle of a year, and to ship while something is missing:** there are no invoices yet. #155 and #149 test them.
- **How the signature looks on paper:** #156.

## Seen failing

Each mistake was planted alone in a throw-away copy of the code, and the tests above ran.
The code without a mistake passed each time.
The build stops at the first part whose tests fail, so a mistake that a unit test notices may have more rows that would notice it.

**The API: 46 mistakes, all noticed.**

| Mistake | Noticed by |
|---|---|
| The check character: every sign counted once, the wrong ones twice, a count above 35 left whole | G1 to G3, T1 |
| The check character, the state of the number, or the territory not checked | T2, T2, T3 |
| The number written into the reason, which goes into the log | T2 |
| A prefix of four signs, or in small letters | T4 |
| Chandigarh missing from the five territories | `IndianStateTest` |
| No version compared for the details, or for the signature | I6 and I7; I15 |
| No lock on the row of the details, or of the signature | I6; I15 |
| A version that never grows, for each | I2, I6, I7; I13, I15 |
| A save that changes nothing, or the same signature, counted as a change | I5; I14 |
| No entry in the history; the second line or the state missing in it; before and after changed places | I2, I3, I5, I13 |
| The fingerprint of the upload in place of the kept file | I13 |
| The second line of the address not saved | I2, I5, I10 |
| Complete without a signature, or without the details | I2; I14 |
| Other services always told Uttar Pradesh | Q1, Q2 |
| The upload kept as it came | S3 |
| A signature of 199 or 601 pixels, a file that ends too early, any number of passes | S4, S4, S5, S6 |
| The settings at an address for shoppers | I1 and 19 more |
| Small letters or spaces not put right | I4, I5 |
| No most for the legal name, none needed, any pincode | I10, I8, I9 |
| The running shop may add and delete; the database takes half a seller, a territory with UTGST, a picture without its fingerprint | I18, each |
| A new shop in Delhi | Two tests of `CheckoutQuoteTest` |
| The checkout keeps its constant | Q1, Q2, Q3 |
| An order that always says Uttar Pradesh, or the place of supply as the shop's state | Q4 |

**The website: 34 mistakes, all noticed.**

One was not at first: another name in the admin menu, which only the browser test would have seen.
The test of the admin front page has a line for it now.

| Mistake | Noticed by |
|---|---|
| Another version sent; the state not as chosen; no refresh; no "Saved." | W2 |
| A GSTIN of 14 signs, only capitals, a prefix of four, a pincode that begins with 0 | W4, W2 |
| The second line needed, the legal name not needed, a longer town | W2, W3, W8 |
| The mistake of a field, or of none, not shown; a code at no field | W5, W7 |
| The signature as large as a product, or 199 or 1600 pixels; the wrong number in the reason | W9, W10 |
| An old version of the signature; nothing chosen and sent; no refresh; the old mistake stays | W9, W10 |
| The picture without its fingerprint in the address | W1 |
| Something missing and not said | W1 |
| The page throws when the settings do not come | W11 |
| The history: the whole fingerprint, the state as the API writes it, no link, another group | W12 |
| Another name in the admin menu | W13 |

**The browser test failed twice for a reason of its own:** it loaded the page of the history again before the searched one had arrived.
On the iPhone the browser wrote "Load failed" (the trap of #148), and on the laptop the filters were lost, so the changes of other admins stood there too.
It opens the address with the filter now, and counts only its own admin's entries.
