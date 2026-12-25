package com.polluxkart.shipping.api;

import com.polluxkart.shared.OrderId;
import java.util.Objects;
import java.util.UUID;

/**
 * An order's parcel that left with its courier.
 *
 * @param parcel as {@link ShippingApi#checkParcel} answered it
 * @param key the same for every repeat of one shipping, so that a repeat records nothing more
 */
public record RecordShipment(OrderId order, Parcel parcel, UUID key) {

  public RecordShipment {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(parcel, "parcel");
    Objects.requireNonNull(key, "key");
  }
}
