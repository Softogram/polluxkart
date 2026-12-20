# Test plan: E09-12 What search engines and WhatsApp read of a product

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-20). Every row passed.**
Ticket: #116 (E09-12).
Design: [../low-level/issue-116-product-structured-data.md](../low-level/issue-116-product-structured-data.md)

## The API (`make ci-api`)

| Id | Case | Expected |
|---|---|---|
| T1.1 | Pictures of five shapes: the same as the preview, square, upright, flat, and small | 1200 by 630 pixels, with the whole picture in the middle and white around it. The small one is not made larger |
| T1.2 | A picture where no dot is like the next one, the hardest there is | At most 300 KB |
| T1.3 | A photo with a hidden text in it | The preview does not have it |
| T1.4 | An upload | Four files, and the one for previews has 1200 by 630 pixels |
| T1.5 | The answer about a product | Each picture has the address of its preview, with its size |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | The data of a product for one version | Exactly the agreed words: name, text, pictures, brand, model number, price, currency, and the path. Nothing about stock or stars |
| T2.2 | A picture whose address does not say where it is, and no model number | Whole addresses, and no empty line |
| T2.3 | Names with `</script>`, a comment, quotes and signs of other alphabets | The same name comes out, and the block ends where it should |
| T2.4 | The price on the page and in the data, for two versions | The same |
| T2.5 | Amounts from 5 paise to one crore rupees | Two digits after the point, and no comma |
| T2.6 | The preview of the product, and of its green version | The picture of the version |
| T2.7 | The top of the built page | Every line for link previews once, with whole addresses, and one block of data |
| T2.8 | The front page, a category and a brand | The standard picture, and the name of the shop |
| T2.9 | The rules for scripts on the built page | Every program still carries the number of the page. Only a block of the type `application/ld+json` needs none |

## The whole shop (`make ci-e2e`)

| Id | Case | Expected |
|---|---|---|
| T3.1 | Ask for the green version as WhatsApp does, without running a script | The address of a JPEG below 300 KB with 1200 by 630 pixels, and the price of the green one |
| T3.2 | Google's measurement of the page | 100 for search engines |

A preview was also looked at by eye.

## Not covered

- Google's own test and a real message on WhatsApp. Both need an address that others can reach, so they wait for staging.

## Seen failing

35 mistakes planted one after another, 12 in the API and 23 in the website.
Two were not noticed at first, and have a test now: the file with the name of the preview held the large picture in its old shape, and the other pages lost the name of the shop in their previews.
