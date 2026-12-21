package com.polluxkart.inventory;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.inventory.internal.Cause;
import com.polluxkart.inventory.internal.Movement;
import com.polluxkart.inventory.internal.Reason;
import com.polluxkart.inventory.internal.persistence.StockBook;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * How admins keep the stock of each version of a product, over a real database with the rights of the
 * running shop. Nothing can be deleted from the history, so every test makes versions of its own.
 */
@IntegrationTest
class StockTest {

  private static final String STOCK = "/api/v1/admin/inventory/stock";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private Statements statements;
  @Autowired private StockBook book;

  private Person admin;
  private Browser browser;
  private final String sku = UUID.randomUUID().toString();

  @BeforeEach
  void signIn() {
    admin = people.admin(port);
    browser = admin.browser();
  }

  @Test
  void aReceiptAddsUnitsAndIsWrittenDown() {
    Instant before = Instant.now();
    Answer answer = receive(sku, 10, "Bill 42 from Acme");

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    JsonNode movement = JSON.readTree(answer.body()).required("movement");
    assertThat(lineOf(movement)).isEqualTo("RECEIPT +10, then 10 and 0 held: Bill 42 from Acme");
    assertThat(movement.path("admin").asString()).isEqualTo(admin.id().toString());
    // The clock of the database may differ a little from ours.
    assertThat(Instant.parse(movement.path("at").asString()))
        .isBetween(before.minusSeconds(5), Instant.now().plusSeconds(5));
    assertThat(numbers(sku)).isEqualTo("10 on hand, 0 held");
    assertThat(browser.get(STOCK + "?sku=" + sku).body())
        .isEqualTo(
            "{\"items\":[{\"sku\":\"" + sku + "\",\"onHand\":10,\"reserved\":0,\"available\":10}]}");
    assertThat(history(sku)).containsExactly(movement);
  }

  @Test
  void aVersionWithoutMovementsHasNothingAndGetsNoRow() {
    String other = UUID.randomUUID().toString();
    receive(other, 4, null);

    JsonNode items =
        JSON.readTree(browser.get(STOCK + "?sku=" + sku + "&sku=" + other + "&sku=" + sku).body())
            .required("items");

    assertThat(items.toString())
        .isEqualTo(
            "[{\"sku\":\"%s\",\"onHand\":0,\"reserved\":0,\"available\":0},{\"sku\":\"%s\",\"onHand\":4,\"reserved\":0,\"available\":4}]"
                .formatted(sku, other));
    assertThat(numbers(sku)).isEqualTo("no row");
    assertThat(history(sku)).isEmpty();
  }

  @Test
  void anAdjustmentCorrectsTheNumberAndSaysWhy() {
    receive(sku, 10, null);

    assertThat(adjust(sku, -2, "DAMAGED", null).status()).isEqualTo(201);
    assertThat(adjust(sku, 1, "COUNT_CORRECTION", "One stood behind the shelf").status())
        .isEqualTo(201);

    assertThat(numbers(sku)).isEqualTo("9 on hand, 0 held");
    assertThat(history(sku))
        .extracting(StockTest::lineOf)
        .containsExactly(
            "ADJUSTMENT COUNT_CORRECTION +1, then 9 and 0 held: One stood behind the shelf",
            "ADJUSTMENT DAMAGED -2, then 8 and 0 held",
            "RECEIPT +10, then 10 and 0 held");
  }

  @Test
  void nothingFallsBelowZeroOrBelowWhatIsHeldForOrders() {
    receive(sku, 3, null);
    reserve(sku, 2);

    assertTooLow(adjust(sku, -2, "LOST", null));
    assertThat(numbers(sku)).isEqualTo("3 on hand, 2 held");

    assertThat(adjust(sku, -1, "LOST", null).status()).isEqualTo(201);
    assertThat(numbers(sku)).isEqualTo("2 on hand, 2 held");
    assertTooLow(adjust(sku, -1, "LOST", null));
    assertThat(history(sku))
        .extracting(StockTest::lineOf)
        .containsExactly(
            "ADJUSTMENT LOST -1, then 2 and 2 held",
            "RESERVE +0 and 2 held, then 3 and 2 held",
            "RECEIPT +3, then 3 and 0 held");
  }

