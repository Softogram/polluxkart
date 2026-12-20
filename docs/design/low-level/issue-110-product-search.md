# E09-06 Search

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/catalog/` and `web/`.**
Ticket: #110 (E09-06), part of epic #19.
Test plan: [../test/issue-110-product-search.md](../test/issue-110-product-search.md)

## Words used below

- **Version:** one thing that can be bought, such as the blue phone with 128 GB. The code calls it a SKU.
- **Model number:** what the maker calls a product, such as `SM-A566B/DS`. It stands on the box.
- **Generated column:** a column that the database fills in by itself from other columns of the same row.
- **Card:** one product as it stands in a list, with its picture, name and price.

## Why

Most people come to a shop like ours with one product in mind. They know its name, or they read the model number from the old device.
If the search does not find it, we lose the sale, although the product lies in the shop.

People do not type like a catalog. They write "one plus nord", "powerbank", "sma566b" and "samsnug".
The first version of the shop built a search pattern for its database out of what people typed. That was slow, and it let strangers write parts of our database commands ([audit](../../legacy/audit-2026-09.md), section 1.8).

## The change

```
/search?q=samsnug a56 ---> website ---> GET /api/v1/search?q=samsnug a56
                                             |
                                  which products have these words? none
                                             |
                                  which words did they mean? "samsung a56"
                                             |
                                  the list of #109, for these products only
