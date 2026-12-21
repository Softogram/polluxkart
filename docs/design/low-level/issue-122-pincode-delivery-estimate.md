# E10-04 The pincode directory and the delivery estimate

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/` (the directory, the zones, the address for everybody and `InventoryApi`), `api/app/` (the command `import-pincodes`) and `web/` (the part of a product's page that asks for a pincode, and `/admin/delivery-areas`).**
Ticket: #122 (E10-04), part of epic #20.
Test plan: [../test/issue-122-pincode-delivery-estimate.md](../test/issue-122-pincode-delivery-estimate.md)

**Since #327 (2026-12-21), the 36 zones are replaced by the areas that admins add,** with cash on delivery area by area: [issue-327-delivery-areas.md](issue-327-delivery-areas.md). The directory, the import, the estimate and the form on the page of a product stay as this page describes them.

## Words used below

- **Pincode:** the six-digit postal code of an address in India, such as 226001. The first digit is never 0.
- **India Post directory:** the list of every post office in India with its pincode, district and state, which India Post publishes on data.gov.in, the open data website of the Government of India. One pincode has a row for each of its post offices.
- **Zone:** a group of pincodes that get the same delivery promise. Here a zone is one state or union territory, 36 in all.
- **Rule of a zone:** what an admin said about it. "Not decided yet", "Delivered in so many days", or "Not delivered".
- **Estimate:** what a shopper reads for a pincode: how many days delivery takes, or why the shop cannot say.
- **Import:** reading a downloaded file of the directory into the shop's database.
- **Safe to run twice:** running the import again with the same file changes nothing, and says so.
- **Cash on delivery (COD):** the shopper pays the courier in cash when the parcel arrives.
- **Interface (`InventoryApi`):** the Java methods that other services of the shop may call on inventory, such as checkout later.
- **Rate limit:** the most requests that one internet connection may send in a minute. The API refuses more.

## Why

A shopper who looks at a phone wants to know two things before anything else: can I have it, and when.
#121 answered the first.
This ticket answers the second, for the address of the shopper, on the page of the product.

The law holds the shop to it.
The Consumer Protection (E-Commerce) Rules want delivery terms shown before a purchase ([compliance.md](../../product/compliance.md), section 2), and the page about shipping must name the delivery areas and times (section 1).
A promise of days that the shop does not keep is a false claim.
So nothing here makes up a number: every day that a shopper reads was typed by an admin.

## The owner's three questions

Three questions belong to the owner, because each is a promise of the shop to shoppers.
They were asked on #122 on 2026-12-21:

1. Cash on delivery at launch, and where.
2. How many days of delivery each area gets.
3. Which areas are not served.

**The owner answered on 2026-12-21** ([decisions.md](../../platform/decisions.md), "Delivery areas and cash on delivery are set in admin"): "[cash] on delivery and areas should be configurable from admin, we should have a proper way of adding an area with lat long or with area coverage in best possible way".

- **Days of delivery and areas that are not served are set by admins in admin.** This ticket builds that, with one zone for each state. Every zone begins as "Not decided yet", so its shoppers read that the shop cannot say yet how long delivery takes there, until an admin says otherwise.
- **Cash on delivery is offered where admins switch it on, area by area.** The switch comes with #327. Until then nothing shows it, not even the sentence "Cash on Delivery available in serviceable areas" that the design skill proposed, because no zone of this ticket has the switch.
- **Areas that admins add themselves,** made of states, districts, lists of pincodes, or a circle around a point given by its latitude and longitude, come with #327 (E10-07). It replaces the 36 zones of this ticket, and a migration turns each zone into an area without changing any answer.

## The change

### Two tables in `inventory`

| Table | What it holds |
|---|---|
| `inventory.delivery_zones` | One row for each of the 36 states and union territories, made by the migration: `state` (the name in `IndianState`, such as `UTTAR_PRADESH`), `rule` (`NOT_DECIDED`, `IN_DAYS` or `NOT_DELIVERED`), `fewest_days` and `most_days`, and `version` |
| `inventory.pincodes` | One row for each pincode: `pincode` (text, six digits, never starting with 0), `district`, and `state`, which must be a zone |

The database itself refuses what makes no sense:

- days only with the rule `IN_DAYS`, and both of them then;
- 1 to 30 days, and the fewest never more than the most;
- a pincode that is not six digits or begins with 0, an empty district, and a state that is no zone.

The shop's database login may change a zone but not add or delete one, as with the limit of #120.
It may add and change pincodes, but never delete one.

A pincode is text, never a number, so 110001 and a pincode with a leading digit that a program might drop stay as they are.

The data model proposed the name `shipping_zones`.
The shopper reads "delivery", so the table and the admin page say it too.

### Zones are states

Each pincode belongs to the zone of its state, which the India Post directory names.
A state is what a courier's price list and the tax both care about, so it is the natural first zone.
The state is the same `IndianState` that addresses use (#99), so checkout can later compare the two.

A list of pincodes, or a zone around the shop's own city, can come later beside it: a column `zone` on `pincodes` that wins over the state.
Nobody asked for that yet.

### The estimate

For a pincode, one query reads the pincode and the rule of its zone, and the answer is one of four:

| Outcome | When | What the page says, for 226001 in Lucknow |
|---|---|---|
| `IN_DAYS` | The zone has days | "Delivery to Lucknow, Uttar Pradesh in 2 to 4 days." With the same number twice: "in 3 days". With 1: "in 1 day" |
| `NOT_DELIVERED` | An admin said the shop does not deliver there | "We do not deliver to Lucknow, Uttar Pradesh yet. Try another address." |
| `NOT_DECIDED` | Nobody has given the zone days yet | "We cannot say yet how long delivery to Lucknow, Uttar Pradesh takes." |
| `UNKNOWN_PINCODE` | The pincode is not in the directory | "We do not know the pincode 226001. Check it, or try another address." |

"Not delivered" and "unknown" are answers, not errors.
The district and the state stand in every answer that has them, so a shopper sees at once when they typed a wrong digit.

**Days, not dates.**
"Delivered by 18 December" needs the shop's holidays and a cut-off time for orders, and nobody has given them.
A number of days stays true without them.
The admin page asks for days "from the order to the shopper's door", so the admin decides whether Sundays count.

### The address for everybody

`GET /api/v1/delivery-estimate?pincode=226001`, open to everybody, without a cookie:

```
{ "pincode": "226001", "outcome": "IN_DAYS", "district": "Lucknow", "state": "UTTAR_PRADESH", "fewestDays": 2, "mostDays": 4 }
```

- Every field is always there. `district` and `state` are `null` for an unknown pincode, and the days are `null` unless the outcome is `IN_DAYS`.
- A pincode with five digits, with a letter, or beginning with 0, and no pincode at all: 400 `validation_failed`, naming the field `pincode`.
- One query by the primary key, however the zones are set.
- The answer says `Cache-Control: no-store`, as every answer of the API that does not say otherwise, so a change of a zone shows on the next question.
- The rate limit of every connection, 600 a minute (#65), covers it. The directory is public, and the days are shown to everybody anyway, so a tighter limit would protect nothing.

### The interface for checkout

`InventoryApi` is inventory's first interface for other services:

```java
public interface InventoryApi {
  DeliveryEstimate deliveryEstimate(Pincode pincode);
}

