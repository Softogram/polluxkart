# E09-05 Lists of products with filters

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `api/catalog/`.**
Ticket: #109 (E09-05), part of epic #19.
Test plan: [../test/issue-109-product-listing-api.md](../test/issue-109-product-listing-api.md)

## Words used below

- **Filter:** what a shopper chooses to see less, such as "Samsung" or "128 GB".
- **Version:** one thing that can be bought, such as the blue phone with 128 GB. The code calls it a SKU.
- **Card:** one product as it stands in a list, with its picture, name and price.
- **MRP:** the highest price that the law allows for a product.
- **Paise:** one hundredth of a rupee.
- **Slug:** the last part of a web address, such as `samsung`.

## Why

A shopper who looks for a phone below ₹20,000 with 5G must not read two hundred names.
The law asks for one filter too: imported goods must be found by the country where they were made ([compliance.md](../../product/compliance.md), section 3).

Two things go wrong in many shops, and must not here:

- **The number beside a filter is wrong.** It says "Blue (12)", and then there are seven.
- **The list becomes slower with each new product,** because the program asks the database again for every card.

## The change

| Address | What it lists |
|---|---|
| `GET /api/v1/categories/{slug}/products` | What is on sale in a category, and in the categories inside it |
| `GET /api/v1/brands/{slug}/products` | What is on sale of a brand |

Both take the same filters and give the same answer. The search (#110) will give it too, so the website needs only one list.

### What stands behind the question mark

The website will use the same names in the addresses of its pages. Only the price stands there in rupees, because people read and type it.

| Name | Example | Can be there several times |
|---|---|---|
| `brand` | `brand=samsung` | Yes |
| `category` | `category=headphones` | Yes |
| `country` | `country=IN` | Yes |
| `spec` | `spec=colour:Blue`, `spec=5g:true`, `spec=display-size:6.1` | Yes |
| `minPricePaise`, `maxPricePaise` | `maxPricePaise=2000000` for ₹20,000 | No |
| `sort` | `newest`, `price_asc`, `price_desc`, `country` | No |
| `page`, `size` | `page=2`. A page has 24 products, and at most 100 | No |

All specifications share the one name `spec`, because an admin could call a specification "Size" or "Brand". Then `size=` would mean two things.

### Which products are left

- **Two choices of one filter mean "one or the other".** Samsung and OnePlus show both.
- **Different filters must all be true.** Samsung, OnePlus and 128 GB show what either brand has with 128 GB.
- **They must be true for one and the same version.** A phone that comes in blue with 128 GB and in black with 256 GB is not found by somebody who wants blue with 256 GB. Nobody could buy that.

### The number beside a choice

**It is what a shopper sees after choosing it.**
So the filter that the choice belongs to does not count. Who has chosen Samsung still reads "OnePlus (7)", because seven are there if they choose OnePlus instead.

- A choice that leads to nothing is left out.
- What was chosen stays, also with 0, so that it can be taken back.
- A brand of which nothing is on sale is never named, whatever somebody types into the address. Nobody learns from us what comes next month.

The answer also has the lowest and the highest price that the other filters leave.

### A card

It has the name, the brand, the country, a picture, the price, the MRP and how many percent less that is.

- **The price is the lowest of the versions that fit the filters.** `severalPrices` says that another one costs more, and then the website writes "from ₹28,000".
- **The MRP is that of the same version.** The percentage is rounded down, so we never promise more than there is.
- **The picture is the first one,** or the one of a chosen colour. Who looks for blue phones sees them in blue.

### How the database does it

One note is made for every version on sale in the list: which filters does it miss?

| Version | Misses |
|---|---|
| Galaxy, blue, 128 GB | nothing |
| Galaxy, black, 128 GB | colour |
| Nord, blue, 128 GB | brand |
| Nord, black, 256 GB | brand, colour, storage |

Everything else follows from these notes.
A product is in the list when one of its versions misses nothing.
"OnePlus" counts the products with a version that misses nothing or only the brand. Here that is the Nord.

So one look at the versions is enough for every number, and the numbers cannot differ from the list.
The program asks the database the same few questions for 3 products and for 300: what is the category, which specifications has it, how many fit, which are on this page, which choices are there, and where are the pictures.

**How long it takes,** for a whole answer on our laptop (2026-12-20):

| Phones in the category | Time |
|---|---|
| 300 | about 12 ms |
| 5,000 | about 110 ms |

With many more than that, a program made for searching would do better. That is [planned for about 5,000 versions](../high-level/service-boundaries.md), and not now (#192).

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| A category or brand that does not exist, or has nothing on sale | 404 `category_not_found` or `brand_not_found` |
| A brand, country, colour or specification that nobody has | An empty list, and no error. A link from last year still opens a page |
| `brand=` without a value | Is no filter. A form sends this when nothing was chosen |
| `spec=blue`, an unknown `sort`, `size=101`, a price that is no number | 400 `validation_failed`, with the name of the field |
| More than 50 values for one filter, or a very long one | 400 `validation_failed` |
| A colour with a comma, such as "Black, matte" | Is one value |
| Quotes, percent signs and backslashes | Are letters like all others. They never reach the database as part of a command |
| Two products that cost the same | The newer one first, then by their id, so no product stands on two pages |
| A page behind the last one | Is empty, and the total is still right |
| The same filters in another order | The same answer |
| A version that is not sold any more | Counts nowhere, neither for the price nor for a colour |

## Questions on the ticket, and how they were settled

Delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "Lists of products". The owner can change them.

1. **How many on one page?** 24. This divides well into rows of two, three and four.
2. **Which orders, and which first?** The newest first, also by price and by country. None by "popularity", because we have no sales to count yet.
3. **Which price on the card?** The lowest one that fits the filters, with "from" when there are others.
4. **Products that are out of stock?** They stay. The stock comes with #119, and that ticket marks them.
5. **Two brands and one memory size?** Either brand, with that size.
6. **A choice that leads to nothing?** It is left out, unless it is chosen.
7. **Does a category show what stands inside it?** Yes.

## What later tickets must do

- **#110 (search):** a scope of its own in `Offers`, and an order by how well a product fits. The rest is here.
- **#112 and #114 (the pages):** filters with the names above. The law needs the filter by country and the order by country on both. The website shows countries with `countryName`. The numbers of a specification have a unit, and "true" and "false" need words.
- **#112:** a card has no specifications yet. If it should show two or three, such as the size of the display, the answer needs one more field.
- **#119 (stock):** what is out of stock is marked.
- **#182 (load test):** include this address, with filters.
