# Test plan: E10-03 Whether a version is in stock, on the page of a product

Parent: [test/](README.md) | Index: [docs/](../../README.md)

**Status: RUN (2026-12-21). Every row passed.**
Ticket: #121 (E10-03).
Design: [../low-level/issue-121-product-availability.md](../low-level/issue-121-product-availability.md)

## Words used below

- **Available:** units in the shop minus those held for orders.
- **In stock:** at least one unit is available.
- **Chip:** the link for each choice on the page of a product, such as "Black".
- **Live answer:** an answer that the website asks for anew for every visit, and keeps nowhere.
- **Stand-in API:** `standInApi()`, a pretend API in the website's tests that answers what the test says and counts every call.
- **Structured data:** the block of a page that tells search engines what it shows.

## The API (`make ci-api`)

`AvailabilityTest`, `ProductPageTest`, and the tests that cover every address: `WhoMayCallWhatTest` and `ApiDescriptionTest`.
Every test asks as a stranger, without a cookie, as the website does.

### `GET /api/v1/availability`

| Id | Case | Expected |
|---|---|---|
| T1.1 | A version that was never received | `inStock` false, and no stock row is written |
| T1.2 | 7 received | The whole answer is the version and `true`, and nothing else |
| T1.3 | 2 in the shop: 1 held, then both, then 1 released | true, false, true |
| T1.4 | 1 received, then taken away as lost | true, then false at once |
| T1.5 | Three versions, one of them twice, one received | Each once, in the order asked, each with its own answer |
| T1.6 | 1 version and 100 versions | One query each |
| T1.7 | None, an empty one, one that is no UUID, a good one with a bad one, 101 | 400 `validation_failed` for each |
| T1.8 | The headers of the answer | `Cache-Control` with `no-store`, and no cookie |
| T1.9 | One internet connection asks again and again | At least 600 answers, then 429 `rate_limited`. The website's own server is not limited |
| T1.10 | Who may call it | Everybody, also without a cookie (`WhoMayCallWhatTest`) |

### The id of a version

| Id | Case | Expected |
|---|---|---|
| T1.11 | The page of a product | Each version has the `id` of `catalog.skus`, and still no code and no tax |

## The website (`make ci-web`)

| Id | Case | Expected |
|---|---|---|
| T2.1 | `stockOf` for a product of three versions | One map, by the id of each version. A version that is not in it is unknown |
| T2.2 | 1, 2, 20 and 100 versions | One call each |
| T2.3 | 150 versions | Two calls at the same time, of 100 and of 50, and all 150 known |
| T2.4 | The API refuses with 500, 429 or 400 | Nothing is known |
| T2.5 | The API does not answer | Nothing is known |
| T2.6 | One of two parts fails | Nothing is known, never half |
| T2.7 | Next.js throws while reading the visitor's headers | It goes through, and the API is not asked |
| T2.8 | `liveApi` | Passes on `X-Forwarded-For` and `X-Request-Id`, never `Cookie` or `Authorization`, also when the page sets them |
| T2.9 | `liveApi` without a request id | A new one. No address when the visitor brought none |
| T2.10 | `liveApi` | `cache: no-store`, and no tag |
| T2.11 | `liveApi` when the API is silent | Gives up after 3 seconds with `unreachable` |
| T2.12 | `liveApi` in a browser | Refused (`server-only`) |
| T2.13 | The page, every version in stock | Two calls: the product, and the stock of its three versions in one |
| T2.14 | The page of a version in stock, then of one out of stock | "In stock", then "Out of stock" with the price of that version, and no "left", "only" or "hurry" anywhere |
| T2.15 | Two versions out of stock | Their chips say "Out of stock" below the choice, are links to the version, and are not disabled |
| T2.16 | The chosen version out of stock | Its chip says so too, and the line under the price |
| T2.17 | A product of 30 versions | One call for the stock |
| T2.18 | The API fails with 500 or 429 | "We could not check the stock just now. Open the page again in a moment to see it.", the price stands there, no "in stock" anywhere, and no `availability` for search engines |
| T2.19 | The answer leaves out the version of the page | The same sentence, and nothing on any chip |
| T2.20 | Structured data of a version in stock, and of one out of stock | `InStock` and `OutOfStock`, the same as the page says |
| T2.21 | `dataOf` with true, false and unknown | `InStock`, `OutOfStock`, and no `availability` |
| T2.22 | The built website, two visits of two visitors | Two calls for the stock, one per visit, with each visitor's address and request id, without a cookie. The product is asked no more. "In stock" on the black one and "Out of stock" on the blue one |
| T2.23 | The built website, a kept product | The stock is not counted as one of the kept calls |
| T2.24 | Colours of the new line | Pass the contrast test. The dot of green stands beside dark text, as the success badge does |

## The whole shop (`make ci-e2e`)

On an Android phone, an iPhone and a laptop, with axe on every page.
Axe is a program that looks for mistakes that keep people with a disability out.
`availability.spec.ts`, with a new product in two colours that was never received.

| Id | Case | Expected |
|---|---|---|
| T3.1 | The page of the black one | "Out of stock", the green chip says "Out of stock", the data for search engines says `OutOfStock`, and nothing says "left" or "hurry" |
| T3.2 | An admin receives 2 black ones, and the shopper opens the page again | "In stock" at once, and `InStock`. The green chip still says "Out of stock" |
| T3.3 | The shopper presses the green chip | The address of the green one, its price, "Out of stock", and the chip is the chosen one |
| T3.4 | The admin takes the 2 away as lost, and the shopper opens the page again | "Out of stock" at once, and `OutOfStock` |

`product.spec.ts` still passes: the price is the first status region of the page, and the stock the second.

The page was looked at by eye on a phone of 360 pixels and on a laptop, in stock, out of stock, and when the stock could not be checked.

## Not covered

- Orders that hold units, end to end. Nothing reserves units before #123, so the API tests write `RESERVE` and `RELEASE` movements into the database themselves.
- A real outage of inventory in the whole shop. Inventory runs in the same program as catalog, so the page cannot lose one without the other. The stand-in API covers every failure.
- A product with more than 100 versions in the whole shop. The stand-in API covers the parts.

## Seen failing

36 mistakes planted one after another, 12 in the API and 24 in the website.
A test noticed every one, and none found a mistake in the code or a gap in the tests.

- **The API:** on hand in place of available, one unit not enough, nothing ever in stock, always in stock, a version without a row in stock or left out, each version as often as asked, a query for each version, 1,000 at once, none at all, the address closed to strangers, and a made-up id in the answer of a product.
- **The website:** the answer kept, a cookie or every header of the visitor sent along, no address, no request id, 10 seconds of waiting, parts of 50 or of 1, only the first part, a failure that claims stock or says "Out of stock", an error of Next.js swallowed, a version left out counted as in or out of stock, the sentence that says "Out of stock", in and out swapped, no status region, chips that say nothing, say the stock of the chosen version, or say "Out of stock" when nobody knows, the stock of the cheapest version, and search engines told something else than the page.

The first run of the browser tests stopped on the laptop, in the step that makes an admin, after the Mac had been idle for hours. The same run passed on all three devices in 53 seconds afterwards.
