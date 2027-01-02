package com.polluxkart.shipping.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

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

  /**
   * Records that the order's parcel that was recorded with this key reached its shopper at this moment, the moment of
   * the order's move to delivered (#150) or replaced (#435), and answers with it. A repeat finds it delivered, changes
   * nothing and answers with it as it is. The key names one parcel, so the sale's delivery never marks the parcel of
   * its replacement, nor the other way round.
   *
   * @param key the key that {@link #record} was given for the parcel
   * @throws IllegalStateException for a key that recorded no parcel of the order, or whose parcel came back. Only a
   *     mistake in the caller's code sends one, because an order is shipped only after its parcel is recorded
   */
  Shipment markDelivered(OrderId order, UUID key, Instant at);

  /**
   * Records that the order's parcel on its way came back to the shop undelivered at this moment, the moment of the
   * order's move to RTO (#152), and answers with it. A repeat finds it come back, changes nothing and answers with it
   * as it is.
   *
   * @throws IllegalStateException for an order that has no parcel, or whose parcel was delivered. Only a mistake in
   *     the caller's code sends one, because an order comes back only from shipped, and once
   */
  Shipment markSentBack(OrderId order, Instant at);

  /**
   * Tidies a tracking number as a form does, and checks nothing else: a parcel on its way keeps its courier, also one
   * hidden since (#453).
   *
   * @throws com.polluxkart.shared.ServiceException {@code tracking_number_invalid} for a number that is not 1 to 40
   *     signs
   */
  String tidyTrackingNumber(String typed);

  /**
   * Records a correction of the tracking number of the order's parcel of this key (#453), once for each key, and
   * answers with the parcel, shown with its newest number. A repeat changes nothing. The parcel keeps the number that
   * it left with, so a repeat of {@link #record} still finds the same parcel. A parcel delivered or come back since
   * still takes it: the order decided it while the parcel was on its way.
   *
   * @throws IllegalStateException for a key that recorded another correction, a position that another key took, or a
   *     shipping key that recorded no parcel of the order. Only a mistake in the caller's code sends one
   */
  Shipment correctTrackingNumber(CorrectTracking correction);

  /**
   * The shipments of these orders, the oldest first, each with its newest tracking number (#453). An order that did
   * not leave has none.
   */
  List<Shipment> shipmentsOf(List<OrderId> orders);
}
