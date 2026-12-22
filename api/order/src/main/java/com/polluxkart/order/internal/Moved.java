package com.polluxkart.order.internal;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A move that was made. Every repeat of it with its key gets the same, also after the order moved on.
 *
 * @param id the id of its row in the order's history, which is also the id of its entry in the audit log
 */
public record Moved(UUID id, OrderStatus from, OrderStatus to, Instant at) {

  public Moved {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(at, "at");
  }
}
