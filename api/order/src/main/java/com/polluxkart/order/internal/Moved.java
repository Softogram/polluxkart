package com.polluxkart.order.internal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A move that was made. Every repeat of it with its key gets the same, also after the order moved on.
 *
 * @param id the id of its row in the order's history, which is also the id of its entry in the audit log
 * @param at the moment of the move, by the shop's clock
 * @param deliveredOn the day on which the courier delivered the parcel, as the mover gave it, for a delivery (#455).
 *     Null for every other move
 */
public record Moved(UUID id, OrderStatus from, OrderStatus to, Instant at, @Nullable LocalDate deliveredOn) {

  public Moved {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(at, "at");
  }
}
