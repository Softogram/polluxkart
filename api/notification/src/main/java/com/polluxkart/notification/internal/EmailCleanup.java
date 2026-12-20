package com.polluxkart.notification.internal;

import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Deletes the records of emails that are over, also of those that were given up. Until then, they stop an
 * email from being sent twice.
 */
@Component
class EmailCleanup implements Job {

  /** As long as the events that ask for emails are kept, because an event can be handed out again. */
  private static final Duration KEPT = Duration.ofDays(30);

  private final Outbox outbox;

  EmailCleanup(Outbox outbox) {
    this.outbox = outbox;
  }

  @Override
  public String name() {
    return "email_cleanup";
  }

  @Override
  public Duration every() {
    return Duration.ofDays(1);
  }

  @Override
  public Duration atMost() {
    return Duration.ofMinutes(10);
  }

  @Override
  public int run() {
    return outbox.deleteOlderThan(KEPT);
  }
}
