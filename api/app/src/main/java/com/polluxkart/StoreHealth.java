package com.polluxkart;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

/**
 * Says whether the store can serve shoppers. It remembers the answer for a moment, because anyone may ask
 * as often as they like and the database should not feel it.
 */
class StoreHealth {

  static final Duration KEEP_FOR = Duration.ofSeconds(5);

  private final BooleanSupplier check;
  private final Clock clock;
  private boolean up;
  private Instant checkedAt = Instant.EPOCH;

  StoreHealth(BooleanSupplier check, Clock clock) {
    this.check = check;
    this.clock = clock;
  }

  /** Callers who arrive during a check wait for its answer and do not start their own. */
  synchronized boolean isUp() {
    if (Duration.between(checkedAt, clock.instant()).compareTo(KEEP_FOR) >= 0) {
      up = check.getAsBoolean();
      checkedAt = clock.instant();
    }
    return up;
  }
}
