# Test plan: E10-07 Delivery areas that admins add, with cash on delivery

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #327 (E10-07).
Design: [../low-level/issue-327-delivery-areas.md](../low-level/issue-327-delivery-areas.md)

## Words used below

- **Area:** a part of India that admins name, with what shoppers there read about delivery.
- **Part:** one thing that an area covers: a state, a district, a list of pincodes, or a circle.
- **Everywhere else:** the last area, which answers for every pincode that no other area covers.
- **Point:** the latitude and longitude of a pincode, the median of its post offices.
- **Preview:** what a change would move, shown before it is saved.
- **`pk_app`:** the database login of the running shop, with only the rights it needs.
- **Testcontainers:** a library that starts a real PostgreSQL in Docker for the tests.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.

All pincodes in the tests are made up, and so are the points.
Each test class takes pincodes of its own, because the shop may not delete one and the tests share one database.

## Reading the directory with points (`make ci-api`)

`DirectoryFileTest`, without a database.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Three post offices of one pincode at 28.1, 28.2 and 35.0 | The point's latitude is 28.2, the median, not the mean |
| T1.2 | Four post offices | The two in the middle are averaged, rounded to six decimals |
| T1.3 | `NA`, an empty field, `north`, `28.6.1` | Left out, and the row still counts for the district and the state |
| T1.4 | A point at latitude 5.9 or 38.1, or longitude 67.9 or 98.1 | Left out |
| T1.5 | A pincode whose every point is left out | No point |
| T1.6 | A file without `latitude` and `longitude` | Read as in #122, and no pincode has a point |
| T1.7 | The same rows in another order | The same points |
| T1.8 | Column names `Latitude` and ` LONGITUDE ` | Found |

## The import with points (`make ci-api`)

`PincodeImportTest`, with the rights of `pk_app`.

| Id | Case | Expected |
|---|---|---|
| T2.1 | A new file with points | Each pincode has its median point |
| T2.2 | The same file twice | Nothing changes, and no row is written again |
| T2.3 | A file in which one point moved | That pincode counts as changed, and its neighbours keep their row |
| T2.4 | A file without a point for a pincode that has one | The point stays, and nothing counts as changed |
| T2.5 | A file without the point columns | No point changes |
| T2.6 | The report | Counts the pincodes of the shop without a point |
| T2.7 | A point outside India, or only one of the two, written straight into the database | Refused by the database |

`ImportPincodesCommandTest`: the sample `infra/compose/sample-pincodes.csv` now has made-up points, and a file without points ends its report with "... have no point, so no circle covers them. Add them to an area by their pincodes."

## The distance (`make ci-api`)

`DistanceTest`, over the database, because the distance lives in one SQL function.

| Id | Case | Expected |
|---|---|---|
| T3.1 | One degree of latitude along a meridian, and one of longitude on the equator | 111,195 metres, to the metre |
| T3.2 | From the equator to the north pole, and a quarter of the equator | 10,007,557 metres |
| T3.3 | The same point twice | 0 |
| T3.4 | Two points, both ways round | The same distance |
| T3.5 | Two points on opposite sides of the Earth | Half its circumference, a number and not an error |
| T3.6 | A pincode at 14,999.6, 15,000.4 and 15,000.6 metres from the middle of a circle of 15 km | The first two inside, the third outside |
| T3.7 | A pincode inside the circle but outside its box | Cannot happen: the box is a kilometre larger |
| T3.8 | A pincode without a point | In no circle |

## Which area answers (`make ci-api`)

`DeliveryAreasTest`, as an admin and as a stranger, over a real database.
Each test removes the areas it added, and puts "Everywhere else" back to not decided.

