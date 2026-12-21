package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * What "low" means, who may change it, and the event that says that a version ran low, over a real
 * database with the rights of the running shop. Every test begins with a limit of 3.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class LowStockTest {

  private static final String STOCK = "/api/v1/admin/inventory/stock";
  private static final String LIMIT = "/api/v1/admin/inventory/low-stock-limit";
  private static final String LISTENER = "inventory.note_stock_low";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;

  private Person admin;
  private Browser browser;
  private final String sku = UUID.randomUUID().toString();

  @BeforeEach
  void aLimitOfThree() {
    admin = people.admin(port);
    browser = admin.browser();
    database.update("UPDATE inventory.low_stock_limit SET units = 3");
  }

  @AfterEach
  void theLimitAsItBegins() {
    database.update("UPDATE inventory.low_stock_limit SET units = 3");
  }

  @Test
  void anAdminReadsAndChangesTheLimit() {
    JsonNode before = limit();
    assertThat(before.path("units").asInt()).isEqualTo(3);

    Answer answer = changeLimit(before.path("version").asLong(), 5);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode after = limit();
    assertThat(after.path("units").asInt()).isEqualTo(5);
    assertThat(after.path("version").asLong()).isEqualTo(before.path("version").asLong() + 1);
    assertThat(changesOfTheLimitBy(admin, 1)).containsExactly("LOW_STOCK_LIMIT 3->5");
  }

  /** A save that changes nothing leaves no trace. */
  @Test
  void aSaveWithTheSameLimitChangesNothing() {
    JsonNode before = limit();

    Answer answer = changeLimit(before.path("version").asLong(), 3);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    assertThat(limit()).isEqualTo(before);
    assertThat(changeLimit(before.path("version").asLong(), 4).status()).isEqualTo(204);
    assertThat(changesOfTheLimitBy(admin, 1)).containsExactly("LOW_STOCK_LIMIT 3->4");
  }

  /** The second admin saw an older limit, and must not undo what the first one saved. */
  @Test
  void anAdminWhoSawAnOlderLimitIsRefused() throws Exception {
    long version = limit().path("version").asLong();
    Browser other = people.admin(port).browser();

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.put(LIMIT + "?version=" + version, Map.of("units", 5)),
            () -> other.put(LIMIT + "?version=" + version, Map.of("units", 7)));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    Answer refused = answers.stream().filter(one -> one.status() == 409).findFirst().orElseThrow();
    assertThat(refused.code()).isEqualTo("concurrent_update");
    assertThat(limit().path("version").asLong()).isEqualTo(version + 1);
    assertThat(changeLimit(version, 9).code()).isEqualTo("concurrent_update");
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"units\": -1}", "{\"units\": 1001}", "{}", "{\"units\": \"many\"}"})
  void aLimitMustMakeSense(String body) {
    long version = limit().path("version").asLong();

    Answer answer = browser.put(LIMIT + "?version=" + version, JSON.readValue(body, Map.class));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(limit().path("units").asInt()).isEqualTo(3);
  }

  @Test
  void zeroAndOneThousandAreLimitsToo() {
    assertThat(changeLimit(limit().path("version").asLong(), 0).status()).isEqualTo(204);
    assertThat(limit().path("units").asInt()).isZero();
    assertThat(changeLimit(limit().path("version").asLong(), 1000).status()).isEqualTo(204);
    assertThat(limit().path("units").asInt()).isEqualTo(1000);
  }

  @Test
  void aChangeNeedsTheVersionThatTheAdminSaw() {
    Answer answer = browser.put(LIMIT, Map.of("units", 5));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(limit().path("units").asInt()).isEqualTo(3);
  }

  /** There is one limit. The shop changes it, and never adds a second one or takes it away. */
  @Test
  void theShopKeepsExactlyOneLimit() {
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('inventory.low_stock_limit', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("SELECT UPDATE");
    assertThat(database.queryForObject("SELECT count(*) FROM inventory.low_stock_limit", Long.class))
        .isEqualTo(1);
    assertThatThrownBy(() -> database.update("DELETE FROM inventory.low_stock_limit"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** What a new shop begins with. The tests set the limit themselves, so they ask the table for it. */
  @Test
  void aNewShopRunsLowAtThree() {
    String start =
        """
        SELECT column_default FROM information_schema.columns
         WHERE table_schema = 'inventory' AND table_name = 'low_stock_limit' AND column_name = 'units'
        """;

    assertThat(database.queryForObject(start, String.class)).isEqualTo("3");
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 1001})
  void theDatabaseRefusesALimitOutOfRange(int units) {
    assertThatThrownBy(
            () -> database.update("UPDATE inventory.low_stock_limit SET units = ?", units))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"low_stock_limit_units_range\"");
  }

  /**
   * The event comes when a movement takes the number to the limit or below, and again only after it rose
   * above the limit. With a limit of 3, 3 is low and 4 is not.
   */
  @Test
  void aVersionRunsLowOnceEachTimeItFallsToTheLimit() {
    receive(sku, 5);
    adjust(sku, -1);
    assertThat(events(sku)).isEmpty();

    adjust(sku, -1);
    assertThat(events(sku)).hasSize(1);
    adjust(sku, -1);
    receive(sku, 1);
    assertThat(events(sku)).as("it stayed low").hasSize(1);

    receive(sku, 1);
    adjust(sku, -2);
    assertThat(events(sku)).as("it rose to 4 and fell again").hasSize(2);
  }

  @Test
  void theEventSaysWhatHappened() {
    receive(sku, 4);
    String movement = movementIdIn(adjust(sku, -1));

    JsonNode event = events(sku).getFirst();

    assertThat(event.path("sku").path("value").asString()).isEqualTo(sku);
    assertThat(event.path("available").asInt()).isEqualTo(3);
    assertThat(event.path("onHand").asInt()).isEqualTo(3);
    assertThat(event.path("reserved").asInt()).isZero();
    assertThat(event.path("limit").asInt()).isEqualTo(3);
    assertThat(event.path("movement").asString()).isEqualTo(movement);
  }

  /** What runs out for shoppers is what is not held for orders yet. */
  @Test
  void itCountsWhatCanStillBeSold() {
    receive(sku, 6);
    reserve(sku, 2);

    adjust(sku, -1);

    assertThat(events(sku)).hasSize(1);
    assertThat(events(sku).getFirst().path("onHand").asInt()).isEqualTo(5);
    assertThat(events(sku).getFirst().path("reserved").asInt()).isEqualTo(2);
    assertThat(events(sku).getFirst().path("available").asInt()).isEqualTo(3);
  }

  @Test
  void aVersionThatSellsOutFromFarAboveRunsLowOnce() {
    receive(sku, 10);

    adjust(sku, -10);

    assertThat(events(sku)).extracting(event -> event.path("available").asInt()).containsExactly(0);
  }

  /** A version that comes from nothing, or stays above the limit, is never reported. */
  @Test
  void receiptsNeverReportAnything() {
    receive(sku, 2);
    receive(sku, 1);
    receive(sku, 10);
    adjust(sku, -9);

    assertThat(events(sku)).isEmpty();
  }

  @Test
  void aRefusedChangeReportsNothing() {
    receive(sku, 5);

    Answer refused = adjust(sku, -6);

    assertThat(refused.status()).isEqualTo(409);
    assertThat(events(sku)).isEmpty();
  }

  @Test
  void aChangeSentTwiceRunsLowOnce() {
    receive(sku, 5);
    String key = UUID.randomUUID().toString();
    Map<String, Object> body = Map.of("change", -3, "cause", "LOST");

    browser.postOnce(STOCK + "/" + sku + "/adjustments", key, body);
    browser.postOnce(STOCK + "/" + sku + "/adjustments", key, body);

    assertThat(events(sku)).hasSize(1);
  }

  /**
   * Versions run low or stop running low at once when the limit changes, and the page shows that. Nothing
   * is published, because no movement made them run low.
   */
  @Test
  void aChangeOfTheLimitPublishesNothing() {
    receive(sku, 3);
    setLimit(2);

    setLimit(5);
    adjust(sku, -1);
    assertThat(events(sku)).as("it was low already").isEmpty();

    receive(sku, 4);
    adjust(sku, -1);
    assertThat(events(sku)).hasSize(1);
    assertThat(events(sku).getFirst().path("limit").asInt()).isEqualTo(5);
  }

  /** It is written once the movement is saved, so an alarm or the dashboard can count it later. */
  @Test
  void eachTimeIsALineInTheLog(CapturedOutput output) {
    receive(sku, 6);
    reserve(sku, 2);
    adjust(sku, -4);

    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(
            () ->
                assertThat(Logs.withEvent(output, "stock_low"))
                    .anySatisfy(
                        line -> {
                          assertThat(line.path("skuId").asString()).isEqualTo(sku);
                          assertThat(line.path("available").asInt()).isZero();
                          assertThat(line.path("limit").asInt()).isEqualTo(3);
                        }));
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> assertThat(statesOfEvents(sku)).containsExactly("COMPLETED"));
  }

  /**
   * Admins take units away and receive new ones at the same moment. However the database orders them,
   * there is exactly one event for each time that the history goes from above the limit to the limit or
   * below.
   */
  @Test
  void manyMovementsAtOnceRunLowExactlyOncePerCrossing() throws Exception {
    List<Browser> admins =
        IntStream.range(0, 4).mapToObj(i -> people.admin(port).browser()).toList();
    int crossings = 0;
    for (int round = 0; round < 6; round++) {
      String version = UUID.randomUUID().toString();
      receive(version, 8);
      var start = new CountDownLatch(1);
      var work = new ArrayList<Callable<Answer>>();
      for (int i = 0; i < 8; i++) {
        Browser who = admins.get(i % admins.size());
        work.add(() -> whenStarted(start, () -> adjustAs(who, version, -2)));
      }
      for (int i = 0; i < 4; i++) {
        Browser who = admins.get(i % admins.size());
        work.add(() -> whenStarted(start, () -> receiveAs(who, version, 2)));
      }

      try (var threads = Executors.newFixedThreadPool(work.size())) {
        List<Future<Answer>> running = work.stream().map(threads::submit).toList();
        start.countDown();
        for (Future<Answer> answer : running) {
          assertThat(answer.get().status()).isIn(201, 409);
        }
      }

      int expected = crossingsInTheHistoryOf(version);
      assertThat(events(version)).as("round " + round).hasSize(expected);
      crossings += expected;
    }
    assertThat(crossings).isPositive();
  }

  private JsonNode limit() {
    Answer answer = browser.get(LIMIT);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private Answer changeLimit(long version, int units) {
    return browser.put(LIMIT + "?version=" + version, Map.of("units", units));
  }

  private void setLimit(int units) {
    assertThat(changeLimit(limit().path("version").asLong(), units).status()).isEqualTo(204);
  }

  private void receive(String version, int quantity) {
    Answer answer = receiveAs(browser, version, quantity);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
  }

  private static Answer receiveAs(Browser who, String version, int quantity) {
    return who.postOnce(
        STOCK + "/" + version + "/receipts",
        UUID.randomUUID().toString(),
        Map.of("quantity", quantity));
  }

  private Answer adjust(String version, int change) {
    return adjustAs(browser, version, change);
  }

  private static Answer adjustAs(Browser who, String version, int change) {
    return who.postOnce(
        STOCK + "/" + version + "/adjustments",
        UUID.randomUUID().toString(),
        Map.of("change", change, "cause", "COUNT_CORRECTION"));
  }

  private static Answer whenStarted(CountDownLatch start, Callable<Answer> work) throws Exception {
    start.await();
    return work.call();
  }

  /** As an order will do it, once orders exist. */
  private void reserve(String version, int units) {
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?::uuid, 'RESERVE', 0, ?, gen_random_uuid())
        """,
        version,
        units);
  }

  private static String movementIdIn(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("movement").path("id").asString();
  }

  /** Each one is stored with the movement that caused it, in the same transaction. */
  private List<JsonNode> events(String version) {
    return database
        .queryForList(
            """
            SELECT serialized_event FROM platform.event_publication
             WHERE listener_id = ? AND serialized_event::jsonb #>> '{sku,value}' = ?
             ORDER BY publication_date
            """,
            String.class,
            LISTENER,
            version)
        .stream()
        .map(JSON::readTree)
        .toList();
  }

  private List<String> statesOfEvents(String version) {
    return database.queryForList(
        """
        SELECT status FROM platform.event_publication
         WHERE listener_id = ? AND serialized_event::jsonb #>> '{sku,value}' = ?
        """,
        String.class,
        LISTENER,
        version);
  }

  /** From the history alone, in the order in which the movements happened. */
  private int crossingsInTheHistoryOf(String version) {
    List<Map<String, Object>> rows =
        database.queryForList(
            """
            SELECT (on_hand_after - delta_on_hand) - (reserved_after - delta_reserved) AS before,
                   on_hand_after - reserved_after AS after
              FROM inventory.stock_movements WHERE sku_id = ?::uuid ORDER BY id
            """,
            version);
    int limit = 3;
    return (int)
        rows.stream()
            .filter(row -> (int) row.get("before") > limit && (int) row.get("after") <= limit)
            .count();
  }

  /** The limit belongs to the whole shop, so its entries have no subject. */
  private List<String> changesOfTheLimitBy(Person who, int expected) {
    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    database.queryForList(
                        """
                        SELECT format('%s %s->%s', change ->> 'field', change ->> 'before',
                                      change ->> 'after')
                          FROM audit.audit_log, jsonb_array_elements(changes) change
                         WHERE action = 'LOW_STOCK_LIMIT_CHANGED' AND subject IS NULL
                           AND actor = 'ADMIN' AND actor_id = ?
                         ORDER BY happened_at
                        """,
                        String.class,
                        who.id()),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }
}
