package com.polluxkart.order.internal;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One attempt of a shopper to place an order: one press of "Place order" with its idempotency key, together with
 * every repeat of it. It is what keeps two runs of one attempt from making two orders.
 *
 * @param fingerprint of the request that came first with the key. Another request with the same key is refused
 * @param orderId the order that the current run saves, and that its reservation names
 * @param reservationKey the idempotency key of the current run's reservation, so that a run taken over holds the same
 * @param startedAt when the current run began. A run that never ended counts as dead after a while
 */
public record Attempt(String fingerprint, State state, UUID orderId, UUID reservationKey, Instant startedAt) {

  public enum State {
    /** A run is at work, or died. */
    PLACING,
    /** Its order is saved, and the attempt never changes again. */
    PLACED,
    /** The run was refused or failed, and holds no stock that it knows of. The next repeat starts a new run. */
    STOPPED
  }

  public Attempt {
    Objects.requireNonNull(fingerprint, "fingerprint");
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(orderId, "orderId");
    Objects.requireNonNull(reservationKey, "reservationKey");
    Objects.requireNonNull(startedAt, "startedAt");
  }
}
