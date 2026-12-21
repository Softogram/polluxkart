# shipping

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: the couriers and their tracking links are BUILT (#148, 2026-12-21). Shipments are PROPOSED (2026-09-13), for #149.**

## Owns

Shipments, the courier list with tracking link templates, tracking numbers, and the provider seam for a shipping aggregator later.
Schema: `shipping`.

## Promises

- At launch shipping is manual: the shop books the courier, and an admin records the courier and tracking number when marking an order shipped (decided 2026-09-13).
- Tracking links are built from the courier's template and included in the shipped email.
- All shipping work goes through a `ShippingProvider` interface with a `ManualShippingProvider` implementation, so a Shiprocket adapter can be added without changing callers.
- A tracking link is never written by hand. The tracking number is percent-encoded as one piece and put where the courier's tracking page has `{number}`, and the link must keep the tracking page's own host.
- A courier is never deleted, only hidden: a hidden courier is not offered for new parcels, and the links of parcels that it carried keep working.

## Interface (planned)

`ShippingApi`: record a shipment for an order; mark delivered or returned to origin; get shipment details for an order.

## Endpoints (planned)

Shopper: shipment details inside `GET /api/v1/orders/{number}`.
Admin: couriers under `/api/v1/admin/shipping/couriers` (built, #148): list, add, read, change, hide or offer again (`PUT /{id}/status`), and `GET /{id}/tracking?number=` for the link that a shopper would get.
The page for them is "Couriers" in the admin area.
Shipment actions through the order admin screens (#149).
Design: [../../design/low-level/issue-148-couriers-and-tracking-links.md](../../design/low-level/issue-148-couriers-and-tracking-links.md).

## Events

Publishes `ShipmentUpdated`.

## Refuses

- A shipment without a courier and tracking number.
- A tracking page that does not begin with `https://`, that holds `{number}` other than once or inside the name of the website, or that is no web address (#148).
- A second courier with the same name in any letters, and deleting a courier (#148).
- A second active shipment for the same order.

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - the order transitions that create shipments