| Id | Case | Expected |
|---|---|---|
| T4.1 | A new shop | One area, "Everywhere else", not decided, without parts, and every pincode answers "not decided" |
| T4.2 | An area of a state, of a district, of a list of pincodes, and of a circle, each with 2 to 4 days | The next estimate of a pincode in each gives its days, and of one outside gives "Everywhere else" |
| T4.3 | Two areas that cover one pincode | The higher one answers. After a move, the other one, at once |
| T4.4 | "Everywhere else" with 5 to 7 days | Every pincode that no area covers gets 5 to 7 days |
| T4.5 | Cash on delivery on, then off | `cashOnDelivery` true, then false, in the estimate and in `InventoryApi` |
| T4.6 | Cash on delivery with "No" or "Not decided" | 400 `cash_needs_delivery`, and nothing changes |
| T4.7 | An area without parts, a second area with the same name in other letters, a name of 61 letters | 400 `area_covers_nothing`, 409 `area_name_taken`, 400 `validation_failed` |
| T4.8 | A circle with latitude 5.9 or 38.1, longitude 67.9 or 98.1, seven decimals, radius 999 or 500,001 metres | 400 `validation_failed`, naming the field |
| T4.9 | A list with 22600, 022600 or a letter | 400 `validation_failed` on the pincodes |
| T4.10 | 20,001 pincodes, 1,001 districts, 21 circles | Refused |
| T4.11 | The same state, district or pincode twice | Counted once |
| T4.12 | A name or parts for "Everywhere else", moving it, deleting it | 400 `everywhere_else_stays`, and it stays |
| T4.13 | A new area first, and one last | First above every area, last just above "Everywhere else" |
| T4.14 | Two admins add an area at once | Both added, in two places |
| T4.15 | Two admins change one area from the same version | One 204, one 409 `concurrent_update` |
| T4.16 | Two admins move areas from the same version of the list | One 204, one 409 |
| T4.17 | An order that leaves out an area, or names one twice | 400 `order_does_not_fit` |
| T4.18 | A delete with an old version | 409, and the area stays |
| T4.19 | Each change | One audit entry with only what was different, and a save of the same leaves no trace and keeps the version |
| T4.20 | The list | Each area with its counts: what it answers for, what higher areas take from it, and its parts |
| T4.21 | One area | Its parts and the first 100 pincodes it answers for, in order |
| T4.22 | The places | Every state with its districts and counts |
| T4.23 | Who may call each address | Only an admin who has entered a code (`WhoMayCallWhatTest`) |
| T4.24 | The estimate of one pincode, with ten areas of every kind | One query |
| T4.25 | An area of a district whose name another state has too | It covers the district of its own state only |

## The preview and the check (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T5.1 | A new circle around two pincodes of "Everywhere else" | Both move from "Everywhere else" to it, named, and nothing is saved |
| T5.2 | A change that takes a district away | Its pincodes move to the next area that covers them, or to "Everywhere else" |
| T5.3 | A delete | What moves, and the area stays |
| T5.4 | A change of the days only | No pincode moves |
| T5.5 | Pincodes of the list that the directory lacks | Named |
| T5.6 | A circle over a district with a pincode without a point | That pincode named |
| T5.7 | A preview with an old version, or with a form that breaks a rule | The same refusal as the save |
| T5.8 | After a preview | No audit entry, no new version, and every answer as before |
| T5.9 | Check a pincode of a list, a district, a state, a circle, and of no area | The area and the reason, with the distance for the circle, and the areas below that cover it too. Within one area, its pincode comes before its state, and the nearest of its circles is named |
| T5.10 | Check an unknown pincode, and one that is not six digits | Unknown, and 400 |
| T5.11 | A move of 6 pincodes | All 6 counted, and the first 5 named in order |

## From the zones (`make ci-api`)

`DeliveryAreasMigrationTest`, on a database of its own.

| Id | Case | Expected |
|---|---|---|
| T6.1 | A database as #122 left it, one pincode in each of the 36 states and the sample, the states decided in every way | Every pincode gets the same answer from the new estimate as from the old one |
| T6.2 | The areas it made | One for each decided state, named as the state is written, with that state as its one part and the same rule and days; "Everywhere else" not decided |
| T6.3 | A new shop | Only "Everywhere else" |
| T6.4 | The rights of `pk_app` | Read the states only; on the list, change the version only; and no delete of "Everywhere else" |
| T6.5 | Rules written straight into the database | Each refused, as the design lists them |

