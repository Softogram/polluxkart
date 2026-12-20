package com.polluxkart.identity.internal;

import com.polluxkart.identity.internal.persistence.Registrations;
import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Forgets people who never opened the link. We have no reason to keep their address. */
@Component
class RegistrationCleanup implements Job {

  private final Registrations registrations;

  RegistrationCleanup(Registrations registrations) {
    this.registrations = registrations;
  }

  @Override
  public String name() {
    return "registration_cleanup";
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
    return registrations.deleteExpired();
  }
}
