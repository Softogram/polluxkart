# Test plan: E09-06 Search

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #110 (E09-06).
Design: [../low-level/issue-110-product-search.md](../low-level/issue-110-product-search.md)

## The API (`make ci-api`)

T1 and T2 need no database. T3 goes through real HTTP with a real PostgreSQL. An admin enters seven products first, and their cases are newer than the phones.

| Id | Case | Expected |
|---|---|---|
| T1.1 | Nine texts, with hyphens, accents, capitals, small words and signs | Cut into words as the design says |
| T1.2 | Neighbours, and words for one and for many | Every way to write them is tried |
| T2.1 | Eight misspelled texts | The nearest known word. Of equals the more common one, then the alphabet |
| T2.2 | Beginnings, words for many, small words, numbers, short words, two mistakes in a short word | Stay as they are |
| T2.3 | How many mistakes lie between two words, in both directions | The number |
| T3.1 | **43 searches:** by name, brand, model number, code, choice and category, whole, cut off, together and apart | Exactly these products, in this order |
| T3.2 | Names that are alike, such as "Nord 5", "Nord 5 Pro" and "Nord CE 5", and a newer product that fits less | The exact name first, then its beginning, whole words before beginnings, and a name before a category |
| T3.3 | Six misspelled searches | The right product, and the answer says what was searched |
| T3.4 | Words that nobody can guess, and a phone with another number | Nothing, and no correction |
| T3.5 | Quotes, percent signs, backslashes, database commands, Hindi, emoji (14 cases) | Nothing, and the shop still has its products |
| T3.6 | Filters, numbers, orders and pages in a search | As in a list |
| T3.7 | A draft, a product off sale, a version that is not sold | Not found, also not through a correction |
| T3.8 | A brand gets a new name | Found at once by the new one, and not by the old one |
| T3.9 | Unusual names, read by the database and by the program | The same simple form |
| T3.10 | No text, only spaces, an invisible sign, 100 and 101 letters | Refused at `q`; taken; refused |
| T3.11 | Three searches with 7 and with about 300 products | As many questions to the database |
| T3.12 | Eleven searches in a row that find nothing, with ten connections to the database | Each gets its answer |
| T3.13 | Code that reads rows as a stream (`ServiceBoundariesTest`) | Refused by the build |
| T3.14 | Who may call it (`WhoMayCallWhatTest`) | Everybody |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T4.1 | A card with and without a discount, with one and with several prices | Every number as the API gave it |
| T4.2 | An address with every filter, and one that an advert added | The API gets the filters, with prices in paise. The fields show them, and the next page keeps them |
| T4.3 | A corrected search | Says both texts |
| T4.4 | Nothing typed, nothing found | Leads to the categories |
| T4.5 | Filters that leave nothing, also an unknown brand and country | Names them, and leads back to the search |
| T4.6 | The API has a problem; it does not understand the address | "Try again" with the number for support; not found |
| T4.7 | 500 letters; an emoji at the place where a long text is cut | 100 reach the API; the page opens |
| T4.8 | One product and 24 products | As many calls to the API |
| T4.9 | The search box; the first, a middle and the last page | It holds what was typed, at most 100 letters, and begins a search without filters. Only pages that exist are links |
| T4.10 | `/search` on the built website | Answers 200, has its own title, and asks search engines to stay out |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.

| Id | Case | Expected |
|---|---|---|
| T5.1 | A shopper types a model number, then a misspelled brand, then something that we do not sell | The product; the product with a note; the categories |
| T5.2 | They choose a filter that leaves nothing, and clear it | The results are back, and the address says what is chosen |
| T5.3 | They open an address that does not exist, and search there | The results |

We also used it in the running shop, with a keyboard alone.

## Not covered

- How good the order of the results is for a real shop with hundreds of products. Nobody can know that before the catalog is entered.

## Seen failing

92 mistakes were planted into the code one after another (2026-12-20): 48 in the API and 44 in the website. At first, 20 were not noticed. Each has a test now. The ones that shoppers would have met:

- Products that are not on sale yet were found.
- The category around a category was not searched.
- An exact match, a word that begins like the search, and whole words did not come first (four mistakes).
- "tables" would have become "cables", because the one of many was not known as the same word. Small words such as "with" and beginnings of words were corrected too.
- The form of the filters forgot the search, and the box forgot what was typed.
- Links led to a page before the first one and behind the last one.

Two more did not change anything. One showed a condition that was not needed, and it is gone. The other is about numbers, which are never corrected in any case.

Also found while testing, each reproduced by a test before it was repaired:

- After ten misspelled searches the whole shop answered 503, because each kept a connection to the database (T3.12).
- A text that is cut in the middle of an emoji made the page fail (T4.7).
