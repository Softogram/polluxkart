package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * An admin began shipping a packed order with this parcel (#149). It is written before the invoice is asked for, and
 * from then on the order moves only to SHIPPED, by the steps of {@link AdminShipping}, with this key and this admin.
 * Nothing changes or deletes it.
 *
 * @param key the idempotency key of the press that wrote it
 * @param trackingNumber as the shipping service tidied it
 * @param ewayBillNumber the twelve digits of the parcel's e-way bill (#431), or none for a parcel below the limit
 * @param askedBy the admin who began, whom the move to SHIPPED names
 */
public record ShipRequest(
    OrderId order,
    UUID key,
    CourierId courier,
    String trackingNumber,
    @Nullable String ewayBillNumber,
    UserId askedBy,
    Instant askedAt) {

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

  /**
   * Whether a press asks for this parcel: the same courier, the same tracking number and the same e-way bill number,
   * or none on both.
   */
  public boolean sameParcel(Parcel other, @Nullable String otherEwayBillNumber) {
    return courier.equals(other.courier())
        && trackingNumber.equals(other.trackingNumber())
        && Objects.equals(ewayBillNumber, otherEwayBillNumber);
  }
}
