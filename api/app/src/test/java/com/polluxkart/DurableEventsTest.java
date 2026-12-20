package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.sample.api.SamplePlaced;
import com.polluxkart.shared.Money;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** A made-up shop that gives points for every order, and sometimes fails to. */
@IntegrationTest
@Import(DurableEventsTest.Shop.class)
@ExtendWith(OutputCaptureExtension.class)
class DurableEventsTest {

  private static final MovableClock CLOCK = new MovableClock();
  private static final String LISTENER = "sample.points";
  private static final Queue<SamplePlaced> SEEN = new ConcurrentLinkedQueue<>();
  private static volatile boolean broken;

  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;
  @Autowired private JdbcTemplate database;
  @Autowired private EventRetry retry;
  @Autowired private EventCleanup cleanup;

  @BeforeEach
  void startEmpty() {
    var migrator =
        new JdbcTemplate(
            new DriverManagerDataSource(
                TestDatabase.shared(), "pk_migrator", TestDatabase.MIGRATOR_PASSWORD));
    migrator.execute("CREATE SCHEMA IF NOT EXISTS sample");
    migrator.execute("CREATE TABLE IF NOT EXISTS sample.points (order_id text PRIMARY KEY)");
    migrator.execute("GRANT USAGE ON SCHEMA sample TO pk_app");
    migrator.execute("GRANT SELECT, INSERT, DELETE ON sample.points TO pk_app");
    database.update("DELETE FROM sample.points");
    database.update("DELETE FROM platform.event_publication");
    SEEN.clear();
    broken = false;
  }

  @Test
  void anEventIsStoredWithTheChangeAndDeliveredAfterIt() {
    var placed = placed("order-1");

    inATransaction(
        () -> {
          events.publishEvent(placed);
          assertThat(statuses()).containsExactly("PUBLISHED");
          assertThat(SEEN).as("before the commit").isEmpty();
        });

    awaitStatus("COMPLETED");
    assertThat(SEEN).as("nothing lost on the way").containsExactly(placed);
    assertThat(customersWithPoints()).containsExactly("order-1");
  }

  @Test
  void aChangeThatIsUndoneLeavesNoEvent() {
    assertThatThrownBy(
            () ->
                inATransaction(
                    () -> {
                      events.publishEvent(placed("undone"));
                      throw new IllegalStateException("out of stock");
                    }))
        .hasMessage("out of stock");

    publish("order-2");
    awaitStatus("COMPLETED");
    assertThat(SEEN).extracting(SamplePlaced::id).containsExactly("order-2");
  }

  /** It would be lost without a trace, so the mistake shows in the first test of whoever makes it. */
  @Test
  void anEventWithoutATransactionIsRefused() {
    assertThatThrownBy(() -> events.publishEvent(placed("order-4")))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageStartingWith("SamplePlaced was published without a transaction");
  }

  @Test
  void aFailureIsTriedAgainAndEachPauseIsTwiceAsLong(CapturedOutput output) {
    broken = true;
    MDC.put("requestId", "shopper-request-1");
    try {
      publish("order-3");
    } finally {
      MDC.remove("requestId");
    }
    awaitStatus("FAILED");
    assertThat(customersWithPoints()).as("undone with the failure").isEmpty();

    for (int minutes : List.of(1, 2, 4)) {
      CLOCK.advance(Duration.ofMinutes(minutes).minusSeconds(1));
      assertThat(retry.run()).as("just before %d minutes", minutes).isZero();
      CLOCK.advance(Duration.ofSeconds(1));
      broken = minutes < 4;
      assertThat(retry.run()).as("after %d minutes", minutes).isEqualTo(1);
      awaitStatus(broken ? "FAILED" : "COMPLETED");
    }

    assertThat(SEEN).hasSize(4);
    assertThat(customersWithPoints()).containsExactly("order-3");
    // A try that will be repeated is nothing to wake anybody for.
    assertThat(Logs.ofRequest(output, "shopper-request-1"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("WARN");
              assertThat(line.path("event").asString()).isEqualTo("listener_failed");
              assertThat(line.path("listener").asString()).isEqualTo(LISTENER);
              assertThat(line.path("stack_trace").asString()).contains("no points today");
            });
    assertThat(output).doesNotContain("\"level\":\"ERROR\"");
  }

