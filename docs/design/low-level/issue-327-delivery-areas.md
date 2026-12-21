# E10-07 Delivery areas that admins add, with cash on delivery

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-21), in `api/inventory/` (the areas, their parts, the estimate, the preview and the check), `api/app/` (the import of points) and `web/` (`/admin/delivery-areas` and the line about cash on delivery on the page of a product).**
Ticket: #327 (E10-07), part of epic #20.
Test plan: [../test/issue-327-delivery-areas.md](../test/issue-327-delivery-areas.md)
It replaces the 36 state zones of [#122](issue-122-pincode-delivery-estimate.md), and keeps everything else of #122: the directory, the import, the estimate and the form on the page of a product.

## Words used below

- **Pincode:** the six-digit postal code of an address in India, such as 226001.
- **Directory:** India Post's list of post offices with their pincode, district and state, and for most of them a latitude and a longitude.
- **Latitude and longitude:** two numbers that name a point on Earth, such as `28.61, 77.21`. Every map app shows them when you press and hold a place. India lies between latitude 6 and 38 north, and longitude 68 and 98 east.
- **Delivery area:** a part of India that admins name, such as "Delhi city", and what shoppers there read about delivery.
- **Part of an area:** one thing that an area covers: a whole state, a district, a list of pincodes, or a circle.
- **Circle:** a middle point, given by its latitude and longitude, and a radius, which is the distance from the middle to the edge.
- **Everywhere else:** the area at the end of the list, which answers for every pincode that no other area covers.
- **Rule:** what an area says: delivered in so many days (`IN_DAYS`), not delivered (`NOT_DELIVERED`), or not decided yet (`NOT_DECIDED`).
- **Cash on delivery (COD):** the shopper pays the courier in cash when the parcel arrives.
- **Haversine formula:** the usual way to measure the distance between two points along the round surface of the Earth, from their latitudes and longitudes.
- **Median:** the middle value of a list put in order, so that one value far away does not move it.
- **Preview:** what a change would do, shown before it is saved.
- **Version:** a number that grows with every change, so that two admins cannot overwrite each other without noticing.
- **Migration:** a file of SQL that changes the tables of the database once, when a new version of the shop starts.

## Why

The owner decided on 2026-12-21 ([decisions.md](../../platform/decisions.md), "Delivery areas and cash on delivery are set in admin"):

> "[cash] on delivery and areas should be configurable from admin, we should have a proper way of adding an area with lat long or with area coverage in best possible way"

#122 let admins speak for whole states only.
A shop in Uttar Pradesh delivers to its own city in a day or two, to the rest of the state in a few days, and to far islands perhaps not at all.
A state is too coarse for that, and cash on delivery needs the same care, because the courier carries the cash back.

The law holds the shop to every word of it.
The Consumer Protection (E-Commerce) Rules want delivery terms and payment methods shown before a purchase ([compliance.md](../../product/compliance.md), section 2).
So nothing here makes up a number or a promise: every day and every "cash on delivery" that a shopper reads, an admin chose.

## The change in one paragraph

Admins keep a list of delivery areas in an order that they choose.
Each area covers states, districts, pincodes, circles, or a mix, and says its rule, its days, and whether cash on delivery is offered.
For a pincode, the first area in the list that covers it answers, and "Everywhere else" answers when none does.
The answer is worked out from the areas each time, in one query, so no second copy can fall out of step.
Before a change is saved, the admin sees which pincodes it moves from which area to which.
A box "Check a pincode" names the area that answers for a pincode, and why.
A migration turns every state that an admin had decided under #122 into an area, so no answer changes.

## The tables

### `inventory.delivery_areas`

| Column | What it holds |
|---|---|
| `id` | A `uuid`, made by the database |
| `name` | 1 to 60 letters, such as "Delhi city". Unique without regard to case |
| `everywhere_else` | True for exactly one row, "Everywhere else" |
| `position` | Its place in the list. The smallest answers first. Empty for "Everywhere else", which always answers last |
| `rule` | `NOT_DECIDED`, `IN_DAYS` or `NOT_DELIVERED` |
| `fewest_days`, `most_days` | 1 to 30, the fewest first, only with `IN_DAYS` |
| `cash_on_delivery` | True only with `IN_DAYS` |
| `version` | Grows with every change of this area |

### `inventory.delivery_area_parts`

One row for each part.

| `kind` | Its columns |
|---|---|
| `STATE` | `state` |
| `DISTRICT` | `state` and `district`, as the directory names them after the import tidied them, such as "Lucknow" |
| `PINCODE` | `pincode` |
| `CIRCLE` | `latitude`, `longitude` and `radius_metres` |

### `inventory.delivery_area_list`

One row: the `version` of the order of the list, and the id of "Everywhere else".

### `inventory.states`

The 36 states and union territories, which the zones of #122 were.
A pincode, a part of kind `STATE` and a part of kind `DISTRICT` must name one of them.

### `inventory.pincodes`

As in #122, with a point: `latitude` and `longitude`, both or neither, with six decimals, inside India.

### What the database refuses itself

Our own code checks all of it first, so an admin reads what is wrong.
The database refuses the same, whatever the code does:

- days without `IN_DAYS`, `IN_DAYS` without days, and days outside 1 to 30 or in the wrong order;
- cash on delivery without `IN_DAYS`;
- a second "Everywhere else", a position for it, no position for any other area, two areas in one place, and a name that another area has;
- a part of "Everywhere else", a part with the columns of another kind, a state that is not one, a pincode that is not six digits, a district of more than 80 letters, and the same state, district or pincode twice in one area;
- a point outside India, and a radius outside 1 to 500 km.

The shop's database login, `pk_app`:

- may add, change and delete areas and their parts;
- may not change which area is "Everywhere else", and may not delete it, because the row of the list points at it;
- may change the version of the list, and never add or delete that row;
- may only read the states.

How the database keeps "Everywhere else" without parts: a part carries a column `of_everywhere_else` that must be false, and its foreign key points at the pair of the area's id and the area's `everywhere_else`.
So a part can only belong to an area whose `everywhere_else` is false.
Categories do the same for their two levels (#105).

## Which area answers for a pincode

1. The shop finds the pincode in the directory. When it is not there, the answer is "unknown pincode", as in #122.
2. It goes down the list of areas, from place 1.
3. The first area that covers the pincode answers. An area covers it when one of its parts does:
   - a state part, when the pincode is in that state;
   - a district part, when the pincode is in that district of that state;
   - a pincode part, when it names the pincode;
   - a circle, when the pincode has a point, and that point is no farther from the middle than the radius.
4. When no area covers it, "Everywhere else" answers.

The answer is the rule of that area, its days, and whether cash on delivery is offered:

```
GET /api/v1/delivery-estimate?pincode=226001
{ "pincode": "226001", "outcome": "IN_DAYS", "district": "Lucknow", "state": "UTTAR_PRADESH",
  "fewestDays": 2, "mostDays": 4, "cashOnDelivery": true }
```

`cashOnDelivery` is false with every outcome but `IN_DAYS`, and also there when the area has it off.
`InventoryApi.deliveryEstimate(Pincode)` gives the same `DeliveryEstimate`, with `cashOnDelivery`, so checkout (#134) and the page can never disagree.

It is one query, as in #122.
The list of areas is short, a few dozen at most, and the query finds the parts that cover the pincode through indexes.

### Inside a circle

- **The distance** is the haversine distance along the Earth, with the Earth's mean radius of 6,371,008.8 metres, in one SQL function, `inventory.metres_between`.
  It is a few metres off at most for any circle in India, much less than the size of a pincode.
- **The edge belongs to the circle.** The distance is rounded to the nearest metre, and a point is inside when that is no more than the radius. So "exactly on the edge" has one meaning that a test can check.
- **A quick test against a box first.** Before it measures, the function checks that the point lies in a box around the circle, a kilometre larger on each side, so most pincodes need no trigonometry.
- **A pincode without a point is never inside a circle.** The admin screen counts such pincodes, so that admins can add them by list.

### The point of a pincode

The directory gives a latitude and a longitude for most post offices, and one pincode has several.

- **The import keeps a point for each pincode:** the median of its post offices' latitudes, and the median of their longitudes, each on its own. With an even number, the middle two are averaged. Rounded to six decimals, which is about ten centimetres.
- **So one misplaced post office does not move it.** The rows of a pincode in the real directory sometimes hold a point in the wrong state.
- **Left out:** a field that is empty, `NA` or no number, and a point outside India (latitude 6 to 38, longitude 68 to 98). Such a row still counts for the district and the state.
- **A file that has no point for a pincode leaves the point that the shop has.** A file without the columns `latitude` and `longitude`, such as an older copy of the directory, changes no point at all. An import only adds what it knows, and never deletes, as in #122.
- **A pincode whose point moved counts as changed,** so the report and the audit entry say so. The same file twice still changes nothing.
- **The report ends with how many pincodes have no point,** when there are any: "1,312 pincodes have no point, so no circle covers them. Add them to an area by their pincodes."

## The order of the list

- **The first area that covers a pincode answers,** as in most shop software. So a small area above a big one wins for its own pincodes: "Lucknow city" above "Uttar Pradesh".
- **A new area goes where the admin says:** "First in the list" (chosen at the start, because a new area is usually meant to answer), or "Last, just above Everywhere else".
- **"Move up" and "Move down"** on each area save the new order at once. The list shows how many pincodes each area answers for, so an admin sees what a move did, and can undo it with the other button.
- **The order has a version of its own.** A move sends the whole new order with the version that the page showed, and is refused with 409 `concurrent_update` when another admin added, removed or moved an area in between. Adding an area needs no version, because it overwrites nothing.
- **"Everywhere else" cannot be moved, removed, renamed or given parts.** It starts as "not decided", as every zone did in #122.

## Seeing what an area does

### The list, `/admin/delivery-areas`

- A sentence that counts what shoppers read, such as "3 areas promise days. 1 area is not delivered to. Everywhere else is not decided yet."
- **The box "Check a pincode"** (below).
- **The areas in their order,** each with its place, its name as a link, what it covers ("2 states, 1 district, 14 pincodes and 1 circle"), how many pincodes it answers for, what shoppers read there as a badge with a word, "Cash on Delivery" as a badge where it is on, and "Move up" and "Move down".
  An area that covers pincodes that a higher area answers for says so: "41 more that it covers answer to areas higher in the list."
  "Everywhere else" stands last, with the words "Always last".
- **A link "Add an area".**
- **When some pincodes have no point:** "1,312 pincodes of the directory have no point, so no circle covers them."
- **When the shop knows no pincodes,** the sentence of #122 about the command `import-pincodes`.

It is a list, not a table, so it fits a phone of 360 pixels.

### An area, `/admin/delivery-areas/new` and `/admin/delivery-areas/{id}`

- **Name.**
- **What it covers,** in four parts, each optional, at least one needed:
  - **States:** a box to tick for each of the 36, with how many pincodes it has.
  - **Districts:** choose a state, then tick its districts, each with how many pincodes it has. The districts chosen in all states stand in a list above, each with "Remove".
  - **Pincodes:** a box to paste many at once, separated by spaces, commas or new lines.
  - **Circles:** "Middle point", which takes `28.61, 77.21` just as a map app copies it, and also `28.61° N, 77.21° E`, and "Radius in km", from 1 to 500. "Add a circle" adds another.
- **Delivery:** "Yes, in a number of days" with "Fewest days" and "Most days", "No, not yet", or "Not decided yet", as in #122.
- **"Offer Cash on Delivery here",** a box that can be ticked only with "Yes".
- **For a new area, where it stands:** "First, so that it answers before every other area" or "Last, just above Everywhere else".
- **"Show what changes"** asks for the preview. Then the preview stands below, and **"Save"** appears, or "Add the area" for a new one. A change of any field after that hides it again, so what is saved is always what was shown.
- **A mistake that the browser can see** stands at its field before anything is sent, in the same words as the API's: a name that is empty or too long, what is no pincode, a middle point outside India, a radius outside 1 to 500 km, and days that do not fit. The focus goes to the first such field.
- **For an area that exists,** how many pincodes it answers for, the first 100 of them, and "Delete the area".
- **"Everywhere else"** has no name, no parts and no preview: it moves no pincode, so it saves at once.

### The preview

A preview does the change in a transaction of the database, asks the same queries that a shopper's answer asks, before and after, and then undoes the transaction.
So it cannot disagree with what saving does, and nothing of it stays.

It says:

- **what moves,** such as "41 pincodes move from Everywhere else to Delhi city", with the first 5 of them;
- or "No pincode moves.";
- **how many pincodes the area would answer for;**
- **pincodes of the list that the directory does not have,** which answer nothing until an import brings them;
- **pincodes without a point in the districts that its circles reach,** with the first 20, so that admins can add them as pincodes.

It takes the same form and version as saving, and refuses the same mistakes.
Deleting an area asks a preview too, and the question before the delete names what moves.

### Check a pincode

`GET /api/v1/admin/inventory/delivery-areas/check?pincode=` names:

- the district, the state and the point of the pincode, or that the shop does not know it;
- the area that answers, and why: "its list of pincodes names it", "it covers the district Lucknow", "it covers Uttar Pradesh", "the pincode is 6.2 km from the middle of its circle of 15 km", or "no area covers it";
- what a shopper reads there, the same sentence as on the page of a product;
- the areas lower in the list that cover it too, in their order.

When one area covers a pincode in several ways, the reason is the most exact one: the pincode, then the district, then the state, then the nearest circle.

## Changes, versions and the audit log

| Change | Address | Version | Audit entry |
|---|---|---|---|
| Add an area | `POST /api/v1/admin/inventory/delivery-areas` | none | `DELIVERY_AREA_ADDED` |
| Change an area | `PUT .../delivery-areas/{id}?version=` | the area's | `DELIVERY_AREA_CHANGED`, with only what was different |
| Delete an area | `DELETE .../delivery-areas/{id}?version=` | the area's | `DELIVERY_AREA_REMOVED` |
| Change the order | `PUT .../delivery-areas/order?version=` | the list's | `DELIVERY_AREAS_REORDERED`, with the order before and after |

- **The subject** of each entry is the id of the area, and none for the order.
- **The fields** are `AREA_NAME`, `AREA_COVERS`, `DELIVERY_RULE`, `DELIVERY_DAYS`, `CASH_ON_DELIVERY` and `AREA_ORDER`.
  `AREA_COVERS` is a short description, such as "states GOA; districts UTTAR_PRADESH Lucknow; 14 pincodes: 226001, 226002, ...; circle 28.610000, 77.210000, 15000 m". A long list of pincodes is counted, and only its first 20 are named.
- **A save that changes nothing leaves no trace,** as everywhere in the shop: no new version, and no entry.
- **Two admins at once:** a change names the version that the admin saw, and is refused with 409 `concurrent_update` when somebody else saved in between. The form keeps what was typed.
- `DELIVERY_ZONE_CHANGED` stays in the list of actions, so the entries of #122 can still be read.

The other addresses:

| Address | What it gives |
|---|---|
| `GET .../delivery-areas` | The list in its order, with the version of the order, each area's counts, and the pincodes without a point |
| `GET .../delivery-areas/{id}` | One area with its parts and the first 100 pincodes that it answers for |
| `GET .../delivery-areas/places` | The states and their districts, as the directory has them, each with how many pincodes it has, for the form |
| `POST .../delivery-areas/preview` | The preview of a new area |
| `POST .../delivery-areas/{id}/preview?version=` | The preview of a change, or of the delete when the body has no form |
| `GET .../delivery-areas/check?pincode=` | Check a pincode |

`/api/v1/admin/inventory/delivery-zones` and its pages are gone, because the areas replace them.

### What a form may hold

| Field | Rule | When it breaks |
|---|---|---|
| Name | 1 to 60 letters, spaces at the ends taken away | 400 `validation_failed` on `name`; another area's name: 409 `area_name_taken` |
| What it covers | At least one part | 400 `area_covers_nothing` |
| States | Each one of the 36, at most once | 400 `validation_failed` |
| Districts | A state and a name of 1 to 80 letters, at most 1,000 | 400 `validation_failed` |
| Pincodes | Six digits, not beginning with 0, at most 20,000 | 400 `validation_failed` on `parts.pincodes` |
| Circles | Latitude 6 to 38 and longitude 68 to 98, at most six decimals; radius 1,000 to 500,000 metres; at most 20 | 400 `validation_failed` on the field |
| Days | As in #122 | 400 `days_do_not_fit` |
| Cash on delivery | Only with "Yes, in a number of days" | 400 `cash_needs_delivery` |
| "Everywhere else" | No name and no parts | 400 `everywhere_else_stays` |

The same state, district or pincode twice in one area counts once.
A request about areas may be up to 512 KB, so that a courier's list of 20,000 pincodes fits; every other request stays at 128 KB.
A district is not checked against the directory: an import may rename one later, and the area then shows that this part covers no pincode.

## From the zones of #122

The migration `V20261221080000__delivery_areas.sql`:

1. renames `delivery_zones` to `states`, keeps only its column `state`, and lets `pk_app` only read it, so the foreign key of the pincodes stays as it is;
2. makes "Everywhere else", not decided;
3. makes **one area for each state that an admin had decided,** named as the state is written, such as "Uttar Pradesh", with that state as its one part, and the same rule and days, in the order of the states' names;
4. adds the point to the pincodes.

**A state that nobody had decided becomes no area,** because "Everywhere else" answers for it with the same "not decided".
So no answer changes, and the list does not begin with 36 areas that say nothing.
The states never overlap, so their order changes no answer either.

A test proves it: it builds a database as #122 left it, gives one pincode to each of the 36 states and imports the sample, decides the states in every way, asks the estimate of #122 for every pincode, applies the migration, and asks the new estimate: every answer is the same.

## The page of a product

Under the sentence of the days, where the area has it on:

> Delivery to Lucknow, Uttar Pradesh in 2 to 4 days.
> Cash on Delivery is available.

Both stand in the one status region, so a screen reader says them together.
Nothing about cash on delivery shows before a pincode is checked, where the area has it off, or where the shop does not deliver.
The pincode is still kept nowhere.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two areas cover a pincode | The higher one answers. The check names both |
| An admin moves an area | The next answer for its pincodes follows the new order |
| A pincode in no area | "Everywhere else" answers |
| A pincode on the edge of a circle | Inside |
| A pincode without a point | No circle covers it. The list and the preview count such pincodes |
| A pincode of a list that the directory lacks | The preview names it. It answers nothing until an import brings it |
| A district that an import renamed | The part covers nothing, and the area page shows it |
| Cash on delivery with "No" or "Not decided" | Refused, and the box cannot be ticked |
| An area set to "No" while it offered cash | The form clears the box, and the save turns it off |
| Two admins change one area | One wins, the other gets 409 and keeps what they typed |
| Two admins move areas at once | The second gets 409 and sees the new order after a reload |
| Two admins add areas at once | Both are added, one after the other |
| An admin deletes an area that somebody just changed | 409: the delete names the version that the admin saw |
| A form changed after "Show what changes" | "Save" goes away until the preview is asked again |
| The preview finds nothing to move | "No pincode moves." |
| An import with a point that moved | The pincode counts as changed, and circles follow its new point at once |
| An import without points | No point changes |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-21), in [decisions.md](../../platform/decisions.md), "Delivery areas that admins add".
The owner's decision of the same day is the frame: areas and cash on delivery are set in admin.

1. **What an area is:** a name, its parts, the rule, the days, and cash on delivery, with a version and an audit entry for each change. As proposed.
2. **The kinds of parts:** states, districts, lists of pincodes and circles, mixed as needed. As proposed.
3. **No shapes drawn on a map, and no PostGIS.** The directory gives points, not borders, so a drawn shape would be no more exact than circles with districts and lists. As proposed.
4. **The first area in the list answers,** and "Everywhere else" comes last, fixed, starting as not decided. As proposed.
5. **The edge of a circle belongs to it,** measured to the nearest metre along the Earth.
6. **The point of a pincode is the median** of its post offices, without missing points and points outside India. A file without a point leaves the old one.
7. **A preview before every save of an area,** made by doing the change and undoing it, and "Check a pincode" with the reason.
8. **Worked out when asked, not stored.** As proposed.
9. **Only decided states become areas in the migration.** The ticket proposed all 36. The answers are the same either way, and 36 areas that repeat "Everywhere else" would only stand in the way.
10. **A new area goes first in the list, unless the admin chooses last.**
11. **Moves save at once,** with the version of the list, and the counts show what they did.
12. **Cash on delivery only where the area promises days,** and on the page of a product only after a pincode was checked.
13. **Limits:** names of 60 letters, 20,000 pincodes, 1,000 districts and 20 circles in one area, and circles of 1 to 500 km.

## What later tickets must do

- **#134 (E12-05, cash on delivery at checkout):** ask `InventoryApi.deliveryEstimate` and offer cash on delivery only when `cashOnDelivery` is true, then apply its own limits, such as the largest order. Those limits become settings in admin, by the owner's answer.
- **#132 (the delivery fee):** a fee for each area, if the owner wants one, is one more column of `delivery_areas`.
- **E17-01 (the page about shipping):** list the areas and their days from the same table, and name the directory's source and licence, as #122 says.
- **A map, later and only if wanted:** to pick the middle of a circle and see what it covers. OpenStreetMap's map is free with credit and needs no account; Google Maps would need a billing account of the owner.
