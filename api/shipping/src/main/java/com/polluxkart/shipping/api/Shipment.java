package com.polluxkart.shipping.api;

import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A parcel of an order that left the shop, as a shopper reads of it.
 *
 * @param courier the courier's name as it is now
 * @param trackingNumber the number that the courier gave the parcel
 * @param trackingLink where to follow the parcel, made from the courier's tracking page as it is now. Null for a
 *     courier without one: then the name and the number are all there is
 * @param recordedAt when the shop recorded that it left
 * @param deliveredAt when it reached its shopper: the moment of the order's move to delivered (#150). Null while it is
 *     on its way
 */
public record Shipment(
    UUID id,
    OrderId order,
    CourierId courierId,
    String courier,
    String trackingNumber,
    @Nullable String trackingLink,
    Instant recordedAt,
    @Nullable Instant deliveredAt) {

  public Shipment {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(courierId, "courierId");
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
    Objects.requireNonNull(recordedAt, "recordedAt");
  }
}
