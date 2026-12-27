package com.polluxkart.identity.internal;

import com.polluxkart.identity.internal.persistence.Farewells;
import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.identity.internal.persistence.ResetLinks;
import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Forgets links that nobody used. With a registration goes the address of somebody who has no account,
 * and whom we have no reason to remember. The same holds for the address of a deleted account whose last email could
 * not be written down (#167): it waits a week for somebody to look, and no longer.
 */
@Component
class LinkCleanup implements Job {

  private static final Duration FAREWELLS_WAIT = Duration.ofDays(7);

  private final Registrations registrations;
  private final ResetLinks resets;
  private final Farewells farewells;
  private final Clock clock;

  LinkCleanup(Registrations registrations, ResetLinks resets, Farewells farewells, Clock clock) {
    this.registrations = registrations;
    this.resets = resets;
    this.farewells = farewells;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "link_cleanup";
  }

  @Override
  public Duration every() {
    return Duration.ofHours(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(5);
  }

  @Override
  public int run() {
    return registrations.deleteExpired()
        + resets.deleteExpired()
        + farewells.deleteOlderThan(clock.instant().minus(FAREWELLS_WAIT));
  }
}
