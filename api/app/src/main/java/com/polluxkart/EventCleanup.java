package com.polluxkart;

import com.polluxkart.shared.Job;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Deletes the events that every listener has dealt with, once nobody will ask about them any more. */
@Component
class EventCleanup implements Job {

  /** As long as the logs, because one explains the other. */
  private static final Duration KEPT = Duration.ofDays(30);

  private final JdbcTemplate database;
  private final Clock clock;

  EventCleanup(JdbcTemplate database, Clock clock) {
    this.database = database;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "event_cleanup";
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
    return database.update(
        "DELETE FROM platform.event_publication WHERE status = 'COMPLETED' AND completion_date < ?",
        Timestamp.from(clock.instant().minus(KEPT)));
  }
}