## The contract (`make ci-api`)

`ServiceContractsTest` sends a `DeliveryEstimate` with cash on delivery through JSON and back unchanged.
`DeliveryEstimateTest` shows that the record itself refuses cash on delivery without days, so checkout can never be told otherwise.

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T7.1 | `pointOf`: `28.61, 77.21`, `28.61,77.21`, `28.61 77.21` with spaces around, `28.61° N, 77.21° E`, `28.61°N 77.21°E`, seven decimals, and the four edges of India | The point, rounded to six decimals |
| T7.2 | `pointOf`: one number, three, letters, a minus, south or west, commas as decimal points, `1e1`, outside India | No point, and the form says how to write one |
| T7.3 | `pincodesOf`: spaces, commas, new lines, and a pincode twice | The list, each once. A wrong one is named |
| T7.4 | The line on the page of a product | "Cash on Delivery is available." only with days and the switch on |
| T7.5 | The list page | The areas in their order with counts and badges, "Everywhere else" last and "Always last", no move for it, the first without "Move up" and the last before it without "Move down" |
| T7.6 | Move up and Move down | The whole new order with the version of the list, and a sentence that says what happened |
| T7.7 | The form of a new area | Every part, the rule, cash on delivery only with "Yes", the place, "Show what changes", then "Add the area". Districts are ticked by their state, and each one chosen can be removed by a button that names its district and its state, also where two states have a district of the same name |
| T7.8 | A field changed after the preview | "Save" goes away |
| T7.9 | Each mistake: no name, nothing covered, a bad point, a bad radius, a bad pincode, the days, cash without days | Caught before anything is sent, with the field marked |
| T7.10 | The API refuses, or another admin was faster | Its sentence, and what was typed stays |
| T7.11 | "Everywhere else" | Only the rule, the days and cash on delivery, never parts, and it saves without a preview |
| T7.12 | Check a pincode | Each reason in a sentence, and the sentence a shopper reads. A check that fails leaves no older answer beside its sentence |
| T7.13 | Each new error code | A sentence without digits |

## The whole shop (`make ci-e2e`)

`delivery.spec.ts`, on an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T8.1 | `make pincodes` with the sample, twice | The second run changes nothing, and counts the one pincode without a point |
| T8.2 | An admin, by keyboard from `/admin`, adds a circle of 15 km around a made-up point, first in the list, with 2 days and cash on delivery | The preview names the two sample pincodes that move, "Save" appears only after it, and the list shows the area with its badges |
| T8.3 | A shopper checks a pincode in the circle | "Delivery to ... in 2 days." and "Cash on Delivery is available." |
| T8.4 | A shopper checks a pincode outside it, one without a point, one of a state that is not delivered, and one not decided | What "Everywhere else" or that state's area says, and nothing about cash |
| T8.5 | An admin adds a list of pincodes last, changes a field after the preview, and moves the list up | "Save" goes away until the preview is asked again; the answer follows the order |
| T8.6 | Check a pincode in admin | The area, the distance from the middle, what shoppers read, and the area below that covers it too |
| T8.7 | "Everywhere else" saved, and an area deleted | It saves at once; the question before the delete names where each pincode goes |
| T8.8 | On a phone of 360 pixels, an area of a whole state and a district | The preview and the list fit the screen |
| T8.9 | Cash on delivery switched off, and the next check | No word about cash, without a new page |
| T8.10 | The tests of #122 for the page of a product | Still pass, through areas |

The pages are looked at by eye on a phone of 360 pixels and on a laptop.
Every page that a browser test opens is also measured: no tap target under 44 by 44 pixels, and nothing that axe (a checker of accessibility) finds.

## Not covered

- The real directory of India Post, and its real points. Nothing of it is in the repository.
- Checkout, which asks `InventoryApi` from #134 on.
- A map.

## Seen failing

