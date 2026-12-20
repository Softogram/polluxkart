# E09-03 Products and their versions

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/catalog/` and `web/src/app/admin/products/`.**
Ticket: #107 (E09-03), part of epic #19.
Test plan: [../test/issue-107-products-skus-admin.md](../test/issue-107-products-skus-admin.md)

## Words used below

- **Product:** what a shopper reads about, such as "Galaxy A56".
- **Version, or SKU (stock keeping unit):** what a shopper buys, such as the black one with 128 GB. It has its own price and, from E10-01 on, its own stock. The admin pages say "version", and the code says `Sku`.
- **MRP (Maximum Retail Price):** the price that is printed on the box. Nobody may sell above it.
- **HSN code and GST rate:** the tax number of a kind of product, and how much of the price is tax.
- **Country code:** the two letters that stand for a country everywhere in the world, such as `IN` (the standard ISO 3166).
- **Paisa:** a hundredth of a rupee. Every amount is a whole number of paise, so nothing is ever rounded by accident.

## Why

Everything that a shopper sees, and everything that an order writes down, begins here.

The first version had a closed issue named "Admin - product description format issue", without any details. Its code shows what must have happened: the admin typed several lines into a large field, and the page of the product put all of them into one paragraph. Line breaks and lists ran together.

## The change

### The life of a product

```
draft ---> on sale <---> not sold any more
  |
  +--> deleted
```

- **A draft** is seen only by admins. Anything may be missing, except the name, the category and the brand.
- **On sale** needs an HSN code, a GST rate, the country where it was made, the manufacturer or importer, and at least one version that is sold. The page says what is missing. While a product is on sale, nothing of this can be taken away.
- **What the law asks for, and where it comes from,** stands in [compliance.md](../../product/compliance.md), section 3. The country is chosen from a list and not typed, because shoppers must be able to filter imported goods by it.
- **A brand has each name once,** in any letters. The web address alone would not guard this, because it stays when the name changes.
- **Once shoppers have seen it, it is never deleted,** because an order may name it. So the catalog never has to ask the orders, which the rules for our services forbid. It can be taken off sale, and put on sale again.

### The description

| What the admin types | What shoppers see |
|---|---|
| An empty line | A new paragraph |
| A new line | A new line |
| `- 5G` | An entry of a list |
| `# In the box` | A heading |
| `**fast**` | Bold words |

This is a small part of Markdown, a common way to write with plain signs. The text is stored as it was typed. The website draws each part itself, and everything else is text, so `<script>` is shown as these letters and never runs.
The admin sees the result below the field while typing. The preview and the page of the product use the same code.

### Versions

A category says which of its specifications make versions, such as the colour (#105). A version has exactly one choice for each of them. Two versions of a product never have the same choices. A product of a category without any has one version.

### Two admins at once

Each product has a number that goes up with each change, also with a change of a version or a specification. A form sends the number that it was opened with. If it is not the current one, the change is refused: "Somebody changed this at the same time." The product is locked while a change is saved, so two changes at the same moment cannot both pass.
Each form has a page of its own, so its number always belongs to what the page shows.
A save that changes nothing leaves no trace: the number stays, the audit log gets no entry, and the website hears nothing.

### The website hears about it

The website keeps copies of what the API says (#72). When something changes that shoppers see, the API reports which copies are old: those of the product, of its category, of the one above it, of its brand, of the search and of the front page. After a move to another category, both are reported. Another name of a category, a brand or a specification is reported too, and another order of the specifications.
The report is an event that is stored together with the change (#68). If the website does not answer, it is sent again later. Two settings say where the website is, and the secret that it expects. The test of the whole shop asks the database afterwards whether every report has arrived, so a wrong address or secret in [compose.yml](../../../infra/compose/compose.yml) is noticed.

### The addresses of the API

All begin with `/api/v1/admin/catalog/products` and are for admins.

| Address | What it does |
|---|---|
| `GET` | A page of the list. `text` (a part of the name or model number, or the whole code of a version), `status`, `category`, `brand`, `page`, `size` |
| `POST` | A new draft |
| `GET`, `PUT`, `DELETE` `/{id}` | One with all that belongs to it, change it, delete a draft |
| `PUT /{id}/specifications` | All that is known, in place of what was known |
| `POST /{id}/skus`, `PUT`, `DELETE` `/{id}/skus/{sku}` | The versions |
| `POST /{id}/publish`, `POST /{id}/archive` | Put it on sale, take it off |

Every change takes `?version=`, the number from above.

### What changes for categories and brands

- One with products cannot be deleted, and neither can a specification with values.
- An answer from a list that a product has stays in the list.
- Shoppers see only categories and brands with something on sale.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A price above the MRP, or of zero | Refused at the field. The database refuses it too |
| A price with one zero too few | When shoppers see the product already, a question names the old and the new price |
| A product moves to another category | Only while nothing is known from the old one. Its values would fit nowhere |
| A category gets another specification that makes versions | The versions that exist stay as they are. The next change of one asks for the choice |
| The website is gone while a price changes | The price is saved. The report is sent again until it arrives, and after five minutes the copies are old anyway |
| Two brands have a product with the same name | Both web addresses begin with the brand |
| Two admins give two products the same name or code at the same moment | One is saved, and the other admin is told that it exists |
| Text that is longer than the field allows | Refused at the field. The database has the same limits |
| `%` or `_` in the search | Looked for as they are |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How products are entered". The owner can change them.

1. **Formatting of the description?** Paragraphs, lists, headings and bold words. No links and no tables: the specifications are the table.
2. **What went wrong in the first version?** See "Why".
3. **A preview?** Yes, while typing.
4. **What else before it can be sold?** One version with a price. A picture too, from E09-04 (#108) on. Not the warranty or the specifications.
5. **Several categories for one product?** One.
6. **Codes typed or made?** Typed, because they are the shop's own numbers. Small letters become capital letters.
7. **Warranty?** A number of months, or nothing.
8. **Does a new price need a confirmation?** Yes, with the old and the new one, when shoppers see the product already. Then it counts at once.
9. **Many products from a spreadsheet?** Not at launch.

## What later tickets must do

- **E09-04 (#108, pictures):** done. A product needs one before it can be on sale. Like the version with a price, this is a rule of the code only, because a rule of the database sees one row of one table.
- **E09-05 and E09-08 (#109, #112):** the lists need a filter by country of origin, and a way to sort by it. This is a law for imported goods, see [compliance.md](../../product/compliance.md), section 3. `country_of_origin` has only country codes for this.
- **E09-05 and E09-09 (#109, #113):** the lists and the page of a product, with `Description` and `countryName`. The API computes the discount beside the MRP and rounds it down.
- **E09-09 (#113):** the page shows all that the table in compliance.md names. Settle how many pieces are in a box, such as four batteries.
- **E10-01 (#119, stock):** the stock belongs to the id of a version, which stays the same when its code changes.
- **E12 (orders):** copy what was sold into the order, with name, code, price, MRP, HSN code and GST rate.
- **E18-03 (#177, alarms):** `event_given_up` with the listener `catalog.tell_website` means that shoppers may see an old price for five minutes.
