# E09-01 Categories and their specifications

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/catalog/` and `web/src/app/admin/categories/`.**
Ticket: #105 (E09-01), part of epic #19.
Test plan: [../test/issue-105-categories-spec-fields.md](../test/issue-105-categories-spec-fields.md)

## Words used below

- **Specification field:** one fact about every product of a category, such as the size of the display of a phone.
- **Version of a product:** one that is sold on its own, with its own price and stock, such as "128 GB, black". Shops call it a variant.
- **Slug:** the readable last part of a web address, such as `phones` in `/c/phones`.
- **HSN code:** the number that GST, the Indian tax on sales, has for a kind of product. It has 4, 6 or 8 digits.

## Why

Everything that a shopper reads, filters and compares later hangs on these fields. In the first version, specifications were free text, so one phone had "6.1 inch" and the next "6.1 in", and no filter could work.

## The change

An admin adds categories, and for each category what is known about its products.

### A category

| Field | Rule |
|---|---|
| Name | 1 to 60 characters. At least one letter from A to Z or a digit, for the web address |
| Inside another category | Optional. Two levels, and not more |
| HSN code | Optional. New products begin with it |
| GST rate | Optional, 0 to 40 percent, with up to two decimals. New products begin with it. Stored in hundredths of a percent |

### A specification field

| Field | Rule |
|---|---|
| Name | 1 to 60 characters, once in each category |
| Heading | Fields with the same heading stand together, such as "Display" |
| What it is | A text, a number, yes or no, or one of a list. Never changes afterwards |
| Unit | Only for a number, such as GB |
| The list | Only for "one of a list": 1 to 50 different answers, in the order that shoppers see |
| Filter | Not for a text: two products rarely have the same one |
| Compare | For all |
| Versions | Only for "one of a list" |

The fields have an order, which shoppers see too. "Move up" changes it.

The slug of a category and the key of a field are made from the first name, and never change. They stand in web addresses: `/c/phones?display-size=6.1`.

### Where each rule is checked

The database checks the rules of the tables too, so a mistake in our code cannot store a fifth kind of field or a third level.
For the two levels, each row says in a computed column whether it is at the top, and a parent must be a row that says so.
Only one rule stands in our code alone: that each line of a list is different.

### When two admins work at the same time

Each category and each field has a version, a number that goes up with every change.
The page sends the version that it shows (`?version=3`).
When the newest one is another, somebody else has saved in between, and the API refuses with 409 `concurrent_update`.
Without this, the second admin would bring back an old GST rate without knowing it, and new products would begin with it.

### The addresses of the API

| Address | What it does | For |
|---|---|---|
| `GET /api/v1/categories` | The categories with those inside them, in alphabetical order | Everybody |
| `GET`, `POST` `/api/v1/admin/catalog/categories` | All of them, or a new one | Admins |
| `GET`, `PUT`, `DELETE` `.../categories/{id}` | One with its fields, change it as a whole (with its version), delete it | Admins |
| `POST .../categories/{id}/fields` | A new field, as the last one | Admins |
| `PUT`, `DELETE` `.../fields/{field}` | Change it as a whole (with its version), delete it | Admins |
| `POST .../fields/{field}/move-up` | One place up | Admins |

### Written down for later

Each change makes one entry in the audit log: who did it, and each value before and after. A change that changes nothing makes none, and neither does another order.

### On the website

Every admin page has the same frame now, with the areas of the admin at the top, and is built on the server like the pages of an account. `/admin/categories` shows the categories. One page adds a category, one changes it and lists its fields, and one adds or changes a field.
The form of a field asks only for what fits its kind. The words are for somebody who is not technical: "Filter products by it", and not "filterable".

## A suggestion for phones

The shop starts empty. These fields would be a good begin for phones, and somebody who sells them knows better:

| Heading | Fields |
|---|---|
| Display | Display size (number, inches, filter, compare), display type (one of a list, compare) |
| Performance | Processor (text, compare), RAM (number, GB, filter, compare), storage (one of a list, versions, filter) |
| Camera | Main camera (number, MP, compare) |
| Battery | Battery (number, mAh, compare) |
| Body | Colour (one of a list, versions, filter), weight (number, g, compare) |

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two admins add the same category at the same moment | The second one reads "There is such a category already" |
| Two admins change the same category or field | The second one reads "Somebody changed this at the same time", and what they typed stays on the page |
| Two categories move into each other at the same moment | One moves, and the other is refused |
| A name in Hindi letters only | Refused with an explanation, because no web address can be made from it. "Phones (फ़ोन)" works |
| A category with others inside it is deleted | Refused. With fields only, they go with it |
| An empty line in the list of answers | It is left out |
| A shopper opens an admin page, or an admin opens one with an address that is not complete | "We could not find this page" |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How the catalog is arranged". The owner can change them.

1. **Which categories at the start?** The owner enters them in the admin area.
2. **How deep?** Two levels.
3. **Which fields for each category?** Entered in the admin area too. The table above is a suggestion.
4. **Which of them filter, compare and make versions?** Each field says so itself.
5. **HSN code and GST rate for a category?** Yes, both optional.
6. **Picture or icon?** Not at launch.
7. **Hide or delete?** Delete, and only when nothing belongs to it. Renaming keeps the web address, so nothing needs to lead from an old one to a new one.
8. **What happens to the values of products when a field changes?** They stay. The kind never changes. From E09-03 on, a field with values cannot be deleted, and an answer that a product uses cannot leave the list.

## What later tickets must do

- **E09-03 (#107, products):** refuse to delete a category with products, a field with values, or an answer in use, and say how many products there are. Show shoppers only categories with a published product. Report changes to the website, so that its copies are renewed.
- **E09-05, E09-08 and E09-09 (filters, specifications, compare):** read the fields from here, in their order.
- **E09-14 (#118, header):** the menu shows `GET /api/v1/categories`.
- **Every admin page:** use `AdminFrame`, and add its area to `AREAS`.
