package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.awaitility.core.ConditionTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** In the database that every test class shares, as the waits of the other tests meet it (#441). */
@Timeout(30)
class ListenersTest {

  /** Made up, so that a row that this class left behind could hold up no other test's wait. */
  private static final String LISTENER = "test.listeners";

  private static final String EVENT = "com.polluxkart.test.SomethingHappened";

  private final JdbcTemplate database =
      new JdbcTemplate(
          new DriverManagerDataSource(TestDatabase.shared(), "pk_app", TestDatabase.APP_PASSWORD));
  private final String mine = UUID.randomUUID().toString();

  @AfterEach
  void leaveNothingBehind() {
    database.update("DELETE FROM platform.event_publication WHERE listener_id = ?", LISTENER);
  }

  @Test
  void anEventThatAnotherTestLeftUnfinishedDoesNotHoldItUp() {
    store(UUID.randomUUID().toString(), "PUBLISHED");
    store(UUID.randomUUID().toString(), "PROCESSING");
    store(mine, "COMPLETED");
    long start = System.nanoTime();

    assertThat(Listeners.awaitAbout(database, LISTENER, mine, Duration.ofSeconds(5))).isOne();

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
  }

  @Test
  void itWaitsUntilItsOwnEventIsFinished() {
    String event = store(mine, "PROCESSING");
    Thread.startVirtualThread(
        () -> {
          sleep(Duration.ofMillis(500));
          database.update(
              "UPDATE platform.event_publication SET status = 'COMPLETED' WHERE id = ?::uuid", event);
        });

    assertThat(Listeners.awaitAbout(database, LISTENER, mine, Duration.ofSeconds(10))).isOne();

    assertThat(database.queryForObject(
            "SELECT status FROM platform.event_publication WHERE id = ?::uuid", String.class, event))
        .isEqualTo("COMPLETED");
  }

  /** A listener that failed is done too: the job event_retry hands it on later, or gives it up. */
  @Test
  void anEventThatFailedOrWasGivenUpIsFinished() {
    store(mine, "FAILED");
    store(mine, "ABANDONED");

    assertThat(Listeners.awaitAbout(database, LISTENER, mine, Duration.ofSeconds(5))).isEqualTo(2);
  }

  @Test
  void aWaitInVainSaysWhatItWaitedFor() {
    store(mine, "RESUBMITTED");

    assertThatThrownBy(() -> Listeners.awaitAbout(database, LISTENER, mine, Duration.ofMillis(500)))
        .isInstanceOf(ConditionTimeoutException.class)
        .hasMessageContaining(mine)
        .hasMessageContaining(LISTENER)
        .hasMessageContaining("RESUBMITTED " + EVENT);
  }

  @Test
  void aWaitNeedsSomethingOfItsOwn() {
    assertThatThrownBy(() -> Listeners.awaitAbout(database, LISTENER, " "))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private String store(String about, String status) {
    var id = UUID.randomUUID();
    var at = Timestamp.from(Instant.now());
    database.update(
        "INSERT INTO platform.event_publication (id, listener_id, event_type, serialized_event,"
            + " publication_date, status, completion_attempts, last_resubmission_date)"
            + " VALUES (?, ?, ?, ?, ?, ?, 1, ?)",
        id,
        LISTENER,
        EVENT,
        "{\"subject\":\"%s\"}".formatted(about),
        at,
        status,
        at);
    return id.toString();
  }

  private static void sleep(Duration time) {
    try {
      Thread.sleep(time);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
