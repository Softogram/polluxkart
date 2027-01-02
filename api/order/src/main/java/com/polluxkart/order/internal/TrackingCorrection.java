package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One correction of the tracking number of an order's parcel on its way (#453), as an admin made it. It is never
 * changed, so the history keeps both numbers.
 *
 * @param id names its email to the shopper
 * @param key the idempotency key of the press that made it
 * @param position 1 for the parcel's first correction, then 2, and so on
 * @param from the number before, as the admin's page showed it
 * @param to the right number, tidied as a form tidies it
 */
public record TrackingCorrection(
    UUID id,
    UUID key,
    OrderId order,
    OrderParcel parcel,
    int position,
    String from,
    String to,
    UserId by,
    Instant at) {

  public TrackingCorrection {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(parcel, "parcel");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(by, "by");
    Objects.requireNonNull(at, "at");
    if (position < 1) {
      throw new IllegalArgumentException("a parcel's first correction has position 1");
    }
  }

  /** Whether this is what a press asks: the same order, parcel and numbers. */
  boolean is(OrderId asked, OrderParcel onItsWay, String was, String right) {
    return order.equals(asked) && parcel == onItsWay && from.equals(was) && to.equals(right);
  }
}
