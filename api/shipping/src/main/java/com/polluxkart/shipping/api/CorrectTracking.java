package com.polluxkart.shipping.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A correction of the tracking number of an order's parcel on its way (#453), as the order decided it under its lock.
 *
 * @param shippingKey the key that {@link ShippingApi#record} was given for the parcel
 * @param key the correction's own, the same for every repeat of it
 * @param position 1 for the parcel's first correction, then 2, and so on
 * @param from the number before, as {@link ShippingApi#tidyTrackingNumber} tidied it
 * @param to the right number, tidied the same way
 * @param at when the admin corrected it
 */
public record CorrectTracking(
    OrderId order, UUID shippingKey, UUID key, int position, String from, String to, Instant at) {

  public CorrectTracking {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(shippingKey, "shippingKey");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(at, "at");
    if (position < 1) {
      throw new IllegalArgumentException("a parcel's first correction has position 1");
    }
  }
}
