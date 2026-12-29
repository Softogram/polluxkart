package com.polluxkart.inventory.internal;

import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.ReservationStatus;
import java.util.Set;

/**
 * The five moves of a reservation after it was made, and from where each is allowed. The trigger {@code
 * stock_reservations_one_way} of the database holds the same rules.
 */
public enum Move {
  /** Keeps the units held for a confirmed order. */
  COMMIT(
      ReservationStatus.COMMITTED,
      Set.of(ReservationStatus.ACTIVE),
      Set.of(ReservationStatus.CONSUMED, ReservationStatus.SENT_BACK, ReservationStatus.RETURNED)),
  /** Gives the units back. */
  RELEASE(
      ReservationStatus.RELEASED,
      Set.of(ReservationStatus.ACTIVE, ReservationStatus.COMMITTED),
      Set.of()),
  /** The units leave the shop with their order. */
  CONSUME(
      ReservationStatus.CONSUMED,
      Set.of(ReservationStatus.COMMITTED),
      Set.of(ReservationStatus.SENT_BACK, ReservationStatus.RETURNED)),
  /**
   * The order's parcel came back undelivered (#152). Only {@link Reservations#sendBack} makes it, because it carries
   * the units that passed the check.
   */
  SEND_BACK(ReservationStatus.SENT_BACK, Set.of(ReservationStatus.CONSUMED), Set.of()),
  /**
   * The shop accepted the return of the delivered order (#401). Only {@link Reservations#takeBack} makes it, because it
   * carries the units that passed the check.
   */
  TAKE_BACK(ReservationStatus.RETURNED, Set.of(ReservationStatus.CONSUMED), Set.of());

  private final ReservationStatus to;
  private final Set<ReservationStatus> from;
  private final Set<ReservationStatus> past;

  /**
   * @param past statuses that a reservation can only reach through {@code to}, so it was there before
   */
  Move(ReservationStatus to, Set<ReservationStatus> from, Set<ReservationStatus> past) {
    this.to = to;
    this.from = from;
    this.past = past;
  }

  public ReservationStatus to() {
    return to;
  }

  /** Where the reservation may stand for this move to change it. */
  public Set<ReservationStatus> from() {
    return from;
  }

  /** The answer for a reservation that this move did not change, because it stood at {@code status}. */
  public ReservationMove answerAt(ReservationStatus status) {
    if (from.contains(status)) {
      throw new IllegalArgumentException(this + " changes a reservation at " + status);
    }
    boolean done = status == to || past.contains(status);
    return new ReservationMove(done ? MoveOutcome.DONE : MoveOutcome.NOT_ALLOWED, status);
  }
}
