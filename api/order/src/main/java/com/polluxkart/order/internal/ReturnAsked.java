package com.polluxkart.order.internal;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A return asked for (#151), as its order waits for it.
 *
 * @param move the id of its move in the order's history
 * @param at when it was asked for
 */
public record ReturnAsked(UUID move, ReturnReason reason, Instant at) {

  public ReturnAsked {
    Objects.requireNonNull(move, "move");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(at, "at");
  }
}