public record Pincode(String digits) {}            // refuses anything but six digits that do not begin with 0
public record DeliveryEstimate(
    DeliveryOutcome outcome, @Nullable String district, @Nullable IndianState state,
    @Nullable Integer fewestDays, @Nullable Integer mostDays) {}   // refuses fields that do not fit the outcome
public enum DeliveryOutcome { IN_DAYS, NOT_DELIVERED, NOT_DECIDED, UNKNOWN_PINCODE }
```

The page and checkout use the same method, so they can never disagree.
The address for everybody is a thin layer over it.
Every record crosses the contract test as JSON and back (`ServiceContractsTest`), with samples written by hand, because the records refuse fields that do not fit the outcome.

### The import

The directory comes in through a command, run where the shop runs:

```
java -jar app.jar import-pincodes <file>          # on a server
make pincodes FILE=<file>                           # into the local shop
```

The person downloads the CSV file of the directory from data.gov.in and gives it to the command.
The command reads it, and prints one short report:

```
Read 165,627 rows of 19,312 pincodes from the file.
Added 19,300 pincodes, changed 0, and 0 were in the shop already as the file says.
Refused 12 rows. The first of them:
  line 4,512: "0123" is no pincode
  line 8,890: the state "XYZ" is not one we know
19,300 pincodes are in the shop now.
```

The same file a second time:

```
Read 165,627 rows of 19,312 pincodes from the file.
Nothing has changed: all 19,300 pincodes were in the shop already as the file says.
```

How it reads the file:

- **Columns are found by their names** in the first line, in any order and any case: `pincode`, the state as `statename` or `state`, and the district as `district` or `districtname`. Those are the names of the two versions of the directory that circulate. Other columns are left alone. A file without one of the three is refused as a whole, and nothing changes.
- **Quoted fields** may hold commas and doubled quotes, as in any CSV file. A mark at the start of the file that some programs write (a byte order mark) is skipped.
- **A row is refused** when its pincode is not six digits or begins with 0, its district is empty, its state is not one of the 36, or it has too few fields. The report names the line and the value, at most the first 20, and counts all.
- **The state** may be written as India Post writes it, such as "UTTAR PRADESH", "Jammu & Kashmir" or "THE DADRA AND NAGAR HAVELI AND DAMAN AND DIU", and a few older names are known too ("Orissa", "Pondicherry", "Uttaranchal", "Chattisgarh", "Dadra & Nagar Haveli", "Daman & Diu"). Any other name is refused with its line, so the person sees it, and one more name in the list fixes it.
- **One pincode, several post offices:** the rows of one pincode must agree on the state. When they do not, the pincode is refused and the report names the line of the first row that disagrees, because the tax depends on the state, and a guess could be wrong. They may name different districts: the district named by most of the rows wins, and on a tie the first in the alphabet. So the order of the rows in the file never changes the result.
- **District names** are stored in the way people write them, "Lucknow" for "LUCKNOW", with "and" and "of" in small letters.

How it writes:

- **Everything in one transaction,** so the good rows come in completely or not at all.
- **Compare before writing.** It locks the table against other writers (a second import waits), reads what the shop has, and writes only pincodes that are new or that now have another district or state. A pincode that is the same is not written at all, so a second run with the same file changes no row.
- **It never deletes.** A pincode that the shop has and the file does not stays as it is, and the report says how many there are. India Post rarely takes a pincode away, and a file of one state must not empty the others.
- **The audit log** gets one entry `PINCODES_IMPORTED` by the operator, with the number of pincodes before and after and the number changed, when anything changed. A run that changes nothing leaves no trace.

The local shop has no pincodes until somebody imports some.
`infra/compose/sample-pincodes.csv` is a made-up file of twelve rows in the layout of the directory, with names such as "Sample North" that exist nowhere, for trying it out and for the browser tests: `make pincodes FILE=infra/compose/sample-pincodes.csv`.

### The licence of the directory

The directory is published on data.gov.in under the Government Open Data License - India (GODL-India), gazetted in 2017.
As the licence's summaries and earlier drafts describe it, it allows anybody to use, adapt and redistribute the data, also for a business, as long as the source and the licence are named.
The licence page on data.gov.in refused the automatic request of 2026-12-21, so its final text was not read here word for word.

What follows from it:

- **Nothing of the directory goes into the repository.** The repository is public, and holds only the made-up sample of twelve rows, which needs no licence.
- **The shop's database holds the imported copy,** which is use of the data, and shows a district and a state for a pincode to shoppers.
- **The page about shipping (E17-01) names the source:** "Pincodes: All India Pincode Directory, India Post, data.gov.in, under the Government Open Data License - India." The lawyer who reviews the legal pages confirms the wording (#170).
- **Whoever downloads the file reads the licence on the download page** before the first import.

### The page of a product

Below the line that says whether the version is in stock (#121), a small form:

- A visible label, "Delivery to your pincode", a field for six digits, and the button "Check".
- The field asks a phone for the number pad (`inputMode="numeric"`), lets a browser fill in the postal code of the shopper's address, and takes up to six characters. The field and the button are at least 44 pixels high.
- **A pincode that cannot be one is caught before anything is sent:** "A pincode has six digits and does not begin with 0." The field is then marked as wrong, and the sentence is read out with it.
- While the answer comes: "Checking delivery to 226001...".
- The answer, one of the four sentences above, stands in a status region, so a screen reader says it.
- **When the API fails or refuses too many requests:** "We could not check delivery just now. Try again in a moment." Never days.
- **The pincode is kept only while the page is open.** Nothing is stored on the device, and another product's page asks again. A cookie or the browser's storage would make the page different for each shopper, and the shop would know where somebody lives before they ordered anything.

The form is a client island: a part of the page that runs in the browser and asks the API itself, when the shopper presses "Check".
So the page that the server builds is the same for everybody and needs no cookie, as before.
Without JavaScript the form is there, but its button cannot be pressed, and it says so: "Checking delivery needs JavaScript."

Nothing on the page mentions cash on delivery.

### The page for admins

`/admin/delivery-areas`, "Delivery areas" in the menu of the admin area.

- **A sentence that counts,** such as "Shoppers in 3 states read how many days delivery takes. 1 state is not delivered to. 32 states are not decided yet, and their shoppers read that we cannot say yet."
- **A table of the 36 states and union territories,** in the order of their names: the name, how many pincodes of it the shop knows, and what shoppers read there as a badge with a word: "2 to 4 days", "Not delivered" or "Not decided". Each name leads to the page of its zone.
- **When the shop knows no pincodes at all,** a sentence says that every pincode is unknown until somebody imports the India Post directory with the command `import-pincodes`, and where that is described.
- **The page of a zone,** `/admin/delivery-areas/uttar-pradesh`: "Do we deliver to Uttar Pradesh?" with three choices: "Yes, in a number of days" with the fields "Fewest days" and "Most days", "from the order to the shopper's door", "No, not yet", and "Not decided yet". The days can be typed only with "Yes". "Save", and a status line that says what shoppers now read, such as "Saved. Shoppers in Uttar Pradesh now read that delivery takes 2 to 4 days."
- **Two admins at once:** the save names the version that the admin saw, and is refused with 409 `concurrent_update` when another admin was faster. The form keeps what was typed.
- **A save that changes nothing leaves no trace:** no new version and no entry in the audit log.
- **Each change writes `DELIVERY_ZONE_CHANGED`** into the audit log, with the zone as its subject and what was different: the rule, the days, or both.
- Days outside 1 to 30, the fewest above the most, days with "No" or "Not decided", or "Yes" without days: 400 `days_do_not_fit`, which the form explains. The form checks the same before it sends.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A pincode in a zone that nobody decided | "We cannot say yet how long delivery to ... takes." No days, no refusal |
| An admin gives the zone days | The next check of a pincode there shows them |
| An admin says "No, not yet" | "We do not deliver to ... yet. Try another address." |
| A pincode that the directory does not have | "We do not know the pincode ... Check it, or try another address." |
| 22600, 22600a, 022600, nothing | Caught by the form before it asks. The API answers 400 `validation_failed` too |
| The API fails, is slow, or refuses too many requests | "We could not check delivery just now. Try again in a moment." |
| The same file imported twice | The second run writes nothing and says "Nothing has changed" |
| A file with a changed district | That pincode is changed, the others stay, and the report counts one change |
| Two imports at once | The second waits for the first, and then finds nothing to change |
| A file without a column for the pincode, the state or the district | Refused as a whole, nothing changes, and the report names the column |
| A row with a bad pincode, an unknown state or no district | Refused with its line, and the good rows still come in |
| One pincode in two states | Refused with the line of the first row that disagrees |
| One pincode in two districts | The district of most rows, on a tie the first in the alphabet |
| A pincode that the shop has and the file does not | Stays, and the report counts it |
| Two admins change one zone at once | One wins, the other gets 409 `concurrent_update` and keeps what they typed |
| JavaScript is off | The form says that checking needs JavaScript. The rest of the page works |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Delivery areas and the delivery estimate". The owner can change them.
Questions 2, 4 and 5 are the owner's, answered the same day in "Delivery areas and cash on delivery are set in admin".

1. **How do pincodes map to zones?** By state, from the directory. Also possible later: a list of pincodes that wins over the state.
2. **How many days for each zone?** None made up. Admins type them on a page, and a zone without them promises nothing.
3. **Days or dates?** Days. Dates need holidays and a cut-off time.
4. **Cash on delivery at launch?** The owner answered: where admins switch it on, area by area. The switch comes with #327, so nothing shows it yet.
5. **Which areas are not served?** The owner answered: admins set it in admin. An admin can say "No, not yet" for any state at any time. Every state begins as "Not decided yet".
6. **The India Post directory, and how often?** Yes, by a command that reads a downloaded file, when somebody runs it. Not on a timetable: the directory changes a few times a year, and a person should read the report.
7. **Can admins change the zones?** Yes, on a page, with a version and an entry in the audit log.
8. **Is the pincode remembered on the device?** No. Only while the page is open.

Four more, from building it:

9. **The import compares before it writes, and never deletes.**
10. **A pincode whose rows name two states is refused,** and a disagreement about the district is settled by the most rows.
11. **The address for everybody has no tighter rate limit** than the 600 a minute of every connection.
12. **The form checks only when the shopper presses "Check"**, not while they type.

## What later tickets must do

- **E12-02 (checkout):** call `InventoryApi.deliveryEstimate` for the address, and refuse an address whose state is not the state of its pincode, because the tax depends on it. Identity may not use inventory (Rule 7 of [service-boundaries.md](../high-level/service-boundaries.md)), so the address book of #99 cannot check it itself. Order may.
- **The address form (#99):** can fill in city and state from `GET /api/v1/delivery-estimate` in the browser, as this form does. Not built here.
- **#327 (E10-07, areas that admins add, with cash on delivery):** replaces `delivery_zones` with areas in an order, of states, districts, lists of pincodes or a circle, the first that covers a pincode answering, and gives each a switch for cash on delivery. Its migration turns each of the 36 zones into an area, so no answer changes. The latitude and longitude of each post office stand in the directory file (`latitude`, `longitude`); the import of this ticket reads past them, so #327 adds them to `DirectoryFile` and `inventory.pincodes`. Only once the switch exists may a page mention cash on delivery.
- **#134 (E12-05, cash on delivery at checkout):** asks the same answer as the page, so checkout never offers cash on delivery where the page does not.
- **E12-03 (the delivery fee):** a fee for each zone, if the owner wants one, is one more column of `delivery_zones`.
- **E17-01 (the page about shipping):** name the source and licence of the directory, and list the zones and their days from the same table, so the page and the estimate never disagree.
- **#172 or a runbook entry:** who downloads the directory, and when. Running it again with a newer file is always safe.