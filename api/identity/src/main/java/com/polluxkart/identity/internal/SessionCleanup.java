package com.polluxkart.identity.internal;

import com.polluxkart.shared.Job;
import java.time.Duration;
import org.springframework.stereotype.Component;

/** Deletes sessions that are over. They work no longer anyway, so this only tidies up. */
@Component
class SessionCleanup implements Job {

  private final Sessions sessions;

  SessionCleanup(Sessions sessions) {
    this.sessions = sessions;
  }

  @Override
  public String name() {
    return "session_cleanup";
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
    return sessions.deleteOver();
  }
}