  @Test
  void afterEightTriesAPersonIsToldAndCanBringItBack(CapturedOutput output) {
    broken = true;
    publish("order-4");
    awaitStatus("FAILED");

    for (int attempt = 2; attempt <= 8; attempt++) {
      CLOCK.advance(Duration.ofMinutes(64));
      assertThat(retry.run()).as("try %d", attempt).isEqualTo(1);
      awaitStatus("FAILED");
    }
    for (int i = 0; i < 3; i++) {
      CLOCK.advance(Duration.ofMinutes(64));
      assertThat(retry.run()).isZero();
    }

    assertThat(SEEN).hasSize(8);
    assertThat(statuses()).containsExactly("ABANDONED");
    assertThat(Logs.withEvent(output, "event_given_up"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("ERROR");
              assertThat(line.path("listener").asString()).isEqualTo(LISTENER);
              assertThat(line.path("eventType").asString()).endsWith("SamplePlaced");
              assertThat(line.path("eventId").asString()).isEqualTo(onlyId().toString());
            });

    broken = false;
    // The statement that api/README.md gives.
    database.update(
        "UPDATE platform.event_publication SET status = 'FAILED', completion_attempts = 1,"
            + " completion_date = NULL WHERE id = ?",
        onlyId());
    assertThat(retry.run()).isEqualTo(1);
    awaitStatus("COMPLETED");
  }

  /** A server that loses its power cannot say that it did not finish. */
  @ParameterizedTest
  @ValueSource(strings = {"PUBLISHED", "PROCESSING", "RESUBMITTED"})
  void whatADeadServerLeftIsDeliveredByAnother(String status) {
    store(placed("order-5"), LISTENER, status, 1, Duration.ZERO);

    CLOCK.advance(Duration.ofMinutes(4));
    assertThat(retry.run()).as("it may still be at work").isZero();
    CLOCK.advance(Duration.ofMinutes(2));
    assertThat(retry.run()).isEqualTo(1);

    awaitStatus("COMPLETED");
    assertThat(customersWithPoints()).containsExactly("order-5");
  }

  /** The points were given, and the server died before it could say so. */
  @Test
  void theSameEventTwiceHasOneEffect() {
    publish("order-6");
    awaitStatus("COMPLETED");

    database.update(
        "UPDATE platform.event_publication SET status = 'FAILED', completion_date = NULL");
    CLOCK.advance(Duration.ofMinutes(1));
    assertThat(retry.run()).isEqualTo(1);
    awaitStatus("COMPLETED");

    assertThat(SEEN).hasSize(2);
    assertThat(customersWithPoints()).containsExactly("order-6");
  }

  /** A release that renames or changes an event leaves the waiting ones behind. */
  @Test
  void anEventNobodyUnderstandsHoldsUpNoOtherAndIsReported(CapturedOutput output) {
    String unknownType = store("com.polluxkart.Renamed", "{}", LISTENER, "FAILED", 1, Duration.ZERO);
    String unreadable =
        store(SamplePlaced.class.getName(), "{\"at\":\"soon\"}", LISTENER, "FAILED", 1, Duration.ZERO);
    String nobodyListens = store(placed("order-7"), "sample.renamed", "FAILED", 1, Duration.ZERO);
    store(placed("order-8"), LISTENER, "FAILED", 1, Duration.ZERO);

    CLOCK.advance(Duration.ofMinutes(1));
    runSkippingFailures();
    runSkippingFailures();
    await().untilAsserted(() -> assertThat(customersWithPoints()).containsExactly("order-8"));

    for (int i = 0; i < 40; i++) {
      CLOCK.advance(Duration.ofMinutes(64));
      runSkippingFailures();
    }
    assertThat(Logs.withEvent(output, "event_given_up"))
        .extracting(line -> line.path("eventId").asString())
        .containsExactlyInAnyOrder(unknownType, unreadable, nobodyListens);
  }

