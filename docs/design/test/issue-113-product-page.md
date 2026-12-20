# Test plan: E09-09 Page of a product

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #113 (E09-09).
Design: [../low-level/issue-113-product-page.md](../low-level/issue-113-product-page.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | A product with everything | Exactly the fields that a shopper may see. No code of a version, no tax rate, no id |
| T1.2 | Three versions, one of them off sale | Two, with the cheapest first, and only choices that somebody can buy, in the order of the admin |
| T1.3 | A version from before its category asked for one more choice | It is there, without that choice |
| T1.4 | A picture of the blue ones, and one of all | The first one says "colour: Blue", the second one nothing |
| T1.5 | Specifications of all four kinds, and one that nobody filled in | Each in the same words as in the filters, the last one without a value |
| T1.6 | A draft, a product not sold any more, an unknown one, an address with strange signs | 404, and no difference between them |
| T1.7 | One version, and then many with many specifications and pictures | The same number of queries |
| T1.8 | Pieces in the box: not said, 2, 0 and 1001 | 1, 2, refused and refused. The database refuses them too, and the admin log names a change |
| T1.9 | A new name of a brand, a category or a specification | The website hears that all pages of products are old |
| T1.10 | Nobody is signed in | The address is open |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | Every version, its address, and that address again | The same version, also with a comma in its colour |
| T2.2 | An address that asks for nothing, for what we never sold, for one choice of two, for a pair that does not exist | The nearest version, and the cheapest of equal ones |
| T2.3 | The other choices, when every pair exists and when one does not | A link to an existing version. The second one says what else changes |
| T2.4 | Pictures of one version, of all, and only of another one | Those of the version first, never another one's, except when there is nothing else. Then the page says so |
| T2.5 | Prices that do not fit together | Shown as they are, so the page calculated nothing |
| T2.6 | Price and MRP the same | The MRP is there and not crossed out. No "0% off" |
| T2.7 | What the law wants | All five lines |
| T2.8 | HTML and a script in the name and in the description | They are text |
| T2.9 | Nothing known except what must be | No empty part, and no promise about a warranty |
| T2.10 | An unknown product, an impossible address, an API that does not answer | Not found, not found without asking, and an error |
| T2.11 | The title and description for search engines, with names of any length | 40 to 160 letters, without a price, with one address for all versions |
| T2.12 | Three versions on the built website | One question to the API for all, and one more after news about the product or about a brand |
| T2.13 | A card in a list with the filter "Blue" | It leads to the blue one |
| T2.14 | JavaScript on the page | Below 180 KB, as everywhere |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page. Axe is a program that looks for mistakes that keep people with a disability out.

| Id | Case | Expected |
|---|---|---|
| T3.1 | From a category with the filter "Green" to the product with six pictures, and to two other versions | The right price, pictures and address each time. The price stands on the first screen, also on a phone. One step back leads to the list |
| T3.2 | Choose a version with the keyboard | The focus stays on the choice |
| T3.3 | The pictures with the keyboard only | Enter opens, the next one comes, Escape closes, the focus is back |
| T3.4 | Without JavaScript | Another version can be chosen |
| T3.5 | A new price and a new name of the brand | The kept page shows both |
| T3.6 | The product is not sold any more | 404 |
| T3.7 | An admin enters a pair, and follows the link to the page when it is on sale | "2 pieces". Before that there is no link |
| T3.8 | Google's measurement as a phone on a slow connection, with 12 pictures, 6 versions and 21 specifications | At least 90 for speed and 100 for search engines, the largest part within 2.5 seconds, and nothing jumps |

The page was also looked at by eye, at 360 pixels and on a laptop.

## Not covered

- Pinching a large picture with two fingers. The browser does that, and no test can do it in all three.
- Real photos. The tests paint their own, and the first real products will show whether the sizes are right.

## Seen failing

85 mistakes planted one after another, 20 in the API and 65 in the website.

Three showed a gap, and have a test now: the headings inside the table of specifications were no headings any more, the admin page forgot the pieces in the box, and it led to the page of a draft.
Three others are no gap. Only a real browser notices when a press on a picture opens the file beside the large picture, and the keyboard test does. A product that is read twice for one page costs nothing, because the answer is kept. And an MRP that is hidden and still in the page cannot be told apart without a browser.

Looking at the page by eye found what no test had: with twelve pictures, the price stood far below the first screen of a phone.
