# Test plan: E09-11 Compare products side by side

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #115 (E09-11).
Design: [../low-level/issue-115-compare-products.md](../low-level/issue-115-compare-products.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | Two products, and the same two the other way round | The order of the address, and the same cards as in the list of the category |
| T1.2 | Specifications of three kinds, one that cannot be compared, one that only one product has, and one that makes versions | Only those that can be compared, in the order of the category. Empty for what nobody said, and all choices on sale in the order of the admin |
| T1.3 | A version that is off sale | Its choice and its price are not there |
| T1.4 | Two versions with the same storage | It is said once |
| T1.5 | A draft, an unknown product, and one that is not sold any more | They are left out. With nothing else, the answer is empty |
| T1.6 | The same product several times | Once |
| T1.7 | A phone and a cable | 409 `products_not_comparable`. A phone that is off sale has no say in it |
| T1.8 | Four products, and five | Four are fine, five are 400 `validation_failed` |
| T1.9 | No product, an empty one, capital letters, a zero byte, SQL, and 251 letters | 400 `validation_failed` |
| T1.10 | Two products with 3 specifications, and four with 23 | The same number of queries |
| T1.11 | A card in any list | It names its category |
| T1.12 | Nobody is signed in | The address is open |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | One product ticked, two, and one taken away | The bar counts. "Compare" is there from two on, in the order of ticking |
| T2.2 | A fifth one, and one of another category | Nothing changes, and a sentence says why |
| T2.3 | Everything cleared, or the last one taken away | Any category can come next |
| T2.4 | The next page after something did not fit | The sentence is gone, the choice is not |
| T2.5 | Every kind of page | The bar stands only where products are |
| T2.6 | A reload, and the back button to an old copy of a page | The newest choice |
| T2.7 | Something else is kept in its place, and a browser that keeps nothing | Nothing is chosen, and somebody can choose |
| T2.8 | The page of the server, and then our script | The boxes are there and cannot be seen before. React finds no difference |
| T2.9 | Two products side by side | One question to the API. Names, prices, values, "Different" and "Not specified" where they belong |
| T2.10 | Two that are the same, and values that nobody knows | No row says "Different" |
| T2.11 | HTML and a script in a name, a brand and a value | They are text |
| T2.12 | An address with a product that is gone, with two, with an impossible one, with five, with none, with one | The sentence of the design for each |
| T2.13 | Products of two categories, and an API that fails | What is wrong, and an error |
| T2.14 | What is ticked after a comparison was opened | What the page shows |
| T2.15 | Search engines | `noindex`, its own title and text |
| T2.16 | Two visitors on the built website | The API is asked each time, with the cookie of each |
| T2.17 | JavaScript on every page | Below 180 KB, as before |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page. Axe is a program that looks for mistakes that keep people with a disability out.

| Id | Case | Expected |
|---|---|---|
| T3.1 | Three phones ticked by thumb, then a page of a product, a page without products, and back | The bar says 3 and is on the screen. It is gone where no products are, and the ticks are still there afterwards |
| T3.2 | The end of the page while the bar is there | The last link of the footer can be pressed |
| T3.3 | The comparison of the three | All values, the differences in words, and the address |
| T3.4 | A friend opens the same address | The same table, and the same ticks in the category |
| T3.5 | One taken away, and one step back | The category, with the box of that one empty |
| T3.6 | Four phones on a screen of 360 pixels | The fourth one can be reached, and the names of the rows stay in front |
| T3.7 | A fifth phone, then a cable | A sentence each, and nothing changes |
| T3.8 | The keyboard only, with the bar on the screen | It never hides what has the focus |
| T3.8b | The same, and the page moves by 2 pixels whenever something gets the focus (#385) | It never hides what has the focus for longer than a moment, also in Safari, which drops its own move then |
| T3.9 | A phone leaves the shop after its address was sent | The page says so |
| T3.10 | Without JavaScript | No box to tick. The address and "Remove" work |

The pages were also looked at by eye, at 360 pixels and on a laptop.

## Not covered

- Four products with very long names on a real phone. Long words go on in the next line, and the first real products will show how it looks.
- What each screen reader really says. The tests check the names, the roles and the live region that it reads.

## Seen failing

79 mistakes planted one after another, 22 in the API and 57 in the website.

Six showed a gap, and have a test now. The worst one: the box on the page of a product could have named the category around its own, and then nothing in the list would have fitted beside it.
Two others are no gap, because only a real browser notices them, and the browser tests do: a grey MRP on a coloured ground, and a step back for each product that was taken away.

Looking at the pages by eye found what no test had: the bar took two lines on a phone, the links "Remove" moved over the names of the rows, and the badge with the percentage vanished on a coloured row.
