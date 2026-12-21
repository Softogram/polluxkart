# Test plan: E10-04 The pincode directory and the delivery estimate

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #122 (E10-04).
Design: [../low-level/issue-122-pincode-delivery-estimate.md](../low-level/issue-122-pincode-delivery-estimate.md)

## Words used below

- **Pincode:** the six-digit postal code of India Post.
- **Directory:** India Post's list of pincodes with their district and state, a file of comma-separated values (CSV).
- **Zone:** one of the 36 states and union territories, with what admins said about delivery there.
- **Rule:** what holds for a zone: days (`IN_DAYS`), not delivered (`NOT_DELIVERED`), or not decided yet (`NOT_DECIDED`).
- **Import:** reading a directory file into the shop with the command `import-pincodes`.
- **`pk_app`:** the database login of the running shop, with only the rights it needs.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Island:** a part of a page that runs in the browser and asks the API itself.

## Reading the directory (`make ci-api`)

`DirectoryFileTest`: 46 tests of the file alone, without a database.

| Id | Case | Expected |
|---|---|---|
| T1.1 | The newer layout of data.gov.in, and the older one with `Districtname` and `officeType` | The same pincodes, districts and states |
| T1.2 | Column names in capitals, lower case, or with spaces around them | Found |
| T1.3 | A file without a column for the pincode, the state or the district, and an empty file | Nothing read, and the missing column named |
| T1.4 | A file from a spreadsheet: a byte-order mark, quoted fields with commas, doubled quotes and a line break inside, Windows line ends | Read as the same rows, with the right line numbers |
| T1.5 | Empty lines | Skipped, and the line numbers stay right |
| T1.6 | A pincode with five digits, a letter, or beginning with 0 | Refused with its line and the value |
| T1.7 | A state that is not one, no district, a district over 80 letters, a row that ends too early | Refused with its line, and the good rows still read |
| T1.8 | `Orissa`, `Pondicherry`, `Uttaranchal`, `Chattisgarh`, `NCT of Delhi`, `JAMMU & KASHMIR`, `ANDAMAN & NICOBAR ISLANDS`, `Dadra & Nagar Haveli`, `DAMAN & DIU`, `THE DADRA AND NAGAR HAVELI AND DAMAN AND DIU` | Each the state or union territory of today |
| T1.9 | Every one of the 36 names of `IndianState`, in capitals and in the shop's own words | Each found |
| T1.10 | One pincode in two states | All its rows refused, with the line of the first row that disagrees |
| T1.11 | One pincode in two districts | The district of most rows, on a tie the first in the alphabet |
| T1.12 | The same rows in another order | The same result |
| T1.13 | `LUCKNOW`, `north 24 parganas`, `  SOUTH   ANDAMAN `, `DADRA AND NAGAR HAVELI`, `SAS NAGAR (MOHALI)`, `NORTH-EAST` | `Lucknow`, `North 24 Parganas`, `South Andaman`, `Dadra and Nagar Haveli`, `Sas Nagar (Mohali)`, `North-East` |

## The import (`make ci-api`)

`PincodeImportTest`, over a real database with the rights of `pk_app`.
The shop may not delete pincodes, so each test takes pincodes of its own.