```

| Part | What it does |
|---|---|
| `GET /api/v1/search?q=` | Finds products, and answers with the same list as a category: cards, filters with numbers, orders and pages |
| `/search` | The page with the results. Everything that was chosen stands in its address |
| `SearchBox` | The field with its button. The header takes it with #118. Until then it stands on `/search`, and on the page that says that an address does not exist |
| `ProductCard`, `ProductGrid`, `Pages` | One product, many of them side by side, and the way to the next page. Every list of the shop uses them |

### What the search looks at

The name, the brand, the model number, the category with the one around it, and of every version its code and its choices, such as "Blue" or "128 GB".
It does not read the description. A charger whose text says "also for the Galaxy A56" would stand among the phones.

### How words are compared

Everything is brought into one simple form first, both what is in the shop and what somebody types:

| Written | In the simple form |
|---|---|
| `WH-1000XM5` | `wh 1000 xm 5` |
| `SM-A566B/DS` | `sm a 566 b ds` |
| `128GB`, `128 GB` | `128 gb` |
| `Café` | `cafe` |

So it does not matter where somebody puts a hyphen, a space or an accent. Only small letters, digits and spaces are left, so nothing that a stranger types can mean something to the database.

Then a product fits when it has **every word** that was typed. One of these is enough for a word:

- **It begins a word of the product.** "gal" finds Galaxy, and "laxy" does not.
- **It is the same word for one or for many.** "cable" and "cables", "battery" and "batteries".
- **It fits together with its neighbour, or without its spaces.** "one plus" finds OnePlus, "power bank" finds a Powerbank, and "sma566b" finds the SM-A566B.

Small words such as "for", "the" and "with" are ignored, unless nothing else was typed.

### Which product comes first

1. What has exactly this name, model number or code.
2. What begins with it.
3. What has the words in its own name. A whole word counts more than a beginning, and a name more than a category.
4. The newest.

**What stands behind "for" is not the name of a product.** A "Case for Galaxy A56" is a case. So the phone comes before its cases, also when they are newer.
An admin can help: "Back cover for Galaxy A56" is a better name than "Galaxy A56 back cover".

### Spelling mistakes

Only when nothing fits. Who types "nord" never gets a "cord".

- A word that nobody in the shop knows is replaced by the nearest one that the shop has. One letter may be wrong, missing, too many, or have changed places with its neighbour. From eight letters on, there may be two such mistakes.
- **Numbers are never repaired.** Somebody who wants an A57 does not want an A56.
- The page says it: "Nothing fits “samsnug”, so these are the results for “samsung”."
- Only words of products on sale are known. So a correction never gives away what comes next month.

### Why not PostgreSQL's own search for texts?

PostgreSQL has one, and the [plan](../../services/catalog/README.md) named it. We tried it with names of electronics (2026-12-20):

| In the shop | Typed | Its own search | Ours |
|---|---|---|---|
| `SM-A566B/DS` | `a566b` | Found | Found |
| `SM-A566B/DS` | `sma566b` | Nothing | Found |
| `WH-1000XM5` | `wh1000xm5` | Nothing | Found |
| `128 GB` | `128gb` | Nothing | Found |
| `OnePlus Nord 5` | `one plus nord` | Nothing | Found |
| `Galaxy A56` | `gal` | Nothing, unless we add a sign for "begins with" | Found |

For spelling it offers a comparison by groups of three letters (`pg_trgm`). To that, "galaxy a56" and "galaxy a57" are far more alike (0.69) than "samsung" and "samsnug" (0.33). It would show the wrong phone before it forgives a swapped letter.

The comparison above is a short piece of code that we can read and test.

**It needs no second copy of the names.** The simple form stands in generated columns beside each name, code and choice. The database keeps them right, also when somebody changes a name with a command of their own. So nothing can be forgotten.

**How long it takes** (our laptop, 2026-12-20): about 60 ms with 7,600 products and 45,000 versions on sale, and a few milliseconds with some hundred. Every search reads all names once. With many more products a program made for searching would do better (#192).

**A search gives its connection back.** The program has ten connections to the database, and each question borrows one.
There is a way to read rows one by one that keeps the connection until somebody closes it. The first version of this search did that and closed nothing, so the shop stopped after ten misspelled searches. Our tests found it. The build refuses that way now, in the whole program (`BoundaryRule.ROWS_ARE_READ_AS_A_LIST`).

### The page

- **It works without JavaScript.** The search and the filters are forms that lead to the same page with another address. So the back button, a bookmark and a link on WhatsApp show the same results.
- **Prices in its address are in rupees,** because people type them: `minPrice=10000`.
- **Results are not kept for other visitors,** unlike the pages of products. What people type has no end, so it would push out of the website's memory what everybody needs. And the API hears whose search it is, so its limit for each visitor holds.
- **Search engines do not list it** (#74), because it exists in endless versions.

| Situation | What the page shows |
|---|---|
| Nothing was typed yet | The search box and the categories |
| Nothing was found | What was searched, a tip, and the categories |
| The filters leave nothing | Which filters they are, and "Clear filters" |
| The API has a problem | A sentence, "Try again" and the number for our support |

Categories have no pages before #112. Until then a category leads to a search for its name.
A product has no page before #113. Until then the name on a card is no link.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| `'`, `%`, `_`, `.*`, `\` and database commands | Are no letters, so they vanish. `'; DROP TABLE` looks for a product with "drop" and "table" |
| Only signs, or Hindi letters | Nothing is found. Names in the shop are in English |
| No text, or only spaces | The API answers 400 at `q`, and the page shows the search box |
| More than 100 letters | The box takes no more, and the page cuts a longer address. The API answers 400 |
| A draft, a product off sale, a version that is not sold | Is not found, also not by its code |
| A new name | Is found at once, and the old one no more |
| `spec=` in a search | Leaves nothing. Products of different kinds have no specification in common |
| An unknown order or a page 0 in the address | The page does not exist (404) |
| A country that does not exist in the address | Stands among the filters as it was typed |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Search". The owner can change them.

1. **Suggestions while typing?** Not yet. They need JavaScript on every page, and an answer within a moment for every letter.
2. **What does it look at?** See above. Also the category and the choices of a version, but not the description.
3. **Spelling mistakes?** Yes, when nothing else fits.
4. **The same filters as in a category?** Brand, category, price, country and the orders. Not the specifications.
5. **What when nothing is found?** The categories.
6. **Hindi?** Not at launch. Every name in the shop is in English.

## What later tickets must do

- **#118 (header):** put `SearchBox` into it, and take it off `/search` and the page for missing addresses.
- **#112 and #114 (lists of categories and brands):** use `ProductGrid` and `Pages`. On `/search`, the categories lead to their pages then.
- **#113 (the page of a product):** the name on a card becomes the link.
- **#182 (load test):** include the search, also with words that nobody knows.