  /** One broken listener with many waiting events must not use up every turn. */
  @Test
  void manyWaitingEventsDoNotHoldUpAnother() {
    for (int i = 0; i < 150; i++) {
      store(placed("waits-" + i), LISTENER, "FAILED", 7, Duration.ofHours(2));
    }
    database.update(
        "UPDATE platform.event_publication SET last_resubmission_date = ?",
        Timestamp.from(CLOCK.instant()));
    store(placed("order-9"), LISTENER, "FAILED", 1, Duration.ZERO);

    CLOCK.advance(Duration.ofMinutes(1));

    assertThat(retry.run()).isEqualTo(1);
    await().untilAsserted(() -> assertThat(customersWithPoints()).containsExactly("order-9"));
  }

  @Test
  void finishedEventsAreDeletedAfterThirtyDaysAndOthersNever() {
    for (String status : List.of("COMPLETED", "ABANDONED", "FAILED")) {
      for (int days : List.of(29, 31)) {
        store(placed(status + days), LISTENER, status, 1, Duration.ofDays(days));
      }
    }
    database.update(
        "UPDATE platform.event_publication SET completion_date = publication_date"
            + " WHERE status <> 'FAILED'");

    assertThat(cleanup.run()).isEqualTo(1);

    assertThat(
            database.queryForList(
                "SELECT serialized_event::json ->> 'id' FROM platform.event_publication",
                String.class))
        .containsExactlyInAnyOrder("COMPLETED29", "ABANDONED29", "ABANDONED31", "FAILED29", "FAILED31");
  }

  private static SamplePlaced placed(String id) {
    return new SamplePlaced(id, new Money(199_900), CLOCK.instant());
  }

  private void publish(String id) {
    inATransaction(() -> events.publishEvent(placed(id)));
  }

  private void inATransaction(Runnable change) {
    new TransactionTemplate(transactions).executeWithoutResult(status -> change.run());
  }

  /** The job's own failure is logged by whoever runs it, and the next run goes on. */
  private void runSkippingFailures() {
    try {
      retry.run();
    } catch (RuntimeException e) {
      // As JobRunner does.
    }
  }

  private String store(
      SamplePlaced event, String listener, String status, int tries, Duration age) {
    String json =
        "{\"id\":\"%s\",\"total\":{\"paise\":199900},\"at\":\"%s\"}"
            .formatted(event.id(), event.at());
    return store(SamplePlaced.class.getName(), json, listener, status, tries, age);
  }

  private String store(
      String type, String json, String listener, String status, int tries, Duration age) {
    var id = UUID.randomUUID();
    var at = Timestamp.from(CLOCK.instant().minus(age));
    database.update(
        "INSERT INTO platform.event_publication (id, listener_id, event_type, serialized_event,"
            + " publication_date, status, completion_attempts, last_resubmission_date)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        id, listener, type, json, at, status, tries, at);
    return id.toString();
  }

  private void awaitStatus(String status) {
    await().untilAsserted(() -> assertThat(statuses()).containsExactly(status));
  }

  private List<String> statuses() {
    return database.queryForList("SELECT status FROM platform.event_publication", String.class);
  }

  private UUID onlyId() {
    return database.queryForObject("SELECT id FROM platform.event_publication", UUID.class);
  }

  private List<String> customersWithPoints() {
    return database.queryForList("SELECT order_id FROM sample.points", String.class);
  }

  static class Points {

    private final JdbcTemplate database;

    Points(JdbcTemplate database) {
      this.database = database;
    }

    @ApplicationModuleListener(id = LISTENER)
    void on(SamplePlaced event) {
      database.update(
          "INSERT INTO sample.points VALUES (?) ON CONFLICT DO NOTHING", event.id());
      SEEN.add(event);
      if (broken) {
        throw new IllegalStateException("no points today");
      }
    }
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Shop {

    @Bean
    Points points(JdbcTemplate database) {
      return new Points(database);
    }

    @Bean
    @Primary
    Clock movableClock() {
      return CLOCK;
    }
  }
}
