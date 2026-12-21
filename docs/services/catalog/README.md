# catalog

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: categories with their specification fields (#105), brands (#106), products with their versions (#107) and their pictures (#108), the lists for shoppers (#109), the search (#110), the list for the front page (#111) and the product for its own page (#113) are BUILT (2026-12-20), and so are the comparison (#115) and the list for search engines (#117, 2026-12-21). The rest is PROPOSED (2026-09-13), confirmed ticket by ticket.**

## Owns

Categories and the specification fields each category uses, brands, products, SKUs (sellable variants such as 128 GB black), specification values, product images (as references to media), and product search.
Schema: `catalog`.

## Promises

- The selling price of a SKU is never above its MRP; the database enforces it.
- Every product has an HSN code, a GST rate in basis points, country of origin, manufacturer or importer, a picture, and a version with a price before it can be published. All of it stays while the product is on sale.
- What was published once is never deleted, because an order may name it.
- A category can stand inside another one, and not deeper. Its web address never changes.
- A brand stands in the shop once, whatever letters somebody types. Its web address never changes. The same is true for a product within its brand.
- Specification fields are defined per category, with a kind, unit and group, and flags for filterable, comparable and variant.
- A list with filters (brand, category, country, price, filterable specifications) takes the same number of queries, however many products or categories exist. The number beside a choice is what a shopper sees after choosing it.
- A product for its page takes the same number of queries, however many versions, pictures and specifications it has. The cheapest version comes first, because its price stands in lists. A draft and a product not sold any more are not found.
- The search compares the words that somebody typed with those of a product: its name, brand, model number, category, and the codes and choices of its versions. It forgives spelling only when nothing fits. The words stand in columns that the database fills in by itself (`words`, `model_words`).
- Changing a published product publishes an event so cached storefront pages refresh. A new name of a brand, a category or a specification makes all pages of products old, under the one tag `products`.

## Interface (planned)

`CatalogApi`: get SKUs by ids (batch) with current price, MRP, tax details and product snapshot fields; check a product is published.

## Endpoints

Built: `GET /api/v1/products` with everything on sale, `/products/{slug}` with all that a shopper may know about one, `/categories`, `/categories/{slug}/products`, `/brands`, `/brands/{slug}`, `/brands/{slug}/products`, `/search` and `/compare?product={slug}&product={slug}` with up to four of one category, and `/product-addresses` with all that search engines may list, for everybody, and all of `/api/v1/admin/catalog/categories/**`, `/brands/**` and `/products/**` for admins.
Built (#120), for admins: `GET /api/v1/admin/catalog/skus/on-sale` with every version that shoppers can buy, its product and its choices, 100 at a time in the order of the ids, in one query each.

## Events

Built (#107): `WebsiteOutdated`, only for itself. It holds the names of the website's copies that are old now, and `TellWebsite` reports them.
No other service needs to hear about products yet, so there are no other events.
Consumes none. It asks `MediaApi` for the files of its pictures.

## Refuses

- Publishing a product missing any legally required field.
- A price above MRP or a GST rate outside 0 to 40 percent.
- Hard-deleting a product that has ever been sold; products are archived instead.

## See also (do not follow recursively)

- [../media/README.md](../media/README.md) - where product images come from
- [../../design/high-level/design-system.md](../../design/high-level/design-system.md) - how products are shown
