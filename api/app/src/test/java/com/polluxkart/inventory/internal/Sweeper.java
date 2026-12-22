package com.polluxkart.inventory.internal;

import java.time.Clock;
import java.time.Duration;

/** The real sweeper of reservations, run once as if this much more time had gone by. */
public final class Sweeper {

  private Sweeper() {}

  /** Returns how many reservations it gave back. */
  public static int runLater(Reservations reservations, Duration later) {
    return new ReservationExpiry(reservations, Clock.offset(Clock.systemUTC(), later)).run();
  }
}
