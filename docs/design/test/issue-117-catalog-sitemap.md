# Test plan: E09-13 Sitemap of products, categories and brands

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #117 (E09-13).
Design: [../low-level/issue-117-catalog-sitemap.md](../low-level/issue-117-catalog-sitemap.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | Three products, not added from A to Z | Their slugs from A to Z, and no next part |
| T1.2 | A draft, and a product that is not sold any more | They are not there |
| T1.3 | An empty shop | An empty list, and no next part |
| T1.4 | A new product between two parts | Nothing is missing, and nothing comes twice |
| T1.5 | The product at the end of a part leaves the shop | The next part begins behind it all the same |
| T1.6 | Ten products in parts of 1, 2, 5, 10, 11 and 1000 | All ten, each once, and no empty part |
| T1.7 | One part | One query |
| T1.8 | A size of 0, of 1001, or a word, and a cursor that no product can have | 400 `validation_failed` |
| T1.9 | Nobody is signed in | The address is open |
| T1.10 | 1003 products, and no size is asked | A part of 1000, then one of 3 |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Categories with others inside them, brands and products | One entry for each, with the address of the shop in front |
| T2.2 | Staging | Its own address in front |
| T2.3 | 2500 products | One question after another, and all 2500 |
| T2.4 | Nothing on sale | Our own two pages |
| T2.5 | Any of the three answers fails | No list |
| T2.6 | 39,000 products, and 40,000 | An error in the log only for the second |
| T2.7 | 50,500 products | 50,000 entries |
| T2.8 | The built website | The whole list, word for word. A second visitor costs the API nothing, and news about the shop does |
| T2.9 | The website is built without an API | It works |

## The whole shop (`make ci-e2e`)

| Id | Case | Expected |
|---|---|---|
| T3.1 | A product in a category inside another one, with a new brand | All four pages are in the list, and each of them answers |
| T3.2 | A category and a brand with nothing on sale | They are not in the list |
| T3.3 | Every entry of the list | One of the kinds above, without a filter, and only once |
| T3.4 | A browser reads the file as XML | No mistake, and as many entries |
| T3.5 | The product is not sold any more | All four are gone |

## Not covered

- Whether Google accepts the file. The Search Console says so after the launch (#187).

## Seen failing

27 mistakes planted one after another, 13 in the API and 14 in the website.
Two showed a gap, and have a test now.
With the next part beginning at the cursor itself, the test went round in a circle for ever instead of failing. It stops after ten parts now.
And nothing noticed when a part without a size held a hundred addresses in place of a thousand, although the website relies on that number.
