# Test plan: E09-03 Products and their versions

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #107 (E09-03).
Design: [../low-level/issue-107-products-skus-admin.md](../low-level/issue-107-products-skus-admin.md)

## How these run

T1 goes through real HTTP with a real PostgreSQL (`make ci-api`). T2 tests the website with a stand-in for the API (`make ci-web`). T3 runs the whole shop in real browsers (`make ci-e2e`).

| Id | Case | Expected |
|---|---|---|
| T1.1 | A new product, read again | As it was entered, a draft, and its web address names the brand once |
| T1.2 | Another name; a second product with the same address | The address stays; 409 `product_exists` |
| T1.3 | HSN code, GST rate, warranty or country that cannot be, a text that is one letter too long, for a new product and for a change | 400 at the field, and nothing is saved |
| T1.4 | A price of zero, or above the MRP, for a new version and for a change | 400, and the old price stays |
| T1.5 | The same code twice in the shop, also in small letters | 409 `sku_code_exists` |
| T1.6 | Versions without a choice, with a wrong one, with the same one | Refused |
| T1.7 | Values of each kind, and values that do not fit | Back in the order of the fields; 400 `spec_value_wrong` |
| T1.8 | Put a product on sale with something missing, and take something away while it is on sale | 409 `product_incomplete`, and the answer names all that is missing |
| T1.9 | Delete a draft, and a product that shoppers have seen | Gone with all that belongs to it; 409 `product_was_shown` |
| T1.10 | Two changes at the same moment, ten times; every kind of change with an old number | One 204 and one 409 each time; 409 `concurrent_update`, and what the other admin saved stays |
| T1.11 | Another category, with and without specifications | Refused, then allowed |
| T1.12 | The list with each filter, page by page, and with signs that mean something in SQL | The right products |
| T1.13 | Delete a category, a brand or a specification that a product has; take its answer from the list | 409 |
| T1.14 | What shoppers see of categories and brands | Only those with something on sale |
| T1.15 | The audit log | One entry for each change, with the values before and after, and none where nothing changed |
| T1.16 | The report to the website: after a change that shoppers see, after one that they do not see, after a move, while the website is gone | The right copies, with the secret; nothing; both categories; sent again later |
| T1.17 | Every address as a stranger, a shopper, and an admin without a code | Refused (the test of #100) |
| T1.18 | The name of another product of the brand, for a new product and for a change; the name of another brand's product | 409 `product_exists`; allowed |
| T1.19 | The same new product, the same new name and the same new code at the same moment, ten times each | One is saved and one gets 409 each time |
| T1.20 | Delete a category or a brand while a product for it is added, and take an answer from a list while a version gets it, ten times each | Either the one or the other, and never a product without its category |
| T1.21 | Each rule of the four tables, with a change sent straight to the database (41 cases) | Refused, and by that rule |
| T1.22 | A save that changes nothing | The number stays, and neither the audit log nor the website hears of it |
| T1.23 | The two new settings, missing, empty or wrong | The API does not start, and names the setting |
| T2.1 | The description with every sign, and with `<script>` | Drawn as designed, and shown as text |
| T2.2 | Amounts with commas, with paise, and those that are none | Not a paisa is lost |
| T2.3 | Each form: new, change, a mistake from the API | Sends the number of the product, and the mistake stands at its field |
| T2.4 | Another price, on sale and as a draft | A question that names both, and no question |
| T2.5 | Each page is built on the server | Its own title, and "not found" for a product that does not exist |
| T2.6 | The list of countries | All 249 once, each with a name, and India first |
| T3.1 | An admin enters a product with two versions, puts it on sale and changes a price | It works on a phone, an iPhone and a laptop. axe, a program that looks for barriers for people with a disability, finds nothing on the way |
| T3.2 | The same shop afterwards: did the website answer every report of the API? | Every one has arrived |

## Seen failing

We planted 89 mistakes one by one, 68 in the API and 21 in the website, such as leaving out the lock of a product, letting drafts into the lists for shoppers, or rounding a price down.
The tests noticed 87 of them.
Two went unnoticed at first, and the tests now look at them:

- a text that came together with a yes or no, and a question of yes or no without an answer (`ProductsTest.aValueFitsTheKindOfItsField`),
- the box "Sell this version" without its tick (`SkuForm.test.tsx`).

Real faults that the tests found while we built it:

- An admin who emptied a required field of a product on sale got "something went wrong on our side". The database had refused it before our own rule could say what is missing.
- The links in the list of products were too low for a thumb.
- The test of the brands' page failed or passed by where the mouse had clicked last, because a button that came to lie under it showed its hover colour. The mouse now moves away before we look.
