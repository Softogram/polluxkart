package com.polluxkart.inventory.api;

import com.polluxkart.shared.SkuId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to a request to hold stock.
 *
 * @param id the reservation, which commit, release and consume name. None when out of stock
 * @param heldUntil when the reservation stops being active, unless it is committed or released before. None
 *     when out of stock
 * @param outOfStock each version that had too few units free, in the order of the request. It says no number,
 *     because a number of units left would be wrong a moment later. Only with {@link
 *     ReservationOutcome#OUT_OF_STOCK}
 */
public record Reservation(
    ReservationOutcome outcome,
    @Nullable ReservationId id,
    @Nullable Instant heldUntil,
    List<SkuId> outOfStock) {

  public Reservation {
    Objects.requireNonNull(outcome, "outcome");
    outOfStock = List.copyOf(outOfStock);
    boolean made = outcome != ReservationOutcome.OUT_OF_STOCK;
    if (made ? id == null || heldUntil == null || !outOfStock.isEmpty()
        : id != null || heldUntil != null || outOfStock.isEmpty()) {
      throw new IllegalArgumentException(
          "a reservation that was made has an id and a hold, and one out of stock names versions");
    }
  }

  public static Reservation reserved(ReservationId id, Instant heldUntil) {
    return new Reservation(ReservationOutcome.RESERVED, id, heldUntil, List.of());
  }

  public static Reservation released(ReservationId id, Instant heldUntil) {
    return new Reservation(ReservationOutcome.RELEASED, id, heldUntil, List.of());
  }

  public static Reservation outOfStock(List<SkuId> versions) {
    return new Reservation(ReservationOutcome.OUT_OF_STOCK, null, null, versions);
  }
}
