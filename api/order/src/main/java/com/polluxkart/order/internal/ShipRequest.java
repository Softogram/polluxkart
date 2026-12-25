package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An admin began shipping a packed order with this parcel (#149). It is written before the invoice is asked for, and
 * from then on the order moves only to SHIPPED, by the steps of {@link AdminShipping}, with this key and this admin.
 * Nothing changes or deletes it.
 *
 * @param key the idempotency key of the press that wrote it
 * @param trackingNumber as the shipping service tidied it
 * @param askedBy the admin who began, whom the move to SHIPPED names
 */
public record ShipRequest(
    OrderId order, UUID key, CourierId courier, String trackingNumber, UserId askedBy, Instant askedAt) {

  public ShipRequest {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
    Objects.requireNonNull(askedBy, "askedBy");
    Objects.requireNonNull(askedAt, "askedAt");
  }

  /** The parcel that it asked for. */
  public Parcel parcel() {
    return new Parcel(courier, trackingNumber);
  }

  /** Whether a press asks for this parcel: the same courier and the same tracking number. */
  public boolean sameParcel(Parcel other) {
    return courier.equals(other.courier()) && trackingNumber.equals(other.trackingNumber());
  }
}
