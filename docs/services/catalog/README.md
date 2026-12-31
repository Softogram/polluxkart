# catalog

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: categories with their specification fields (#105), brands (#106), products with their versions (#107) and their pictures (#108), the lists for shoppers (#109), the search (#110), the list for the front page (#111) and the product for its own page (#113) are BUILT (2026-12-20), and so are the comparison (#115) and the list for search engines (#117, 2026-12-21). The rest is PROPOSED (2026-09-13), confirmed ticket by ticket.**

## Owns

Categories and the specification fields each category uses, brands, products, SKUs (sellable variants such as 128 GB black), specification values, product images (as references to media), product search, and the sentence of the news bar (#438).
Schema: `catalog`.

## Promises

- The selling price of a SKU is never above its MRP; the database enforces it.
- Every product has an HSN code, a GST rate in basis points, country of origin, manufacturer or importer, a picture, and a version with a price before it can be published. All of it stays while the product is on sale.
- What was published once is never deleted, because an order may name it.
- A category can stand inside another one, and not deeper. Its web address never changes.
- A category at the top can have an icon from a fixed list of 24 and a picture from media, for its tile on the front page (#436). `/categories` names both, and how many products are on sale in each category, with one query in the catalog and one in media, however many categories there are.
- A brand stands in the shop once, whatever letters somebody types. Its web address never changes. The same is true for a product within its brand.
- Specification fields are defined per category, with a kind, unit and group, and flags for filterable, comparable and variant.
- A list with filters (brand, category, country, price, filterable specifications) takes the same number of queries, however many products or categories exist. The number beside a choice is what a shopper sees after choosing it.
- A product for its page takes the same number of queries, however many versions, pictures and specifications it has. The cheapest version comes first, because its price stands in lists. A draft and a product not sold any more are not found.
- The search compares the words that somebody typed with those of a product: its name, brand, model number, category, and the codes and choices of its versions. It forgives spelling only when nothing fits. The words stand in columns that the database fills in by itself (`words`, `model_words`).
- Changing a published product publishes an event so cached storefront pages refresh. A new name of a brand, a category or a specification makes all pages of products old, under the one tag `products`.
- The bar above the header of every page for shoppers shows one sentence of at most 120 letters that an admin wrote, and there is no bar without one (**built, #438**, `news_bar`, one row with a version). A change is an entry in the history, and reaches every page at once under the tag `news-bar`: [../../design/low-level/issue-438-news-bar.md](../../design/low-level/issue-438-news-bar.md).
- Catalog is the one that tells the website. Another service's news comes as an event of `catalog.api`: `ProductPageOutdated` from review (#160), and `SellerOutdated`, which the program passes on from invoice when the seller details of every page change (#171, tag `seller`).

## Interface

Built (#125): `CatalogApi.versions(skus)`, for up to 100 versions, each once and in the order asked: whether it is on sale, its product's address, name and brand, its choices, its price, MRP and discount, and its picture. Two queries and one question to media, however many versions. A version that catalog does not know is left out.
Since #131 each version also has its product's HSN code and GST rate (`hsnCode`, `gstRateBps`), which the checkout quote taxes it by, null only for a version not on sale.
Built (#129): `CatalogApi.products(products)`, for up to 100 products of the wishlist, each once and in the order asked: whether it is on sale (published, with a version switched on), its address, name and brand, the lowest price of its versions on sale with that version's MRP and discount, whether another version costs more, its one version when exactly one is on sale, and its first picture. One query and one question to media, however many products. A product that catalog does not know is left out, and one not on sale has no price.
The answers of the page of a product and of a card name its `id` too (#129), so the heart of the wishlist knows what to save.

Planned: the snapshot of a product that an order keeps.

## Endpoints

Built: `GET /api/v1/products` with everything on sale, `/products/{slug}` with all that a shopper may know about one, `/categories`, `/categories/{slug}/products`, `/brands`, `/brands/{slug}`, `/brands/{slug}/products`, `/search` and `/compare?product={slug}&product={slug}` with up to four of one category, and `/product-addresses` with all that search engines may list, for everybody, and all of `/api/v1/admin/catalog/categories/**`, `/brands/**` and `/products/**` for admins.
Built (#125): each card of a list says `onlyVersion`, the id of its version when exactly one fits the list, so that the card can put it into a cart.
Built (#438): `GET /api/v1/news-bar` with the sentence above the header, or null, for everybody, and `GET` and `PUT /api/v1/admin/catalog/news-bar` for admins, the change with the version that the admin saw.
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
