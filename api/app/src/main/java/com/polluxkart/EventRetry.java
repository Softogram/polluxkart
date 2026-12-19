package com.polluxkart;

import com.polluxkart.shared.Job;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.events.EventPublication;
import org.springframework.modulith.events.FailedEventPublications;
import org.springframework.modulith.events.ResubmissionOptions;
import org.springframework.modulith.events.core.EventPublicationRegistry;
import org.springframework.stereotype.Component;

/**
 * Hands an event to its listener again when that failed or was cut off. After eight tries, about two
 * hours, it gives up and tells a person.
 */
@Component
class EventRetry implements Job {

  private static final Logger LOG = LoggerFactory.getLogger(EventRetry.class);

  private static final int TRIES = 8;
  private static final Duration FIRST_PAUSE = Duration.ofMinutes(1);

  /** Listeners need seconds, so whoever had an event for this long is no longer there. */
  private static final Duration CUT_OFF = Duration.ofMinutes(5);

  /** Everything that can be read is tried within about an hour, so this one cannot be read. */
  private static final Duration UNREADABLE = Duration.ofDays(1);

  /** Listeners share the database connections with the shoppers. */
  private static final int AT_ONCE = 50;

  private static final int LOOK_AT = 1_000;

  private final EventPublicationRegistry events;
  private final FailedEventPublications failed;
  private final JdbcTemplate database;
  private final Clock clock;

  EventRetry(
      EventPublicationRegistry events,
      FailedEventPublications failed,
      JdbcTemplate database,
      Clock clock) {
    this.events = events;
    this.failed = failed;
    this.database = database;
    this.clock = clock;
  }

  @Override
  public String name() {
    return "event_retry";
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
    events.markStalePublicationsFailed(status -> CUT_OFF);
    var sent = new AtomicInteger();
    failed.resubmit(
        ResubmissionOptions.defaults()
            .withBatchSize(LOOK_AT)
            .withFilter(event -> isDue(event) && sent.get() < AT_ONCE && sent.incrementAndGet() > 0));
    giveUp();
    return sent.get();
  }

  private boolean isDue(EventPublication event) {
    int tries = event.getCompletionAttempts();
    return tries < TRIES
        && !event
            .getLastPublicationDate()
            .plus(FIRST_PAUSE.multipliedBy(1L << (tries - 1)))
            .isAfter(clock.instant());
  }

  /** In SQL, because the library passes over an event whose class is gone, and would do so for ever. */
  private void giveUp() {
    Instant now = clock.instant();
    database.query(
        """
        UPDATE platform.event_publication SET status = 'ABANDONED', completion_date = ?
        WHERE completion_date IS NULL
          AND (status = 'FAILED' AND completion_attempts >= ? OR last_resubmission_date < ?)
        RETURNING id, listener_id, event_type
        """,
        row -> {
          LOG.atError()
              .addKeyValue("event", "event_given_up")
              .addKeyValue("eventId", row.getString("id"))
              .addKeyValue("eventType", row.getString("event_type"))
              .addKeyValue("listener", row.getString("listener_id"))
              .log("event given up");
        },
        Timestamp.from(now),
        TRIES,
        Timestamp.from(now.minus(UNREADABLE)));
  }
}
