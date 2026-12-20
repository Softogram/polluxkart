# E09-02 Brands

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/catalog/` and `web/src/app/admin/brands/`.**
Ticket: #106 (E09-02), part of epic #19.
Test plan: [../test/issue-106-brands.md](../test/issue-106-brands.md)

## Words used below

- **Slug:** the readable last part of a web address, such as `oneplus` in `/brands/oneplus`.

## Why

Shoppers look for a brand, filter by it, and compare brands.
In the first version a brand was a text on each product, so "Samsung" and "SAMSUNG" were two of them.

## The change

A brand is a name and a slug, and nothing else.
An admin adds, renames and deletes them.

- The name has 1 to 60 characters, and is shown exactly as it was typed, such as "boAt" or "realme".
- The slug is made from the first name and never changes, as for a category (#105).
- No two brands have the same slug, or the same name in other letters. "OnePlus" and "ONEPLUS" are one brand.

### Why the name is unique too, and not only the slug

The slug stays when a brand is renamed.
So "Samsung" could get the name "ONEPLUS", and its slug `samsung` would still be different from `oneplus`.
Shoppers would then see OnePlus twice in the filter, each time with half of the products.

### Where each rule is checked

The database checks all of them: the form of the slug, the length of the name, and that both are unique.
Our code does not ask first whether a name is free, because another admin could take it a moment later.
It tries to save, and turns the refusal of the database into 409 `brand_exists`.

### When two admins work at the same time

Each brand has a version, a number that goes up with every change, as a category has.
The page sends the version that it shows (`?version=3`).
When the newest one is another, the API refuses with 409 `concurrent_update`, and what was typed stays on the page.

### The addresses of the API

| Address | What it does | For |
|---|---|---|
| `GET /api/v1/brands` | All brands in alphabetical order | Everybody |
| `GET /api/v1/brands/{slug}` | One of them | Everybody |
| `GET`, `POST` `/api/v1/admin/catalog/brands` | All of them, or a new one | Admins |
| `PUT`, `DELETE` `/api/v1/admin/catalog/brands/{id}` | Rename it (with its version), or delete it | Admins |

The lists come in one piece, without pages, because we expect dozens of brands and not thousands.

Each change makes one entry in the audit log, with the name before and after. A change that changes nothing makes none.

### On the website

`/admin/brands` lists them, with one page to add a brand and one to rename or delete it.
Categories and brands share `DeleteButton`, which asks first, and says why when something cannot be deleted.

In the API they share two small parts: `AdminLog` writes what an admin did into the audit log, and `Versions` refuses a save from an old page.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| Two admins add the same brand at the same moment | The second one reads "There is a brand with this name or web address already" |
| A brand gets the name of another one, also in other letters | Refused in the same way. A brand can get its own name in other letters, such as "boAt" for "Boat" |
| "OnePlus" is now called "One+ India", and somebody adds "OnePlus" | Refused, because `/brands/oneplus` still leads to the first one |
| Two admins rename the same brand, or one saves from an old page | The second one reads "Somebody changed this at the same time", and what they typed stays |
| Two brands really have the same name | The second one needs another name, such as "Apollo Audio". Their web addresses must differ |
| A name without a letter from A to Z or a digit | Refused with an explanation, because no web address can be made from it |
| Somebody deletes or renames a brand that another admin has deleted | "This brand does not exist any more" |
| The address of a brand that does not exist, in the admin area | "We could not find this page" |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "What a brand is". The owner can change them.

1. **A logo and a description?** No. A logo belongs to the brand, and showing it can need their permission.
2. **Brands without products on sale?** Shoppers do not see them. This comes with the products (#107). Until then the public list shows all.
3. **Delete or only rename?** A brand can be deleted as long as no product has it (#107). Renaming keeps the web address, so nothing needs to lead from an old one to a new one.
4. **Capital letters?** Shown as typed, and the same name in other letters is refused.

## What later tickets must do

- **E09-03 (#107, products):** refuse to delete a brand that a product has. Show shoppers only brands with a published product. Report changes to the website. Use `Versions` and `AdminLog` for products too.
- **E09-10 (#114, brand pages):** read the name with `GET /api/v1/brands/{slug}`.
