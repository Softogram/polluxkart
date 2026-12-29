package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Waits for the listeners of the events that a test caused.
 *
 * <p>The test classes share one database, and they run in an order that changes from one run to the next. A wait for
 * every unfinished event of a listener therefore waits in vain when an earlier class left one of its events unfinished
 * (#441). So a test waits only for the events that name something of its own.
 */
public final class Listeners {

  /** Listeners need moments, so a wait this long has met an event that nobody will finish. */
  private static final Duration AT_MOST = Duration.ofSeconds(20);

  private Listeners() {}

  /**
   * Waits until the listener has handled, well or badly, every event that names {@code about}, and says how many there
   * are. {@code about} is an id that only the test's own events hold, such as that of its review, product or shopper.
   */
  public static int awaitAbout(JdbcTemplate database, String listener, String about) {
    return awaitAbout(database, listener, about, AT_MOST);
  }

  static int awaitAbout(JdbcTemplate database, String listener, String about, Duration atMost) {
    if (about.isBlank()) {
      throw new IllegalArgumentException("a wait needs the id of something of the test's own");
    }
    await()
        .atMost(atMost)
        .untilAsserted(
            () ->
                assertThat(unfinished(database, listener, about))
                    .as("events about %s that %s has not finished", about, listener)
                    .isEmpty());
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = ? AND serialized_event LIKE '%' || ? || '%'
        """,
        Integer.class,
        listener,
        about);
  }

  /** ABANDONED is finished too: the job event_retry gave it up, so nobody hands it on again. */
  private static List<String> unfinished(JdbcTemplate database, String listener, String about) {
    return database.queryForList(
        """
        SELECT status || ' ' || event_type || ' of ' || publication_date FROM platform.event_publication
         WHERE listener_id = ? AND serialized_event LIKE '%' || ? || '%'
           AND status NOT IN ('COMPLETED', 'FAILED', 'ABANDONED')
         ORDER BY publication_date
        """,
        String.class,
        listener,
        about);
  }
}
