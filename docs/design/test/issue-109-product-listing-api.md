# Test plan: E09-05 Lists of products with filters

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #109 (E09-05).
Design: [../low-level/issue-109-product-listing-api.md](../low-level/issue-109-product-listing-api.md)

## How these run

All but T1.25 go through real HTTP with a real PostgreSQL (`make ci-api`). An admin enters four phones first, each through the API, and a stranger reads the lists.

| Id | Case | Expected |
|---|---|---|
| T1.1 | A list without a filter | The newest first, with the right page and totals |
| T1.2 | A card | Name, brand, country, picture, price, MRP and percentage, and no other field. So neither the GST rate nor the number of a version leaves the API |
| T1.3 | Each filter alone, two values of one, several together, and a wish that no single version fulfils (21 cases) | Exactly the products that fit |
| T1.4 | The price on a card, with a filter by colour and by price | That of the versions that fit |
| T1.5 | The picture on a card, with and without a colour | The blue phone in blue |
| T1.6 | What a list offers | Brands by name, countries by their English names, choices in the order of the admin, numbers by size |
| T1.7 | **With nine sets of filters, choose everything that the shop has, one after the other** | Each number is what one sees afterwards. What leads to nothing is not offered |
| T1.8 | A choice that leads to nothing, but is chosen | Stays with 0 |
| T1.9 | Every order | As the design says, and China before Switzerland although CH comes before CN |
| T1.10 | 34 products with one price and one date, on pages of seven, in every order | Each product once |
| T1.11 | A draft, a product off sale, a version that is not sold, a brand with nothing on sale | Nowhere, also not in the numbers, and the brand is not named |
| T1.12 | The list of a brand, and of a category with another one inside | The same answer; both levels |
| T1.13 | A category or brand that is unknown or empty | 404 |
| T1.14 | Quotes, percent signs, backslashes, Hindi letters, a number with a billion digits (17 cases) | An empty list, and the shop still has its products |
| T1.15 | Empty values, unknown names, invisible signs | No filter |
| T1.16 | An unknown order, pages and sizes out of range, prices that are no numbers, a specification without a value (12 cases) | 400 `validation_failed` at that field |
| T1.17 | 50 and 51 values, 100 and 101 letters | Taken, refused |
| T1.18 | The same filters in another order | The same answer |
| T1.19 | Three lists with at most 4 and with 300 products, 100 on a page | As many questions to the database |
| T1.20 | A phone with two blue versions | Counts once |
| T1.21 | Two versions with different prices and MRPs | The card shows the MRP that belongs to its price |
| T1.22 | A specification that the admin did not mark as a filter | Is not offered, and filters for nothing |
| T1.23 | Who may call the two addresses (`WhoMayCallWhatTest`) | Everybody |
| T1.24 | The description of the API, and the types of the website | Fit the code |
| T1.25 | The website's client asks with two brands, and with a colour that has a comma (`catalog.test.ts`, `make ci-web`) | Two parameters `brand`, and the colour as one value. The API reads exactly this (T1.3) |

We also used it in the running shop, with the address in a browser.

## Seen failing

52 mistakes were planted into the code one after another (2026-12-20). At first, three were not noticed. Each has a test now:

- A specification that is no filter could be used as one (T1.22).
- A phone counted once for each of its versions, so "128 GB (2)" was one phone (T1.20).
- A card showed the MRP of another version, so it promised a wrong discount (T1.21).
