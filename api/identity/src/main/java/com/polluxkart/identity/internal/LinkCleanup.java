package com.polluxkart.identity.internal;

import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.identity.internal.persistence.ResetLinks;
import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Forgets links that nobody used. With a registration goes the address of somebody who has no account,
 * and whom we have no reason to remember.
 */
@Component
class LinkCleanup implements Job {

  private final Registrations registrations;
  private final ResetLinks resets;

  LinkCleanup(Registrations registrations, ResetLinks resets) {
    this.registrations = registrations;
    this.resets = resets;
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
    return registrations.deleteExpired() + resets.deleteExpired();
  }
}
