package com.polluxkart.shipping.api;

import com.polluxkart.shared.OrderId;
import java.util.List;

/** The parcels that leave the shop, and where shoppers follow them (#149). */
public interface ShippingApi {

  /**
   * Checks a parcel before it leaves, and records nothing: the courier must be one that the shop offers for new
   * parcels, and the tracking number is tidied as a form tidies it.
   *
   * @throws com.polluxkart.shared.ServiceException {@code courier_not_found} for a courier that does not exist, {@code
   *     courier_hidden} for one that the shop no longer offers, and {@code tracking_number_invalid} for a number that
   *     is not 1 to 40 signs
   */
  Parcel checkParcel(CourierId courier, String trackingNumber);

  /**
   * Records that an order's parcel left, once for each key: a repeat answers with the shipment that the key recorded.
   * A courier hidden since the parcel was checked still carries it.
   *
   * @throws IllegalStateException for a key that recorded another parcel or another order, and for a second parcel of
   *     an order whose first one is on its way. Only a mistake in the caller's code sends either
   */
  Shipment record(RecordShipment shipment);

  /** The shipments of these orders, the oldest first. An order that did not leave has none. */
  List<Shipment> shipmentsOf(List<OrderId> orders);
}
