# shipping

Parent: [services/](../README.md) | Index: [docs/](../../README.md)

**Status: the couriers and their tracking links are BUILT (#148, 2026-12-21), shipments of orders that leave the shop (#149, 2026-12-25), delivered parcels (#150, 2026-12-25), and parcels that came back to the shop (#152, 2026-12-27).**

## Owns

Shipments, the courier list with tracking link templates, tracking numbers, and the provider seam for a shipping aggregator later.
Schema: `shipping`.

## Promises

- At launch shipping is manual: the shop books the courier, and an admin records the courier and tracking number when marking an order shipped (decided 2026-09-13).
- Tracking links are built from the courier's template and included in the shipped email.
- All shipping work goes through a `ShippingProvider` interface with a `ManualShippingProvider` implementation, so a Shiprocket adapter can be added without changing callers.
- A tracking link is never written by hand. The tracking number is percent-encoded as one piece and put where the courier's tracking page has `{number}`, and the link must keep the tracking page's own host.
- A courier is never deleted, only hidden: a hidden courier is not offered for new parcels, and the links of parcels that it carried keep working.

## Interface

**Built (#149):** `ShippingApi.checkParcel` says whether a courier that the shop offers may carry a parcel with this tracking number, and tidies the number, without writing anything.
`ShippingApi.record` records the one parcel of a shipping, keyed by the order's ship request, so a repeat gives the same shipment.
`ShippingApi.shipmentsOf(orders)` gives the parcels of these orders, the oldest first, each with the link that the courier's tracking page makes now.
The shop's database login may not change or delete a shipment, and an order has at most one parcel on its way.
Design: [../../design/low-level/issue-149-pack-and-ship.md](../../design/low-level/issue-149-pack-and-ship.md).

**Built (#150):** `ShippingApi.markDelivered(order, at)` marks the order's parcel on its way delivered at the moment of the order's move to delivered, which a listener of `OrderDelivered` passes, and a repeat changes nothing.
A parcel changes once, from on its way to delivered, and nothing else of it ever changes (`shipments_only_move_on`): the shop's login may write only its status and its moment of delivery.
Design: [../../design/low-level/issue-150-mark-delivered-and-cash-collected.md](../../design/low-level/issue-150-mark-delivered-and-cash-collected.md).

**Built (#152):** `ShippingApi.markSentBack(order, at)` marks the order's parcel on its way come back at the moment of the order's move to RTO (return to origin: the courier brought it back undelivered), which a listener of `OrderSentBack` passes, and a repeat changes nothing.
A parcel changes once, from on its way to delivered or to come back, never both (`shipments_only_move_on`, `shipments_sent_back_when`): the shop's login may write only its status and those two moments.
Design: [../../design/low-level/issue-152-returned-to-origin.md](../../design/low-level/issue-152-returned-to-origin.md).

## Endpoints

Shopper: the parcel inside `GET /api/v1/orders/{number}` (built, #149).
Admin: couriers under `/api/v1/admin/shipping/couriers` (built, #148): list, add, read, change, hide or offer again (`PUT /{id}/status`), and `GET /{id}/tracking?number=` for the link that a shopper would get.
The page for them is "Couriers" in the admin area.
Shipping an order goes through order's `POST /api/v1/admin/orders/{number}/shipment` (built, #149), and the parcel stands in `GET /api/v1/admin/orders/{number}`.
Design: [../../design/low-level/issue-148-couriers-and-tracking-links.md](../../design/low-level/issue-148-couriers-and-tracking-links.md).

## Events

Planned: `ShipmentUpdated`, once a courier tells the shop where a parcel is (E20-02).
Nothing is published yet: order publishes `OrderShipped` when its parcel left.

## Refuses

- A shipment without a courier and tracking number, or with a number of more than 40 signs (`400 tracking_number_invalid`).
- A new parcel with a courier that the shop no longer offers (`409 courier_hidden`, #149).
- A tracking page that does not begin with `https://`, that holds `{number}` other than once or inside the name of the website, or that is no web address (#148).
- A second courier with the same name in any letters, and deleting a courier (#148).
- A second active shipment for the same order.
- A delivered parcel marked again, or any other change of a parcel (`shipments_only_move_on`, #150).

## See also (do not follow recursively)

- [../order/README.md](../order/README.md) - the order transitions that create shipments
