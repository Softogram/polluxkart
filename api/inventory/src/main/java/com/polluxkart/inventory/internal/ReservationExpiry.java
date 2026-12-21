package com.polluxkart.inventory.internal;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The sweeper: gives back the units of reservations that are still active long after their hold ended,
 * because the program died before their order was saved. The order service's own expiry job acts first, in
 * the grace period, for orders that exist.
 */
@Component
class ReservationExpiry implements Job {

  /** How long after its hold an active reservation is given back. */
  static final Duration GRACE = Duration.ofMinutes(15);

  /** Reservations looked at in one go. A run goes on until it finds fewer. */
  static final int PAGE = 100;

  private static final Logger LOG = LoggerFactory.getLogger(ReservationExpiry.class);

  private final Reservations reservations;
  private final Clock clock;

  ReservationExpiry(Reservations reservations, Clock clock) {
    this.reservations = reservations;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "reservation_expiry";
  }

  @Override
  public Duration every() {
    return Duration.ofMinutes(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    Instant before = clock.instant().minus(GRACE);
    int released = 0;
    List<UUID> page;
    do {
      page = reservations.activeHeldUntilBefore(before, PAGE);
      int inPage = 0;
      for (UUID id : page) {
        if (reservations.expire(id, before)) {
          inPage++;
        }
      }
      released += inPage;
      // Others moved every one of this page in between. Leave the rest to the next run, so that a run can
      // never go round for ever.
      if (inPage == 0) {
        break;
      }
    } while (page.size() == PAGE);
    if (released > 0) {
      LOG.atWarn()
          .addKeyValue("event", "reservations_expired")
          .addKeyValue("count", released)
          .log("gave back the stock of reservations that never got an order");
    }
    return released;
  }
}
