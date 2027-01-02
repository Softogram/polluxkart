package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import java.util.Objects;
import java.util.UUID;

/**
 * An admin corrected the tracking number of an order's parcel on its way (#453). Published in the correction's
 * transaction, so that the shipping service hears of it and the shopper's email follows. It names the order and the
 * correction alone, never a number: events are kept for 30 days.
 */
public record TrackingNumberCorrected(OrderId order, UUID correction) {

  public TrackingNumberCorrected {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(correction, "correction");
  }
}
