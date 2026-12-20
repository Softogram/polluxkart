# catalog

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: categories with their specification fields (#105) and brands (#106) are BUILT (2026-12-20). The rest is PROPOSED (2026-09-13), confirmed ticket by ticket.**

## Owns

Categories and the specification fields each category uses, brands, products, SKUs (sellable variants such as 128 GB black), specification values, product images (as references to media), and product search.
Schema: `catalog`.

## Promises

- The selling price of a SKU is never above its MRP; the database enforces it.
- Every product has an HSN code, a GST rate in basis points, country of origin and manufacturer or importer before it can be published.
- A category can stand inside another one, and not deeper. Its web address never changes.
- A brand stands in the shop once, whatever letters somebody types. Its web address never changes.
- Specification fields are defined per category, with a kind, unit and group, and flags for filterable, comparable and variant.
- Listing with filters (brand, price, filterable specifications) runs a fixed number of queries no matter how many products or categories exist.
- Search uses PostgreSQL full-text search plus trigram similarity, always with bound parameters.
- Changing a published product publishes an event so cached storefront pages refresh.

## Interface (planned)

`CatalogApi`: get SKUs by ids (batch) with current price, MRP, tax details and product snapshot fields; check a product is published; list products for the sitemap.

## Endpoints (planned)

Public: `GET /api/v1/categories`, `/categories/{slug}/products` with filters, `/products/{slug}`, `/search`, `/compare?skus=`.
Admin: products, SKUs and publishing under `/api/v1/admin/catalog/**`.

Built: `GET /api/v1/categories`, `/brands` and `/brands/{slug}` for everybody, and all of `/api/v1/admin/catalog/categories/**` and `/api/v1/admin/catalog/brands/**` for admins.

## Events

Publishes `ProductPublished`, `ProductChanged`, `ProductArchived`, `PriceChanged`.
Consumes `MediaFinalized` to attach ready images.

## Refuses

- Publishing a product missing any legally required field.
- A price above MRP or a GST rate outside 0 to 40 percent.
- Hard-deleting a product that has ever been sold; products are archived instead.

## See also (do not follow recursively)

- [../media/README.md](../media/README.md) - where product images come from
- [../../design/high-level/design-system.md](../../design/high-level/design-system.md) - how products are shown
