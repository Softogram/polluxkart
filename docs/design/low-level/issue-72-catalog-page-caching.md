# E04-04 Fast catalog pages that never show an old price

Parent: [low-level/](README.md) | Index: [docs/](../../README.md)

**Status: BUILT (2026-12-20), in `web/`. Waiting for review.**
Ticket: #72 (E04-04), part of epic #14.
Test plan: [../test/issue-72-catalog-page-caching.md](../test/issue-72-catalog-page-caching.md)

## Words used below

- **API:** the part of the shop that answers the website's questions about products, carts and orders.
- **Catalog page:** a page that is the same for everyone, such as the front page, a category or a product.
- **Tag:** a name on a kept answer, such as `product:galaxy-a56`. With it, the answer can be found and forgotten.

## What was already decided

- The website builds its pages on the server (owner decision, 2026-09-13, [decisions.md](../../platform/decisions.md)).
- Our own error page, with status 404, for an address that does not exist (#71).

## The change

Catalog pages are read far more often than they change. So the website keeps what the API answered, and builds each page from it.

```
visitor ---> website ---(only if it kept nothing)---> API
                ^                                      |
                +---- "product:galaxy-a56 changed" ----+
```

| Part | What it does |
|---|---|
| `catalogApi(...tags)` | Asks the API, keeps good answers for everyone, and puts the tags on them |
| `POST /internal/revalidate` | The API reports a change here, and the website forgets the answers with these tags |
| `filtersIn` | Reads the filters from an address, so that the same filters share one kept answer |

### Why not keep finished pages?

Next.js can keep finished pages, in two ways. Both cost more than they give:

| | Keeps answers (built) | Keeps finished pages, older way | Keeps finished pages, newer way |
|---|---|---|---|
| A missing product | Status 404 | Status 404 | Status 200 |
| Building the website without the API | Works | Not for the front page | Not for products |
| Security policy (#73) | The strict one, everywhere | A weaker one for catalog pages | A weaker one for catalog pages |
| Work for each visit | A few milliseconds | Almost none | Almost none |

If the shop ever has so many visitors that this matters, finished pages can be kept in front of the website without changing it.

## How the API reports a change

```
POST http://web:3000/internal/revalidate
Authorization: Bearer <REVALIDATE_SECRET>

{"tags": ["product:galaxy-a56", "category:phones", "brand:samsung", "search"]}
```

| Answer | Meaning |
|---|---|
| 204 | Forgotten. The next visitor gets a fresh answer |
| 400 | Not understood, so nothing was forgotten. 1 to 1000 tags, each one of those below |
| 401 | Wrong secret |

| Tag | Report it when this changed |
|---|---|
| `product:<part of its address>` | Anything that the product page or a comparison shows, also price, stock and rating |
| `category:<part of its address>` | The category, or a product in it or below it |
| `brand:<part of its address>` | The brand, or one of its products |
| `home` | Anything that the front page shows |
| `search` | Any product. The categories on `/search` use it. Results of a search are not kept (#110) |
| `seller` | Who sells, in the footer of every page: the legal name, the address, the GSTIN, customer care and the grievance officer (#171) |
| `news-bar` | The sentence above the header of every page (#438) |

The part of an address has small letters, digits and single hyphens.

## Edge cases and failure behaviour

| Situation | What happens |
|---|---|
| The API is gone | Catalog pages go on showing what was kept |
| The API is gone right after a change | Pages with that change show the error page, and never the old price |
| The news of a change gets lost | After five minutes the answer is renewed anyway |
| The API answers with an error | It is not kept, so the next visitor asks again |
| A product appears at an address that was missing | It shows at once, because "not found" is not kept |
| Somebody calls many made-up addresses | Nothing is written to the disk, and the memory for kept answers ends at 50 MB |
| An advert adds its own words to an address | `filtersIn` leaves them out, so the API is not asked again |
| The website does not know the secret | It does not start |

## What later tickets must do

- **E05-01 (#77):** Caddy refuses `/internal/*` from the internet. The secret is the second lock.
- **E09-01 to E09-03:** report each change after it was saved, through a durable event (#68), so that a report is repeated until the website answers 204. The API needs the same secret as a setting. **Done in #107:** `WebsiteNews` finds the tags, and `TellWebsite` sends them.
- **E09-07 to E09-10:** the real pages. The front page shows a test sentence until then.

## Questions on the ticket, and how they were settled

Both are delegated choices (2026-12-20), in [decisions.md](../../platform/decisions.md), "How quickly shoppers see a change". The owner can change them.

1. **How quickly must shoppers see a change?** At once, for everything.
2. **A timer as a safety net?** Yes, five minutes.
