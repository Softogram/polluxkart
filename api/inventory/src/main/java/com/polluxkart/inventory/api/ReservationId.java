package com.polluxkart.inventory.api;

import java.util.Objects;
import java.util.UUID;

/** Identifies one reservation. It is a type of its own, so that nobody passes an order's id in its place. */
public record ReservationId(UUID value) {

  public ReservationId {
    Objects.requireNonNull(value, "value");
  }
}