  @Test
  void aVersionThatHasNothingCannotLoseAnything() {
    assertTooLow(adjust(sku, -1, "DAMAGED", null));

    assertThat(numbers(sku)).isEqualTo("no row");
    assertThat(history(sku)).isEmpty();
  }

  @Test
  void damageAndLossOnlyTakeUnitsAway() {
    receive(sku, 5, null);

    for (String cause : List.of("DAMAGED", "LOST")) {
      Answer answer = adjust(sku, 1, cause, null);
      assertThat(answer.status()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("cause_does_not_fit");
    }
    assertThat(numbers(sku)).isEqualTo("5 on hand, 0 held");
  }

  @Test
  void anotherCauseSaysWhatHappened() {
    receive(sku, 5, null);

    Answer withoutNote = adjust(sku, -1, "OTHER", " ");
    assertThat(withoutNote.status()).isEqualTo(400);
    assertThat(withoutNote.code()).isEqualTo("note_needed");
    assertThat(adjust(sku, -1, "OTHER", "Shown at the fair, and gone").status()).isEqualTo(201);

    assertThat(numbers(sku)).isEqualTo("4 on hand, 0 held");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          receipts    | {"quantity": 0}                                  | quantity
          receipts    | {"quantity": -3}                                 | quantity
          receipts    | {"quantity": 10001}                              | quantity
          receipts    | {}                                               | quantity
          receipts    | {"quantity": 1, "note": "%501"}                  | note
          adjustments | {"change": 0, "cause": "LOST"}                   | change
          adjustments | {"change": -10001, "cause": "LOST"}              | change
          adjustments | {"change": 1}                                    | cause
          adjustments | {"change": -1, "cause": "LOST", "note": "%501"}  | note
          """)
  void aFormNeedsSensibleValues(String what, String body, String field) {
    Answer answer = send(what, UUID.randomUUID().toString(), withLongNotes(body));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(JSON.readTree(answer.body()).path("errors").path(0).path("field").asString())
        .isEqualTo(field);
    assertThat(numbers(sku)).isEqualTo("no row");
  }

  @Test
  void aNoteOf500LettersIsFine() {
    assertThat(receive(sku, 1, "a".repeat(500)).status()).isEqualTo(201);
  }

  @Test
  void aNoteOfOnlySpacesIsNoNote() {
    Answer answer = receive(sku, 1, "   ");

    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    assertThat(JSON.readTree(answer.body()).required("movement").path("note").isNull()).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "abc"})
  void aChangeNeedsAKeyThatMakesItCountOnce(String key) {
    Answer answer =
        key.isEmpty()
            ? browser.post(STOCK + "/" + sku + "/receipts", Map.of("quantity", 1))
            : browser.postOnce(STOCK + "/" + sku + "/receipts", key, Map.of("quantity", 1));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(numbers(sku)).isEqualTo("no row");
  }

  /** Before the cart (#125) found it, 1.5 units counted as 1 and "2" as 2, and nobody saw it. */
  @ParameterizedTest
  @ValueSource(strings = {"{\"quantity\": 1.5}", "{\"quantity\": \"2\"}", "{\"quantity\": 2.0}"})
  void aNumberOfUnitsIsAWholeNumber(String body) {
    Answer answer = send("receipts", UUID.randomUUID().toString(), body);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("malformed_body");
    assertThat(numbers(sku)).isEqualTo("no row");
  }

  @Test
  void anUnknownCauseIsRefused() {
    Answer answer = send("adjustments", UUID.randomUUID().toString(), "{\"change\": -1, \"cause\": \"BROKEN\"}");

    assertThat(answer.status()).isEqualTo(400);
    assertThat(numbers(sku)).isEqualTo("no row");
  }

  /** The network can fail after the shop has saved it, and then the form sends it again. */
  @Test
  void aChangeSentTwiceCountsOnce() {
    String key = UUID.randomUUID().toString();

    Answer first = send("receipts", key, "{\"quantity\": 10, \"note\": \"Bill 7\"}");
    Answer second = send("receipts", key, "{\"quantity\": 10, \"note\": \" Bill 7 \"}");

    assertThat(first.status()).isEqualTo(201);
    assertThat(second.status()).isEqualTo(201);
    assertThat(second.body()).isEqualTo(first.body());
    assertThat(numbers(sku)).isEqualTo("10 on hand, 0 held");
    assertThat(history(sku)).hasSize(1);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "receipts|{\"quantity\": 11, \"note\": \"Bill 7\"}",
        "receipts|{\"quantity\": 10}",
        "adjustments|{\"change\": 10, \"cause\": \"COUNT_CORRECTION\", \"note\": \"Bill 7\"}"
      })
  void aKeyIsForOneChangeOnly(String other) {
    String key = UUID.randomUUID().toString();
    send("receipts", key, "{\"quantity\": 10, \"note\": \"Bill 7\"}");

    String[] parts = other.split("\\|");
    Answer answer = send(parts[0], key, parts[1]);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("idempotency_key_reused");
    assertThat(numbers(sku)).isEqualTo("10 on hand, 0 held");
  }

  @Test
  void aKeyIsForOneVersionOnly() {
    String key = UUID.randomUUID().toString();
    String other = UUID.randomUUID().toString();
    browser.postOnce(STOCK + "/" + sku + "/receipts", key, Map.of("quantity", 10));

    Answer answer = browser.postOnce(STOCK + "/" + other + "/receipts", key, Map.of("quantity", 10));

    assertThat(answer.code()).isEqualTo("idempotency_key_reused");
    assertThat(numbers(other)).isEqualTo("no row");
  }

  /** The second waits for the first, and then answers what the first saved. */
  @Test
  void aChangeSentTwiceAtTheSameMomentCountsOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      String version = UUID.randomUUID().toString();
      String key = UUID.randomUUID().toString();
      String path = STOCK + "/" + version + "/receipts";

      List<Answer> answers =
          atOnce(
              () -> browser.postOnce(path, key, Map.of("quantity", 5)),
              () -> browser.postOnce(path, key, Map.of("quantity", 5)));

      assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
      assertThat(answers.get(1).body()).isEqualTo(answers.get(0).body());
      assertThat(numbers(version)).isEqualTo("5 on hand, 0 held");
    }
  }

  /** It took the last units, so it could not happen a second time. It still gets its first answer. */
  @Test
  void aChangeThatTookTheLastUnitsCountsOnceWhenSentAgain() {
    receive(sku, 5, null);
    String key = UUID.randomUUID().toString();

    Answer first = send("adjustments", key, "{\"change\": -5, \"cause\": \"LOST\"}");
    Answer again = send("adjustments", key, "{\"change\": -5, \"cause\": \"LOST\"}");

    assertThat(first.status()).as(first.body()).isEqualTo(201);
    assertThat(again.status()).as(again.body()).isEqualTo(201);
    assertThat(again.body()).isEqualTo(first.body());
    assertThat(numbers(sku)).isEqualTo("0 on hand, 0 held");
  }

  /**
   * A double press on "Take them away" for the last units. The second waits for the stock row, and the
   * database would refuse it as too low before it notices that its key is taken.
   */
  @Test
  void aChangeThatTakesTheLastUnitsSentTwiceAtTheSameMomentCountsOnce() throws Exception {
    for (int round = 0; round < 10; round++) {
      String version = UUID.randomUUID().toString();
      receive(version, 5, null);
      String key = UUID.randomUUID().toString();
      String path = STOCK + "/" + version + "/adjustments";
      Map<String, Object> body = Map.of("change", -5, "cause", "LOST");

      List<Answer> answers =
          atOnce(() -> browser.postOnce(path, key, body), () -> browser.postOnce(path, key, body));

      assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
      assertThat(answers.get(1).body()).isEqualTo(answers.get(0).body());
      assertThat(numbers(version)).isEqualTo("0 on hand, 0 held");
    }
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE inventory.stock SET on_hand = 100",
        "INSERT INTO inventory.stock (sku_id, on_hand) VALUES (gen_random_uuid(), 100)",
        "DELETE FROM inventory.stock",
        "TRUNCATE inventory.stock",
        "UPDATE inventory.stock_movements SET note = 'never happened'",
        "DELETE FROM inventory.stock_movements",
        "TRUNCATE inventory.stock_movements",
        "ALTER TABLE inventory.stock_movements DISABLE TRIGGER ALL",
        "DROP TRIGGER stock_movements_apply ON inventory.stock_movements"
      })
  void theShopCannotChangeANumberOrTheHistoryItself(String sql) {
    receive(sku, 1, null);

    assertThatThrownBy(() -> database.execute(sql))
        .isInstanceOf(DataAccessException.class)
        .hasMessageMatching("(?s).*(permission denied|must be owner).*");
    assertThat(numbers(sku)).isEqualTo("1 on hand, 0 held");
  }

  /**
   * The function of the trigger changes stock rows with the rights of their owner. Only the trigger may
   * run it: with a table of its own, the shop could otherwise change a number without a movement.
   */
  @Test
  void theShopCannotRunTheFunctionOfTheTrigger() {
    String sql = "SELECT has_function_privilege('inventory.apply_stock_movement()', 'EXECUTE')";

    assertThat(database.queryForObject(sql, Boolean.class)).isFalse();
  }

  /**
   * Our code asks for most of this first. A mistake in it, or a later service that writes movements, must
   * not reach the numbers. Each row comes after a receipt of 10 units.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '"',
      textBlock =
          """
          stock_on_hand_not_negative         | 'ADJUSTMENT', -11, 0, 'DAMAGED', :admin, null, null, :key
          stock_reserved_within_on_hand      | 'RESERVE', 0, 11, null, null, :order, null, null
          stock_reserved_not_negative        | 'RELEASE', 0, -1, null, null, :order, null, null
          stock_movements_changes_something  | 'ADJUSTMENT', 0, 0, 'OTHER', :admin, null, 'x', :key
          stock_movements_shape              | 'RECEIPT', -1, 0, null, :admin, null, null, :key
          stock_movements_shape              | 'RESERVE', 1, 1, null, null, :order, null, null
          stock_movements_shape              | 'SALE', -1, 0, null, null, :order, null, null
          stock_movements_shape              | 'ADJUSTMENT', 1, 1, 'OTHER', :admin, null, 'x', :key
          stock_movements_by_whom            | 'RECEIPT', 1, 0, null, null, null, null, :key
          stock_movements_by_whom            | 'RECEIPT', 1, 0, null, :admin, null, null, null
          stock_movements_by_whom            | 'RECEIPT', 1, 0, null, :admin, :order, null, :key
          stock_movements_by_whom            | 'RESERVE', 0, 1, null, :admin, null, null, null
          stock_movements_cause_fits         | 'RECEIPT', 1, 0, 'OTHER', :admin, null, 'x', :key
          stock_movements_cause_fits         | 'ADJUSTMENT', 1, 0, null, :admin, null, null, :key
          stock_movements_cause_fits         | 'ADJUSTMENT', 1, 0, 'LOST', :admin, null, null, :key
          stock_movements_cause_fits         | 'ADJUSTMENT', -1, 0, 'OTHER', :admin, null, null, :key
          stock_movements_cause_known        | 'ADJUSTMENT', -1, 0, 'BROKEN', :admin, null, null, :key
          stock_movements_reason_known       | 'GIFT', 1, 0, null, null, :order, null, null
          stock_movements_note_length        | 'RECEIPT', 1, 0, null, :admin, null, '', :key
          stock_movements_note_length        | 'RECEIPT', 1, 0, null, :admin, null, repeat('a', 501), :key
          stock_movements_idempotency_key_uq | 'RECEIPT', 1, 0, null, :admin, null, null, :first
          """)
  void theDatabaseRefusesAMovementThatBreaksARule(String rule, String values) {
    UUID first = UUID.randomUUID();
    write("'RECEIPT', 10, 0, null, :admin, null, null, :first".replace(":first", quoted(first)));

    assertThatThrownBy(() -> write(values.replace(":first", quoted(first))))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("\"" + rule + "\"");
    assertThat(numbers(sku)).isEqualTo("10 on hand, 0 held");
    assertThat(history(sku)).hasSize(1);
  }

  /** So that a later movement of a version always has a later id, which the pages of the history need. */
  /** Only a rule of the numbers means "too few". Any other refusal is a mistake in our code, and must be loud. */
  @Test
  void onlyARuleOfTheNumbersMeansTooFew() {
    var broken =
        Movement.Change.byAdmin(
            UUID.fromString(sku),
            Reason.RECEIPT,
            Cause.DAMAGED,
            1,
            UUID.randomUUID(),
            null,
            UUID.randomUUID());

    assertThatThrownBy(() -> book.write(broken))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("stock_movements_cause_fits");
    assertThat(numbers(sku)).isEqualTo("no row");
  }

  @Test
  void theDatabaseGivesEachMovementItsIdAndTime() {
    Instant before = Instant.now();
    UUID key = UUID.randomUUID();

    database.update(
        """
        INSERT INTO inventory.stock_movements
               (id, created_at, sku_id, reason, delta_on_hand, on_hand_after, reserved_after,
                actor_id, idempotency_key)
        VALUES ('00000000-0000-7000-8000-000000000000', '2000-01-01T00:00:00Z', ?::uuid, 'RECEIPT', 3, 99,
                99, ?, ?)
        """,
        sku,
        admin.id(),
        key);

    Map<String, Object> row =
        database.queryForMap(
            "SELECT * FROM inventory.stock_movements WHERE idempotency_key = ?", key);
    assertThat(row.get("id").toString()).isNotEqualTo("00000000-0000-7000-8000-000000000000");
    assertThat(((Timestamp) row.get("created_at")).toInstant()).isAfterOrEqualTo(before.minusSeconds(5));
    assertThat(row).containsEntry("on_hand_after", 3).containsEntry("reserved_after", 0);
    assertThat(numbers(sku)).isEqualTo("3 on hand, 0 held");
  }

  /**
   * Admins take units away and receive new ones, while orders hold units and give them back, all at the
   * same moment. The numbers never break a rule, and always equal what the history says.
   */
  @Test
  void manyAdminsAndOrdersAtOnceNeverBreakTheNumbers() throws Exception {
    List<Browser> admins =
        IntStream.range(0, 4).mapToObj(i -> people.admin(port).browser()).toList();
    int done = 0;
    int refused = 0;
    for (int round = 0; round < 5; round++) {
      String version = UUID.randomUUID().toString();
      receive(version, 20, null);
      reserve(version, 4);
      var start = new CountDownLatch(1);
      var work = new ArrayList<Callable<Boolean>>();
      for (int i = 0; i < 6; i++) {
        Browser who = admins.get(i % admins.size());
        work.add(() -> isDone(start, () -> adjustAs(who, version, -4)));
      }
      for (int i = 0; i < 2; i++) {
        Browser who = admins.get(i);
        work.add(() -> isDone(start, () -> receiveAs(who, version, 2)));
      }
      for (int i = 0; i < 4; i++) {
        work.add(() -> isDone(start, () -> reserveOrRefuse(version, 3)));
      }
      work.add(() -> isDone(start, () -> releaseOrRefuse(version, 4)));

      List<Boolean> outcomes = new ArrayList<>();
      try (var threads = Executors.newFixedThreadPool(work.size())) {
        List<Future<Boolean>> running = work.stream().map(threads::submit).toList();
        start.countDown();
        for (Future<Boolean> outcome : running) {
          outcomes.add(outcome.get());
        }
      }

      done += (int) outcomes.stream().filter(yes -> yes).count();
      refused += (int) outcomes.stream().filter(yes -> !yes).count();
      assertTheNumbersAreTheHistory(version);
    }
    // Together they ask for more than there is, so some must have been refused.
    assertThat(done).isPositive();
    assertThat(refused).isPositive();
  }

  @Test
  void theHistoryComesInPagesOf50() {
    writeReceipts(sku, 120);

    List<JsonNode> pages = new ArrayList<>();
    String cursor = null;
    for (int page = 0; page < 10; page++) {
      JsonNode answer = page(sku, cursor, null);
      pages.add(answer);
      cursor = answer.path("nextCursor").isNull() ? null : answer.path("nextCursor").asString();
      if (cursor == null) {
        break;
      }
    }

    assertThat(pages).extracting(page -> page.required("items").size()).containsExactly(50, 50, 20);
    List<String> ids = idsIn(pages);
    assertThat(new HashSet<>(ids)).hasSize(120);
    // UUIDs of version 7 sort by their text as PostgreSQL sorts them.
    assertThat(ids).isSortedAccordingTo(Comparator.reverseOrder());
    assertThat(pages.getFirst().required("items").get(0).path("onHandAfter").asInt()).isEqualTo(120);
  }

  @Test
  void aFullLastPageIsTheLast() {
    writeReceipts(sku, 6);

    JsonNode first = page(sku, null, 3);
    JsonNode second = page(sku, first.path("nextCursor").asString(), 3);

    assertThat(first.required("items").size()).isEqualTo(3);
    assertThat(second.required("items").size()).isEqualTo(3);
    assertThat(second.path("nextCursor").isNull()).isTrue();
  }

  /** New movements come before the first page, and never in between. */
  @Test
  void nothingIsMissingOrTwiceWhenMovementsArriveOnTheWay() {
    writeReceipts(sku, 60);

    List<JsonNode> pages = new ArrayList<>();
    JsonNode first = page(sku, null, 25);
    pages.add(first);
    writeReceipts(sku, 10);
    String cursor = first.path("nextCursor").asString();
    for (int page = 0; cursor != null && page < 10; page++) {
      JsonNode answer = page(sku, cursor, 25);
      pages.add(answer);
      cursor = answer.path("nextCursor").isNull() ? null : answer.path("nextCursor").asString();
    }

    List<String> ids = idsIn(pages);
    assertThat(ids).hasSize(60).doesNotHaveDuplicates();
    assertThat(pages.getLast().required("items")).isNotEmpty();
    assertThat(history(sku)).hasSize(70);
  }

  @Test
  void aCursorOrSizeThatMakesNoSenseIsRefused() {
    for (String query : List.of("?cursor=abc", "?size=0", "?size=101")) {
      Answer answer = browser.get(STOCK + "/" + sku + "/movements" + query);
      assertThat(answer.status()).as(query).isEqualTo(400);
    }
  }

  @Test
  void stockOfManyVersionsTakesNoMoreQuestionsThanOfOne() {
    receive(sku, 1, null);
    List<String> many =
        IntStream.range(0, 100).mapToObj(i -> UUID.randomUUID().toString()).toList();

    long one = statements.causedBy(() -> browser.get(STOCK + "?sku=" + sku), "inventory");
    long hundred =
        statements.causedBy(
            () -> browser.get(STOCK + "?sku=" + String.join("&sku=", many)), "inventory");

    assertThat(hundred).isEqualTo(one);
    Answer tooMany = browser.get(STOCK + "?sku=" + String.join("&sku=", many) + "&sku=" + sku);
    assertThat(tooMany.status()).isEqualTo(400);
    assertThat(browser.get(STOCK).status()).isEqualTo(400);
  }

  @Test
  void everyChangeIsInTheAuditLog() {
    String key = UUID.randomUUID().toString();
    send("receipts", key, "{\"quantity\": 10}");
    send("receipts", key, "{\"quantity\": 10}");
    adjust(sku, -2, "DAMAGED", "Fell off the counter");
    adjust(sku, -9, "LOST", null);
    adjust(sku, 1, "COUNT_CORRECTION", null);

    assertThat(AuditLog.of(database, admin, sku, 3))
        .containsExactly(
            "STOCK_RECEIVED STOCK_ON_HAND 0->10",
            "STOCK_ADJUSTED STOCK_CAUSE null->DAMAGED, STOCK_ON_HAND 10->8",
            "STOCK_ADJUSTED STOCK_CAUSE null->COUNT_CORRECTION, STOCK_ON_HAND 8->9");
  }

  private Answer receive(String version, int quantity, String note) {
    return receiveAs(browser, version, quantity, note);
  }

  private static Answer receiveAs(Browser who, String version, int quantity) {
    return receiveAs(who, version, quantity, null);
  }

  private static Answer receiveAs(Browser who, String version, int quantity, String note) {
    var body = new HashMap<String, Object>(Map.of("quantity", quantity));
    body.put("note", note);
    return who.postOnce(STOCK + "/" + version + "/receipts", UUID.randomUUID().toString(), body);
  }

  private Answer adjust(String version, int change, String cause, String note) {
    var body = new HashMap<String, Object>(Map.of("change", change, "cause", cause));
    body.put("note", note);
    return browser.postOnce(
        STOCK + "/" + version + "/adjustments", UUID.randomUUID().toString(), body);
  }

  private static Answer adjustAs(Browser who, String version, int change) {
    return who.postOnce(
        STOCK + "/" + version + "/adjustments",
        UUID.randomUUID().toString(),
        Map.of("change", change, "cause", "COUNT_CORRECTION"));
  }

  /** With a body as JSON text, as a form that is not ours could send it. */
  private Answer send(String what, String key, String body) {
    return browser.postOnce(
        STOCK + "/" + sku + "/" + what, key, JSON.readValue(body, Map.class));
  }

  private static String withLongNotes(String body) {
    return body.replace("%501", "a".repeat(501));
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

  private Answer reserveOrRefuse(String version, int units) {
    return asAnswer(() -> reserve(version, units));
  }

  private Answer releaseOrRefuse(String version, int units) {
    return asAnswer(
        () ->
            database.update(
                """
                INSERT INTO inventory.stock_movements
                       (sku_id, reason, delta_on_hand, delta_reserved, order_id)
                VALUES (?::uuid, 'RELEASE', 0, ?, gen_random_uuid())
                """,
                version,
                -units));
  }

  /** What an order would see: done, or refused because there is not enough. */
  private static Answer asAnswer(Runnable work) {
    try {
      work.run();
      return new Answer(201, null, "", null);
    } catch (DataIntegrityViolationException notEnough) {
      assertThat(notEnough).hasMessageContaining("\"stock_reserved_");
      return new Answer(409, "stock_too_low", "", null);
    }
  }

  private static boolean isDone(CountDownLatch start, Supplier<Answer> work)
      throws InterruptedException {
    start.await();
    Answer answer = work.get();
    if (answer.status() == 201) {
      return true;
    }
    assertTooLow(answer);
    return false;
  }

  private void assertTheNumbersAreTheHistory(String version) {
    Map<String, Object> sums =
        database.queryForMap(
            """
            SELECT stock.on_hand, stock.reserved,
                   sum(delta_on_hand) AS sum_on_hand, sum(delta_reserved) AS sum_reserved
              FROM inventory.stock JOIN inventory.stock_movements USING (sku_id)
             WHERE sku_id = ?::uuid
             GROUP BY stock.on_hand, stock.reserved
            """,
            version);
    assertThat(((Number) sums.get("sum_on_hand")).intValue()).isEqualTo(sums.get("on_hand"));
    assertThat(((Number) sums.get("sum_reserved")).intValue()).isEqualTo(sums.get("reserved"));
    // Each movement begins where the one before it ended, in the order of the ids.
    List<Map<String, Object>> rows =
        database.queryForList(
            """
            SELECT delta_on_hand, delta_reserved, on_hand_after, reserved_after
              FROM inventory.stock_movements WHERE sku_id = ?::uuid ORDER BY id
            """,
            version);
    int onHand = 0;
    int reserved = 0;
    for (Map<String, Object> row : rows) {
      onHand += (int) row.get("delta_on_hand");
      reserved += (int) row.get("delta_reserved");
      assertThat(row).containsEntry("on_hand_after", onHand).containsEntry("reserved_after", reserved);
      assertThat(reserved).isBetween(0, onHand);
    }
  }

  private void write(String values) {
    database.update(
        "INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, cause,"
            + " actor_id, order_id, note, idempotency_key) VALUES ('"
            + sku
            + "', "
            + values
                .replace(":admin", quoted(admin.id()))
                .replace(":order", "gen_random_uuid()")
                .replace(":key", "gen_random_uuid()")
            + ")");
  }

  private void writeReceipts(String version, int how) {
    database.update(
        """
        INSERT INTO inventory.stock_movements
               (sku_id, reason, delta_on_hand, actor_id, idempotency_key)
        SELECT ?::uuid, 'RECEIPT', 1, ?, gen_random_uuid() FROM generate_series(1, ?)
        """,
        version,
        admin.id(),
        how);
  }

  private static String quoted(UUID id) {
    return "'" + id + "'";
  }

  private String numbers(String version) {
    return database
        .queryForList(
            "SELECT on_hand || ' on hand, ' || reserved || ' held' FROM inventory.stock WHERE sku_id = ?::uuid",
            String.class,
            version)
        .stream()
        .findFirst()
        .orElse("no row");
  }

  private JsonNode page(String version, String cursor, Integer size) {
    String query =
        (cursor == null ? "" : "cursor=" + cursor + "&") + (size == null ? "" : "size=" + size);
    Answer answer = browser.get(STOCK + "/" + version + "/movements?" + query);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  /** Every movement, newest first. */
  private List<JsonNode> history(String version) {
    var all = new ArrayList<JsonNode>();
    String cursor = null;
    for (int page = 0; page < 20; page++) {
      JsonNode answer = page(version, cursor, 100);
      answer.required("items").forEach(all::add);
      if (answer.path("nextCursor").isNull()) {
        return all;
      }
      cursor = answer.path("nextCursor").asString();
    }
    throw new AssertionError("the history does not end");
  }

  private static List<String> idsIn(List<JsonNode> pages) {
    return pages.stream()
        .flatMap(page -> StreamSupport.stream(page.required("items").spliterator(), false))
        .map(line -> line.path("id").asString())
        .toList();
  }

  /** Such as "ADJUSTMENT DAMAGED -2, then 8 and 0 held: what the admin wrote". */
  private static String lineOf(JsonNode line) {
    String cause = line.path("cause").isNull() ? "" : " " + line.path("cause").asString();
    int held = line.path("changeReserved").asInt();
    String note = line.path("note").isNull() ? "" : ": " + line.path("note").asString();
    return "%s%s %s%s, then %d and %d held%s"
        .formatted(
            line.path("reason").asString(),
            cause,
            signed(line.path("changeOnHand").asInt()),
            held == 0 ? "" : " and " + held + " held",
            line.path("onHandAfter").asInt(),
            line.path("reservedAfter").asInt(),
            note);
  }

  private static String signed(int number) {
    return number >= 0 ? "+" + number : String.valueOf(number);
  }

  private static void assertTooLow(Answer answer) {
    assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    assertThat(answer.code()).isEqualTo("stock_too_low");
  }
}
