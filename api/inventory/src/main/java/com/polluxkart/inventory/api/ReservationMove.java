package com.polluxkart.inventory.api;

import java.util.Objects;

/**
 * The answer to a commit, a release or a consume.
 *
 * @param status where the reservation stands after the call. With {@link MoveOutcome#NOT_ALLOWED} it says
 *     why: a released reservation holds nothing any more, and an active one is not confirmed yet
 */
public record ReservationMove(MoveOutcome outcome, ReservationStatus status) {

  public ReservationMove {
    Objects.requireNonNull(outcome, "outcome");
    Objects.requireNonNull(status, "status");
  }
}