| Id | Case | Expected |
|---|---|---|
| T2.1 | A new file of two pincodes in three rows | Two added, with their district and state, and the report counts them |
| T2.2 | The same file of 40 pincodes twice | The second report says 40 unchanged and nothing added or changed. No row is written (PostgreSQL's row version `xmin` stays the same), and no entry goes into the audit log |
| T2.3 | A file with one new district, one new state and one new pincode | One added, two changed, three unchanged. A neighbour that stayed the same keeps its row version |
| T2.4 | A file that leaves out pincodes that the shop has | They stay, and the report counts them as not in the file |
| T2.5 | A file with a pincode beginning with 0, an unknown state and no district | Each refused with its line and value, and the good rows come in |
| T2.6 | 25 bad rows | The report names the first 20, in the order of the file, and counts all 25 |
| T2.7 | A file without a state column | The report names the column, and nothing comes in |
| T2.8 | An import that changes something | One `PINCODES_IMPORTED` entry by the operator, about no one thing, with the count before and after, and how many changed |
| T2.9 | Two imports of 60 pincodes at once | One adds 60, the other finds them all unchanged |
| T2.10 | The rights of `pk_app` on `inventory.pincodes` | `SELECT`, `INSERT` and `UPDATE`. A `DELETE` is refused |
| T2.11 | A pincode beginning with 0, of five digits, with a letter, without a district, with a district of 81 letters, or in a state that is no zone, written straight into the database | Refused by the database |

## The command (`make ci-api`)

`ImportPincodesCommandTest`, with a database of its own, as somebody runs `java -jar app.jar import-pincodes <file>` on a server.

| Id | Case | Expected |
|---|---|---|
| T3.1 | `infra/compose/sample-pincodes.csv` | "Read 12 rows of 10 pincodes from the file.", "Added 10 pincodes...", "10 pincodes are in the shop now.", and the 10 pincodes with their districts and states |
| T3.2 | The same file again | "Nothing has changed: all 10 pincodes were in the shop already as the file says.", and still one entry in the audit log |
| T3.3 | A file without a district column | Fails with "Nothing was read, and nothing has changed: ... named district or districtname.", and nothing comes in |
| T3.4 | A file that is not there | Fails, and says that nothing has changed |
| T3.5 | The report of a big file with refused rows | Numbers as people in India write them (1,65,627), one line for each refusal, and how many pincodes of the shop the file leaves out |
| T3.6 | One of each | "1 row of 1 pincode", "the 1 pincode was", "1 pincode of the shop is not in this file, and stays as it is" |
| T3.7 | Who imports the directory | Only the command. No address of the API can |

`infra/compose/test_commands.py`: `make pincodes` sends the file through a pipe to a second copy of the API, passes its failure on, asks which file when none is named, and refuses a file that is not there.

## The estimate (`make ci-api`)

`DeliveryEstimateTest`, asked by a stranger without a cookie, as the browser asks it.

| Id | Case | Expected |
|---|---|---|
| T4.1 | A pincode in a zone that nobody decided | The whole answer: `NOT_DECIDED`, the district and the state, and no days |
| T4.2 | A zone with 2 to 4 days, then with 3 to 3 | `IN_DAYS` with those days, at once. A pincode of another zone keeps its own answer |
| T4.3 | A zone that is not delivered to | `NOT_DELIVERED` with the district and the state, and 200, not an error |
| T4.4 | A pincode that the directory does not have | `UNKNOWN_PINCODE`, and every other field `null` |
| T4.5 | `InventoryApi.deliveryEstimate`, as checkout will ask | The same answers |
| T4.6 | One pincode that is known, and one that is not | One query each |
| T4.7 | No pincode, an empty one, 5 digits, 7 digits, beginning with 0, with a letter, with a space | 400 `validation_failed` naming `pincode` |
| T4.8 | The headers of the answer | `Cache-Control` with `no-store`, and no cookie |
| T4.9 | One internet connection asks again and again | At least 600 answers, then 429 `rate_limited`, and somebody else still gets an answer |
| T4.10 | Who may call it | Everybody, also without a cookie (`WhoMayCallWhatTest`) |

`ServiceContractsTest` sends each of the four kinds of answer, and a pincode, through JSON and back unchanged.

## The zones (`make ci-api`)

`DeliveryZonesTest`, as an admin who has entered a code.
Each test puts the zones back as a new shop has them.

| Id | Case | Expected |
|---|---|---|
| T5.1 | A new shop | 36 zones, one for each `IndianState`, in the order of their codes, all not decided and without days |
| T5.2 | Two pincodes of Sikkim come in | Its count grows by two |
| T5.3 | An admin gives Goa 2 to 4 days | 204, the days, a new version, a neighbour unchanged, and one `DELIVERY_ZONE_CHANGED` entry with the rule and the days before and after |
| T5.4 | Four changes in a row | Four entries, each with only what was different |
| T5.5 | A save of what holds already | 204, the same version, and no entry |
| T5.6 | Two admins save one zone at once, from the same version | One 204, one 409 `concurrent_update`, and the version grows by one. A later save from the old version is refused too |
| T5.7 | Yes without days, with one of them, 0, 31, -1, the fewest above the most, No or Not decided with days | 400 `days_do_not_fit`, and the zone stays |
| T5.8 | 1 to 1 and 1 to 30 | Taken |
| T5.9 | No version, no rule, a rule that is not one, a state that is not one | 400, and the zone stays |
| T5.10 | The rights of `pk_app` on `inventory.delivery_zones` | `SELECT` and `UPDATE` only. A `DELETE` is refused |
| T5.11 | Days that do not fit, written straight into the database, and a rule that is not one | Refused by the database |
| T5.12 | Who may call it | Only an admin who has entered a code (`WhoMayCallWhatTest`) |

## The website (`make ci-web`)

`delivery.test.ts`, `DeliveryCheck.test.tsx`, and the tests of the two admin pages and their form.

| Id | Case | Expected |
|---|---|---|
| T6.1 | `isPincode` | Six digits not beginning with 0, and nothing else: not 5 or 7 digits, a letter, a space, or Devanagari digits |
| T6.2 | `daysOf` | "1 day", "3 days", "2 to 4 days" |
| T6.3 | The sentence of each answer | The four sentences of the design, with the district and the state, and none says anything about cash |
| T6.4 | The address of each zone's page | One for each state, such as `uttar-pradesh`, that leads back to it. `GOA`, `Uttar-Pradesh` and `atlantis` lead nowhere |
| T6.5 | The field of the pincode | Asks for the number pad, takes the postal code of the browser's address, and six characters |
| T6.6 | Each of the four answers | Its sentence in the status region, after exactly one call |
| T6.7 | While the answer comes | "Checking delivery to 226001...", and the button is busy |
| T6.8 | Nothing, 22600, 022600, 22600a, Devanagari digits | "A pincode has six digits and does not begin with 0." under the field, which is marked and has the focus. Nothing is asked |
| T6.9 | A pincode with spaces around it | Asked without them |
| T6.10 | A good pincode after a wrong one | The mistake goes away |
| T6.11 | The API fails, refuses too many questions, refuses the pincode, or does not answer | "We could not check delivery just now. Try again in a moment." Never days |
| T6.12 | Two pincodes one after the other | Two calls, and nothing in the browser's storage or in a cookie |
| T6.13 | The page before our script runs | The button cannot be pressed, and "Checking delivery needs JavaScript." waits for a browser without scripts |
| T6.14 | The list of zones | The 36 in the order of their names, with the count of pincodes and a badge with a word, each name a link to its page, and the sentence that counts them |
| T6.15 | A shop without pincodes | Says that every shopper reads that we do not know their pincode, and names the command `import-pincodes` |
| T6.16 | The page of a zone | The name, how many pincodes it has (none, one, 1,234), the three choices, and the days of what holds |
| T6.17 | A page for a state that is not one | Not found, without asking the API |
| T6.18 | A visitor who is not an admin, and an API that fails | Not found, and the error with its reference |
| T6.19 | The form: yes with 2 to 4, no, not decided | One call with the version that it showed, only the days of yes, and a status line that says what shoppers read now |
| T6.20 | 1 to 1, 30 to 30, 1 to 30 | Taken |
| T6.21 | Empty, 0, 31, 2.5, two, -1, and the fewest above the most | Caught before anything is sent, with the field marked |
| T6.22 | The API refuses the days, or another admin was faster | Its sentence, and what was typed stays |
| T6.23 | The page gets the new version | It shows what holds now, and keeps the news of the save |
| T6.24 | The new sentence for `days_do_not_fit` | No digit in it, as for every code |

## The whole shop (`make ci-e2e`)

`delivery.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page.
Axe is a program that looks for mistakes that keep people with a disability out.

| Id | Case | Expected |
|---|---|---|
| T7.1 | `make pincodes` with the made-up file, twice | The second run says "Nothing has changed: all 10 pincodes were in the shop already as the file says." |
| T7.2 | A shopper without an account on the page of a new product: 999001 in Uttar Pradesh with 2 to 4 days | "Delivery to Sample North, Uttar Pradesh in 2 to 4 days." |
| T7.3 | 999011 in Ladakh, not delivered | "We do not deliver to Sample Hills, Ladakh yet. Try another address." |
| T7.4 | 999021 in Goa, not decided | "We cannot say yet how long delivery to Sample Coast, Goa takes." |
| T7.5 | 999999, which the file does not have | "We do not know the pincode 999999. Check it, or try another address." |
| T7.6 | 02260 | The sentence about six digits, the field marked and in focus |
| T7.7 | An admin gives Uttar Pradesh 3 days, and the shopper checks again on the same page | "in 3 days", and nothing on the page says cash or COD |
| T7.8 | The page again | The field empty, nothing in the browser's storage, and no cookie about a pincode |
| T7.9 | An admin goes to "Delivery areas" by keyboard | 36 rows, and Jammu and Kashmir "Not decided" |
| T7.10 | Its page: yes, 3 to 2 days | The sentence about days, before anything is sent |
| T7.11 | 3 to 5 days | "Saved. Shoppers in Jammu and Kashmir now read that delivery takes 3 to 5 days.", and the next question of a stranger about 999041 gets those days |
| T7.12 | No, not yet | The days cannot be typed, the status line says so, a stranger gets `NOT_DELIVERED`, and the list says "Not delivered" |
| T7.13 | A browser without JavaScript | "Checking delivery needs JavaScript.", and the button cannot be pressed |

`availability.spec.ts`, `product.spec.ts`, `admin.spec.ts` and `low-stock.spec.ts` still pass: the price and the stock stay the first two status regions of the page of a product.

The pages were looked at by eye on a phone of 360 pixels and on a laptop, with each answer, with a wrong pincode, and the two admin pages with a mistake in the days.
The badges of the list broke onto two lines on the phone, and now stay on one.

## Not covered

- The real directory of India Post. Nothing of it is in the repository, so the tests use made-up pincodes from 500001 up and the made-up file. Its two layouts are covered by T1.1.
- Checkout. It does not exist before E12, which will ask `InventoryApi` (T4.5).
- Cash on delivery. Nothing shows it, by design, until #327 gives each area its switch (T6.3, T7.7).

## Seen failing

77 mistakes planted one after another, 39 in the API and 38 in the website.
The first time, five went unnoticed, and each showed a gap in the tests that is now closed:

- **The district of most rows:** the test's winner also came first in the alphabet. Now the winner comes later (T1.11).
- **Refusals in the order of the file:** no test had a refusal of two states before another bad row (T1.4, T1.10).
- **How many pincodes the file leaves out:** only counted in tests where nothing changed (T2.3).
- **A wrong pincode after a good one:** nothing checked that the old answer goes away. Now it does (T6.8).
- **The order of the zones:** the planted mistake sorted by the code, which gives the same order as the name, so it was no mistake. In its place, no sorting at all, as the database gives them: Uttarakhand before Uttar Pradesh (T6.14).

After that, a test noticed every one, and none found a mistake in the code.

- **The API:** the older name of the district column, a missing state column, a pincode beginning with 0, no district, districts up to 100 letters, two states for a pincode, the first or the last district winning, empty lines as rows, districts as written, an old name or `&` of a state, writing every pincode again, ignoring a change, deleting what the file leaves out, no lock, an audit entry for every run, all refusals named, the shop allowed to delete pincodes or zones, the database taking any pincode or 31 days, days for a zone without a decision, "not delivered" as "not decided", the days swapped, any pincode asked, the address closed to strangers, 0 or 31 days, the fewest above the most, days with "No", an older version winning, a save of the same leaving a trace, no entry or no days in the audit log, pincodes uncounted, and the second run of the command not saying that nothing changed.
- **The website:** a pincode beginning with 0 or of any length, "1 days", "2 to 2 days", no district or the code of the state in the sentence, days for a zone without a decision, a mention of cash on delivery, an unknown pincode without its digits, addresses of zones with underscores or in any case, "1 states", any pincode asked, no focus on the mistake, the mistake staying, no word while checking, a failure that promises days, the pincode kept in the browser, spaces sent along, no status region, a button that works before the script, no number pad, no postal code from the browser, a button never busy, the list without its count, without the word about the directory, or with badges of colour alone, any address taken for a state, days sent with "No", the fewest above the most, an old version, no fresh page after a save, days typed without "Yes", up to 31 days or 0 days, and the refusal of the shop shown above the form instead of under the days.
