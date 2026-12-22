package com.polluxkart.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rule of cash on delivery as admins set it (#134), and as the database keeps it. The rule is one row that the
 * whole shop shares, so every test begins and ends with it as a new shop has it: Rs 50,000, 2 open orders, no fee. The
 * ids are those of the test plan, docs/design/test/issue-134-cash-on-delivery.md.
 */
@IntegrationTest
class CashRuleAdminTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String RULE = "/api/v1/admin/checkout/cash-on-delivery";

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private Person admin;
  private Browser browser;

  @BeforeEach
  void anAdmin() {
    asANewShopHasIt();
    admin = people.admin(port);
    browser = admin.browser();
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.cash_rule SET most_total_paise = 5000000, open_orders_most = 2, fee_paise = 0");
  }

  /** A1. */
  @Test
  void aNewShopTakesCashUpToFiftyThousandForTwoOrdersWithoutAFee() {
    JsonNode rule = rule();

    assertThat(rule.required("mostTotalPaise").asLong()).isEqualTo(5_000_000);
    assertThat(rule.required("openOrdersMost").asInt()).isEqualTo(2);
    assertThat(rule.required("feePaise").asLong()).isZero();
    assertThat(rule.required("version").isNumber()).isTrue();
  }

  /** A2: a change is saved at the version that the admin saw, and written into the history with each part. */
  @Test
  void anAdminChangesTheRuleAndTheHistorySaysWhat() {
    long version = rule().required("version").asLong();

    Answer answer = change(version, 2_500_000, 1, 4_900);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode rule = rule();
    assertThat(List.of(rule.required("mostTotalPaise").asLong(), rule.required("openOrdersMost").asLong(),
            rule.required("feePaise").asLong(), rule.required("version").asLong()))
        .containsExactly(2_500_000L, 1L, 4_900L, version + 1);
    assertThat(changesBy(admin, 1))
        .containsExactly("CASH_FEE_PAISE 0->4900, CASH_MOST_TOTAL_PAISE 5000000->2500000, CASH_OPEN_ORDERS_MOST 2->1");
  }

  /** A3: a save that changes nothing leaves no trace, and one part alone is written alone. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    JsonNode before = rule();
    long version = before.required("version").asLong();

    assertThat(change(version, 5_000_000, 2, 0).status()).isEqualTo(204);
    assertThat(rule()).isEqualTo(before);
    assertThat(change(version, 5_000_000, 2, 4_900).status()).isEqualTo(204);
    assertThat(change(version + 1, 5_000_000, 2, 4_900).status()).isEqualTo(204);

    assertThat(changesBy(admin, 1)).containsExactly("CASH_FEE_PAISE 0->4900");
    assertThat(rule().required("version").asLong()).isEqualTo(version + 1);
  }

  /** A4: the second admin saw the rule before the first one saved, and must not undo it. */
  @Test
  void aSaveWithAnOldVersionChangesNothing() {
    long version = rule().required("version").asLong();
    assertThat(change(version, 2_500_000, 2, 0).status()).isEqualTo(204);

    Answer late = change(version, 5_000_000, 3, 4_900);

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    JsonNode rule = rule();
    assertThat(rule.required("mostTotalPaise").asLong()).isEqualTo(2_500_000);
    assertThat(rule.required("openOrdersMost").asInt()).isEqualTo(2);
    assertThat(rule.required("feePaise").asLong()).isZero();
    assertThat(changesBy(admin, 1)).containsExactly("CASH_MOST_TOTAL_PAISE 5000000->2500000");
  }

  /**
   * A8: another change of the rule is being saved while an admin saves theirs, with the version that both saw. The
   * admin's save waits for it, and then finds its version gone, so neither undoes the other.
   */
  @Test
  void aSaveWaitsForAChangeBeingSavedAndThenFindsItsVersionGone() throws Exception {
    long version = rule().required("version").asLong();
    var held = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    ExecutorService threads = Executors.newFixedThreadPool(2);
    try {
      Future<?> other =
          threads.submit(
              () ->
                  new TransactionTemplate(transactions)
                      .executeWithoutResult(
                          status -> {
                            database.update(
                                "UPDATE orders.cash_rule SET most_total_paise = 2500000, version = version + 1");
                            held.countDown();
                            awaitRelease(release);
                          }));
      assertThat(held.await(20, TimeUnit.SECONDS)).isTrue();
      Future<Answer> late = threads.submit(() -> change(version, 5_000_000, 3, 4_900));
      await().atMost(Duration.ofSeconds(20)).until(() -> savesWaitingForTheRule() == 1);
      release.countDown();
      other.get(20, TimeUnit.SECONDS);
      Answer answer = late.get(20, TimeUnit.SECONDS);

      assertThat(answer.status()).as(answer.body()).isEqualTo(409);
      assertThat(answer.code()).isEqualTo("concurrent_update");
      JsonNode rule = rule();
      assertThat(List.of(rule.required("mostTotalPaise").asLong(), rule.required("openOrdersMost").asLong(),
              rule.required("feePaise").asLong(), rule.required("version").asLong()))
          .containsExactly(2_500_000L, 2L, 0L, version + 1);
    } finally {
      release.countDown();
      threads.shutdownNow();
    }
  }

  /** A5: each part outside its range, or missing, is refused, naming it. */
  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"mostTotalPaise\": 99, \"openOrdersMost\": 1, \"feePaise\": 0}         | mostTotalPaise",
        "{\"mostTotalPaise\": 20000000, \"openOrdersMost\": 1, \"feePaise\": 0}   | mostTotalPaise",
        "{\"openOrdersMost\": 1, \"feePaise\": 0}                                 | mostTotalPaise",
        "{\"mostTotalPaise\": 100000, \"openOrdersMost\": 0, \"feePaise\": 0}     | openOrdersMost",
        "{\"mostTotalPaise\": 100000, \"openOrdersMost\": 11, \"feePaise\": 0}    | openOrdersMost",
        "{\"mostTotalPaise\": 100000, \"feePaise\": 0}                            | openOrdersMost",
        "{\"mostTotalPaise\": 100000, \"openOrdersMost\": 1, \"feePaise\": -1}    | feePaise",
        "{\"mostTotalPaise\": 100000, \"openOrdersMost\": 1, \"feePaise\": 100001} | feePaise",
        "{\"mostTotalPaise\": 100000, \"openOrdersMost\": 1}                      | feePaise",
      })
  void aPartOutsideItsRangeIsRefused(String body, String field) {
    JsonNode before = rule();

    Answer answer = browser.put(RULE + "?version=" + before.required("version").asLong(), JSON.readValue(body, Map.class));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(JSON.readTree(answer.body()).required("errors"))
        .extracting(error -> error.required("field").asString())
        .containsExactly(field);
    assertThat(rule()).isEqualTo(before);
  }

  /** The edges of each part are taken, where the law allows them together. */
  @Test
  void theEdgesThemselvesAreTaken() {
    assertThat(change(rule().required("version").asLong(), 19_999_999, 1, 100_000).status()).isEqualTo(204);
    assertThat(change(rule().required("version").asLong(), 100, 10, 0).status()).isEqualTo(204);
    assertThat(rule().required("openOrdersMost").asInt()).isEqualTo(10);
  }

  /** A6: four orders of Rs 50,000 on their way would be Rs 2 lakh in cash from one shopper. */
  @ParameterizedTest(name = "{1} orders of {0} paise")
  @CsvSource({"5000000, 4", "10000000, 2", "2000000, 10"})
  void limitsThatAllowTwoLakhInCashAreRefused(long mostTotal, int openOrders) {
    JsonNode before = rule();

    Answer answer = change(before.required("version").asLong(), mostTotal, openOrders, 0);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("cash_limits_too_high");
    assertThat(rule()).isEqualTo(before);
    assertThat(change(before.required("version").asLong(), mostTotal - 1, openOrders, 0).status())
        .as("a paisa less is allowed")
        .isEqualTo(204);
  }

  /** The API takes only whole numbers of paise, and a change names the version that the admin saw. */
  @Test
  void aRuleThatIsNotAWholeNumberOrHasNoVersionIsRefused() {
    JsonNode before = rule();
    String asked = RULE + "?version=" + before.required("version").asLong();

    assertThat(browser.call("PUT", asked, "{\"mostTotalPaise\": 100.5, \"openOrdersMost\": 1, \"feePaise\": 0}").code())
        .isEqualTo("malformed_body");
    assertThat(browser.call("PUT", asked, "{\"mostTotalPaise\": 100000, \"openOrdersMost\": \"1\", \"feePaise\": 0}")
            .code())
        .isEqualTo("malformed_body");
    assertThat(browser.put(RULE, Map.of("mostTotalPaise", 100_000, "openOrdersMost", 1, "feePaise", 0)).status())
        .isEqualTo(400);
    assertThat(rule()).isEqualTo(before);
  }

  /** A7. */
  @Test
  void onlyAnAdminReadsOrChangesTheRule() {
    Browser stranger = new Browser(port);
    Browser customer = people.shopper(port).browser();
    Map<String, Object> form = Map.of("mostTotalPaise", 100_000, "openOrdersMost", 1, "feePaise", 0);

    assertThat(stranger.get(RULE).status()).isEqualTo(401);
    assertThat(stranger.get(RULE).code()).isEqualTo("unauthenticated");
    assertThat(customer.get(RULE).status()).isEqualTo(403);
    assertThat(customer.get(RULE).code()).isEqualTo("forbidden");
    Answer changed = customer.put(RULE + "?version=0", form);
    assertThat(changed.status()).isEqualTo(403);
    assertThat(changed.code()).isEqualTo("forbidden");
    assertThat(stranger.put(RULE + "?version=0", form).status()).isIn(401, 403);
    assertThat(rule().required("mostTotalPaise").asLong()).isEqualTo(5_000_000);
  }

  /** D3 and D4: one rule, which the shop changes but never adds to or takes away, inside its ranges and the law. */
  @Test
  void theDatabaseKeepsExactlyOneRuleInsideItsRangesAndTheLaw() {
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('orders.cash_rule', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("SELECT UPDATE");
    assertThat(database.queryForObject("SELECT count(*) FROM orders.cash_rule", Long.class)).isEqualTo(1);
    assertThatThrownBy(() -> database.update("DELETE FROM orders.cash_rule"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThatThrownBy(() -> database.update("INSERT INTO orders.cash_rule (id) VALUES (false)"))
        .hasMessageContaining("permission denied");
    var refusals = new HashMap<String, String>();
    refusals.put("most_total_paise = 99", "cash_rule_most_total_range");
    // Above Rs 1,99,999.99 the law refuses too, even for one order, and PostgreSQL names the first rule by name.
    refusals.put("most_total_paise = 20000000, open_orders_most = 1", "cash_rule_below_the_law");
    refusals.put("open_orders_most = 0", "cash_rule_open_orders_range");
    refusals.put("most_total_paise = 100, open_orders_most = 11", "cash_rule_open_orders_range");
    refusals.put("fee_paise = -1", "cash_rule_fee_range");
    refusals.put("fee_paise = 100001", "cash_rule_fee_range");
    refusals.put("most_total_paise = 5000000, open_orders_most = 4", "cash_rule_below_the_law");
    refusals.put("most_total_paise = 2000000, open_orders_most = 10", "cash_rule_below_the_law");
    refusals.put("id = false", "cash_rule_one_row");
    refusals.forEach(
        (change, rule) ->
            assertThatThrownBy(() -> database.update("UPDATE orders.cash_rule SET " + change))
                .as(change)
                .hasMessageContaining(rule));
    database.update("UPDATE orders.cash_rule SET most_total_paise = 1999999, open_orders_most = 10");
  }

  // Helpers.

  private static void awaitRelease(CountDownLatch release) {
    try {
      if (!release.await(60, TimeUnit.SECONDS)) {
        throw new IllegalStateException("the test never released the rule");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }

  /** Statements of the rule that wait for a lock, as the database's own list of its sessions says. */
  private int savesWaitingForTheRule() {
    return database.queryForObject(
        """
        SELECT count(*)::int FROM pg_stat_activity
         WHERE pid <> pg_backend_pid() AND wait_event_type = 'Lock' AND query LIKE '%orders.cash_rule%'
        """,
        Integer.class);
  }

  private JsonNode rule() {
    Answer answer = browser.get(RULE);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private Answer change(long version, long mostTotal, int openOrders, long fee) {
    return browser.put(
        RULE + "?version=" + version, Map.of("mostTotalPaise", mostTotal, "openOrdersMost", openOrders, "feePaise", fee));
  }

  /** The changes of the rule by one admin, oldest first, as "FIELD before->after, ...". They come after the save. */
  private List<String> changesBy(Person who, int expected) {
    List<String> entries =
        await()
            .atMost(Duration.ofSeconds(10))
            .until(
                () ->
                    database.queryForList(
                        """
                        SELECT (SELECT string_agg(
                                         format('%s %s->%s', change ->> 'field',
                                                coalesce(change ->> 'before', 'null'),
                                                coalesce(change ->> 'after', 'null')),
                                         ', ' ORDER BY change ->> 'field')
                                  FROM jsonb_array_elements(changes) change)
                          FROM audit.audit_log
                         WHERE action = 'CASH_ON_DELIVERY_RULE_CHANGED' AND subject IS NULL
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