113 mistakes planted one after another, 53 in the API and 60 in the website.
Nine went unnoticed the first time.
Seven of them showed a gap in the tests that is now closed:

- **A district of another state:** no test had a district name that two states share. Now an area of North in Madhya Pradesh leaves North in Chhattisgarh alone (T4.25).
- **The reason within one area:** no area covered a pincode both by its list and by its state, and none had two circles over one pincode. Now the check names the pincode before the state, and the nearer circle (T5.9).
- **The first 5 pincodes of a move:** no move had more than 5 pincodes. Now one has 6 (T5.11).
- **"Everywhere else" with parts:** the test of its form had no parts to leave out. Now it has a state (T7.11).
- **Removing a district of the same name:** no test had two states with a district of the same name. Now Northfield of Goa goes and Northfield of Uttar Pradesh stays (T7.7).
- **The old answer after a failed check:** the test of a failure had no answer before it. Now it has (T7.12).

Two were no mistake, which is worth knowing:

- **The guard against a value above 1 under the arcsine:** for points on opposite sides of the Earth the value does go one step above 1, but the square root rounds that back to 1, so nothing breaks without the guard. It stays, because it costs nothing.
- **Kilometres rounded by hand:** the number was rounded once by hand and once when written out. The rounding by hand is gone.

After that, a test noticed every one.

- **The API:** the last area answering, cash never offered, the view of answers taking the last area, a district of another state, the edge of a circle outside, metres cut instead of rounded, a box without its extra kilometre or as wide as it is high, a smaller Earth, no guard above 1, a preview that stays, moves of one pincode left out or unsorted, all moved pincodes named, unknown pincodes not named, the state before the pincode, the farthest circle, lower areas not named, an older version winning for a change, a delete or an order, an order that leaves an area out, "Everywhere else" moved, given parts or deleted, an area of nothing, a save of the same leaving a trace, new areas last, no lock on the list, a list that keeps its version, names in other letters as other names, cash without days in the service, the database or the answer, 31 days, a pincode twice counted twice, circles of 500 metres, 21 circles, seven decimals, a latitude of 5, no limit on the name, new areas last by default, the mean instead of the median, a point outside India kept, the point of the file forgotten, a file without points wiping them, half a point in the database, undecided states made into areas, the shop allowed to change the states, areas held to 128 KB or every admin address allowed 512 KB, and a report that says nothing about points.
- **The website:** cash without days or wherever the shop delivers, cash in other words, the cash line staying while checking or after a mistake or standing outside the status region, "1 states", kinds with none named, lists without "and", "1 areas promise", "Everywhere else" counted as an area, metres as km, a district as the reason for a state, a circle without its distance, a point outside India, north and east swapped, seven decimals, south of 6, a pincode twice, only new lines separating pincodes, wrong pincodes dropped, a radius of 0.5 km or sent in km as metres, a name of 61 letters or sent untidy, an area of nothing, cash sent with "No", the fewest above the most, "Everywhere else" with parts, mistakes of the API at the wrong field or above the form, "1 pincode move", moves without "more", no word for no move, pincodes without a point unnamed, "Everywhere else" movable, "Move up" on the first, a move without its version or the wrong way, no "Always last", a cash badge on every area, what higher areas take unsaid, no word about pincodes without a point, "Save" after a change, a save of what is typed instead of what was shown, a change without its version, a new area without its place, no focus on a mistake, a district of the wrong state removed, cash ticked with "No" or kept when "No" is chosen, "Everywhere else" without its version, a delete without a question, a delete offered for "Everywhere else", the check without cash or without the other areas, any pincode checked, and the old answer staying.

The browser test found one thing that the other tests could not see: on a phone, an area with a short name, such as "Coast", had a link of 39 by 44 pixels in the list.
A link that stands alone (`TextLink standsAlone`) is now at least 44 pixels wide too, which also helps a short brand name on the page of a product.
Closing the gap of the districts showed that two "Remove" buttons could have the same name for a screen reader, where two states have a district of the same name.
Each now names the state as well.
