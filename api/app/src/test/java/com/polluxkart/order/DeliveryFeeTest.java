package com.polluxkart.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.Statements;
import com.polluxkart.cart.Store;
import com.polluxkart.inventory.Areas;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.inventory.internal.AreaPlace;
import com.polluxkart.inventory.internal.DeliveryAreas;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rule of the delivery fee, which every shopper's order goes through: an admin sets it through every filter, and
 * the checkout quote charges it from the next quote on. The rule is one row that the whole shop shares, so every test
 * begins and ends with free delivery, as a new shop has it.
 */
@IntegrationTest
class DeliveryFeeTest {

  private static final JsonMapper JSON = new JsonMapper();
  private static final String RULE = "/api/v1/admin/checkout/delivery-fee";
  private static final String QUOTE = "/api/v1/checkout/quote";

  /** The black phone, Rs 29,999 at 18%. */
  private static final long PHONE = 2_999_900;

  /** Pincodes that no other test uses: 310000 and up, ten for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(310_000);

  private static final UserId AREAS_ADMIN = new UserId(UUID.randomUUID());

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private DeliveryAreas areas;
  @Autowired private Statements statements;

  private Person admin;
  private Browser browser;
  private String black;
  private String blue;
  private Person shopper;
  private String home;
  private String office;

  @BeforeEach
  void aShopperInLucknowWithAPhoneInTheCart() {
    asANewShopHasIt();
    admin = people.admin(port);
    browser = admin.browser();
    var store = new Store(browser, database);
    List<String> phone = store.phone("Galaxy A56");
    black = phone.get(0);
    blue = phone.get(1);
    store.receive(black, 20);
    store.receive(blue, 20);
    shopper = people.shopper(port);
    int first = NEXT.getAndAdd(10);
    String lucknow = String.valueOf(first);
    String bengaluru = String.valueOf(first + 1);
    directory.importDirectory(
        Areas.file(lucknow + ",LUCKNOW,UTTAR PRADESH,26.85,80.95", bengaluru + ",BENGALURU,KARNATAKA,12.97,77.59"));
    areas.add(
        AREAS_ADMIN,
        Areas.inDays("Our part of India", Areas.states(IndianState.UTTAR_PRADESH, IndianState.KARNATAKA), 2, 4, false),
        AreaPlace.FIRST);
    home = address("UTTAR_PRADESH", lucknow);
    office = address("KARNATAKA", bengaluru);
  }

  @AfterEach
  void asANewShopHasIt() {
    database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 0, free_from_paise = NULL");
    Areas.asANewShopHasThem(database);
  }

  @Test
  void aNewShopDeliversFree() {
    JsonNode rule = rule();
    add(black, 1);

    JsonNode delivery = quote(home).required("delivery");

    assertThat(rule.required("feePaise").asLong()).isZero();
    assertThat(rule.required("freeFromPaise").isNull()).isTrue();
    assertThat(rule.required("version").isNumber()).isTrue();
    assertThat(amounts(delivery, "feePaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise")).containsOnly(0L);
    assertThat(delivery.required("freeFromPaise").isNull()).isTrue();
  }

  /** Rs 49 below Rs 50,000, for one phone to Lucknow: the fee is taxed like the phone, and is in every sum. */
  @Test
  void anAdminSetsTheFeeAndTheNextQuoteChargesIt() {
    long version = rule().required("version").asLong();
    add(black, 1);

    Answer answer = change(version, 4_900, 5_000_000L);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode rule = rule();
    assertThat(rule.required("feePaise").asLong()).isEqualTo(4_900);
    assertThat(rule.required("freeFromPaise").asLong()).isEqualTo(5_000_000);
    assertThat(rule.required("version").asLong()).isEqualTo(version + 1);
    assertThat(changesBy(admin, 1))
        .containsExactly("DELIVERY_FEE_PAISE 0->4900, FREE_DELIVERY_FROM_PAISE null->5000000");
    JsonNode quote = quote(home);
    JsonNode delivery = quote.required("delivery");
    assertThat(amounts(delivery, "feePaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(4_900L, 4_153L, 374L, 373L, 0L);
    assertThat(delivery.required("freeFromPaise").asLong()).isEqualTo(5_000_000);
    assertThat(amounts(quote, "goodsPaise", "totalPaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(PHONE, 3_004_800L, 2_546_441L, 229_180L, 229_179L, 0L);
  }

  /** Exactly at the value, one paisa below it, and one paisa above it. */
  @ParameterizedTest(name = "free from {0} paise: the phone pays {1}")
  @CsvSource({"2999900, 0", "2999901, 4900", "2999899, 0"})
  void theEdgeOfFreeDelivery(long freeFrom, long fee) {
    add(black, 1);

    assertThat(change(rule().required("version").asLong(), 4_900, freeFrom).status()).isEqualTo(204);

    JsonNode quote = quote(home);
    assertThat(quote.required("delivery").required("feePaise").asLong()).isEqualTo(fee);
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(PHONE + fee);
  }

  /**
   * A quote is never kept, so a change counts from the next one on. Placing an order (#133) compares the total that
   * the shopper saw with a fresh quote, and answers price_changed when they differ.
   */
  @Test
  void aChangeOfTheRuleCountsFromTheNextQuote() {
    add(black, 1);
    JsonNode before = quote(home);

    assertThat(change(rule().required("version").asLong(), 4_900, null).status()).isEqualTo(204);
    JsonNode after = quote(home);
    assertThat(change(rule().required("version").asLong(), 0, null).status()).isEqualTo(204);
    JsonNode back = quote(home);

    assertThat(before.required("totalPaise").asLong()).isEqualTo(PHONE);
    assertThat(after.required("delivery").required("feePaise").asLong()).isEqualTo(4_900);
    assertThat(after.required("totalPaise").asLong()).isEqualTo(PHONE + 4_900);
    assertThat(after.required("delivery").required("freeFromPaise").isNull()).isTrue();
    assertThat(back.required("totalPaise").asLong()).isEqualTo(PHONE);
  }

  /** The second admin saw the same rule, and must not undo what the first one saved. */
  @Test
  void twoAdminsWhoSawTheSameRuleSaveOnce() throws Exception {
    long version = rule().required("version").asLong();
    Person other = people.admin(port);

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.put(RULE + "?version=" + version, Map.of("feePaise", 4_900)),
            () -> other.browser().put(RULE + "?version=" + version, Map.of("feePaise", 9_900)));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    Answer refused = answers.stream().filter(one -> one.status() == 409).findFirst().orElseThrow();
    assertThat(refused.code()).isEqualTo("concurrent_update");
    long saved = answers.get(0).status() == 204 ? 4_900 : 9_900;
    assertThat(rule().required("feePaise").asLong()).isEqualTo(saved);
    assertThat(rule().required("version").asLong()).isEqualTo(version + 1);
    Person winner = saved == 4_900 ? admin : other;
    assertThat(changesBy(winner, 1)).containsExactly("DELIVERY_FEE_PAISE 0->" + saved);
    assertThat(changesCountedFor(admin, other)).as("the refused save left nothing in the history").isEqualTo(1);
  }

  @Test
  void aSaveWithAnOldVersionChangesNothing() {
    long version = rule().required("version").asLong();
    assertThat(change(version, 4_900, null).status()).isEqualTo(204);

    Answer late = change(version, 9_900, 50_000L);

    assertThat(late.status()).isEqualTo(409);
    assertThat(late.code()).isEqualTo("concurrent_update");
    JsonNode rule = rule();
    assertThat(rule.required("feePaise").asLong()).isEqualTo(4_900);
    assertThat(rule.required("freeFromPaise").isNull()).isTrue();
    assertThat(rule.required("version").asLong()).isEqualTo(version + 1);
    assertThat(changesBy(admin, 1)).containsExactly("DELIVERY_FEE_PAISE 0->4900");
  }

  /** A save that changes nothing leaves no trace: no new version, and nothing in the history. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    JsonNode before = rule();

    assertThat(change(before.required("version").asLong(), 0, null).status()).isEqualTo(204);
    assertThat(rule()).isEqualTo(before);
    assertThat(change(before.required("version").asLong(), 4_900, 50_000L).status()).isEqualTo(204);
    assertThat(change(before.required("version").asLong() + 1, 4_900, 50_000L).status()).isEqualTo(204);
    assertThat(change(before.required("version").asLong() + 1, 4_900, 60_000L).status()).isEqualTo(204);

    assertThat(changesBy(admin, 2))
        .containsExactly(
            "DELIVERY_FEE_PAISE 0->4900, FREE_DELIVERY_FROM_PAISE null->50000",
            "FREE_DELIVERY_FROM_PAISE 50000->60000");
    assertThat(rule().required("version").asLong()).isEqualTo(before.required("version").asLong() + 2);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "{\"feePaise\": -1}                                | feePaise",
        "{\"feePaise\": 1000001}                           | feePaise",
        "{\"freeFromPaise\": 50000}                        | feePaise",
        "{\"feePaise\": 4900, \"freeFromPaise\": 0}         | freeFromPaise",
        "{\"feePaise\": 4900, \"freeFromPaise\": 100000001} | freeFromPaise",
      })
  void aRuleOutsideTheEdgesIsRefused(String body, String field) {
    JsonNode before = rule();

    Answer answer = browser.put(RULE + "?version=" + before.required("version").asLong(), JSON.readValue(body, Map.class));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(JSON.readTree(answer.body()).required("errors"))
        .extracting(error -> error.required("field").asString())
        .containsExactly(field);
    assertThat(rule()).isEqualTo(before);
  }

  @Test
  void theEdgesThemselvesAreTaken() {
    assertThat(change(rule().required("version").asLong(), 1_000_000, 1L).status()).isEqualTo(204);
    assertThat(change(rule().required("version").asLong(), 0, 100_000_000L).status()).isEqualTo(204);
    assertThat(rule().required("freeFromPaise").asLong()).isEqualTo(100_000_000);
  }

  /** The API takes only whole numbers of paise, and a change names the version that the admin saw. */
  @Test
  void aRuleThatIsNotAWholeNumberOrHasNoVersionIsRefused() {
    JsonNode before = rule();
    String asked = RULE + "?version=" + before.required("version").asLong();

    assertThat(browser.call("PUT", asked, "{\"feePaise\": 49.5}").code()).isEqualTo("malformed_body");
    assertThat(browser.call("PUT", asked, "{\"feePaise\": \"4900\"}").code()).isEqualTo("malformed_body");
    assertThat(browser.put(RULE, Map.of("feePaise", 4_900)).status()).isEqualTo(400);
    assertThat(rule()).isEqualTo(before);
  }

  @Test
  void onlyAnAdminReadsOrChangesTheRule() {
    Browser stranger = new Browser(port);
    Browser customer = shopper.browser();

    assertThat(stranger.get(RULE).status()).isEqualTo(401);
    assertThat(stranger.get(RULE).code()).isEqualTo("unauthenticated");
    assertThat(customer.get(RULE).status()).isEqualTo(403);
    assertThat(customer.get(RULE).code()).isEqualTo("forbidden");
    Answer changed = customer.put(RULE + "?version=0", Map.of("feePaise", 0));
    assertThat(changed.status()).isEqualTo(403);
    assertThat(changed.code()).isEqualTo("forbidden");
    assertThat(stranger.put(RULE + "?version=0", Map.of("feePaise", 0)).status()).isIn(401, 403);
    assertThat(rule().required("feePaise").asLong()).isZero();
  }

  /** There is one rule. The shop changes it, never adds a second one or takes it away, and stays inside its edges. */
  @Test
  void theDatabaseKeepsExactlyOneRuleInsideItsEdges() {
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('orders.delivery_fee_rule', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("SELECT UPDATE");
    assertThat(database.queryForObject("SELECT count(*) FROM orders.delivery_fee_rule", Long.class)).isEqualTo(1);
    assertThatThrownBy(() -> database.update("DELETE FROM orders.delivery_fee_rule"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
    assertThatThrownBy(() -> database.update("UPDATE orders.delivery_fee_rule SET fee_paise = -1"))
        .hasMessageContaining("delivery_fee_rule_fee_range");
    assertThatThrownBy(() -> database.update("UPDATE orders.delivery_fee_rule SET fee_paise = 1000001"))
        .hasMessageContaining("delivery_fee_rule_fee_range");
    assertThatThrownBy(() -> database.update("UPDATE orders.delivery_fee_rule SET free_from_paise = 0"))
        .hasMessageContaining("delivery_fee_rule_free_from_range");
    assertThatThrownBy(() -> database.update("UPDATE orders.delivery_fee_rule SET free_from_paise = 100000001"))
        .hasMessageContaining("delivery_fee_rule_free_from_range");
    assertThatThrownBy(() -> database.update("UPDATE orders.delivery_fee_rule SET id = false"))
        .hasMessageContaining("delivery_fee_rule_one_row");
  }

  /** To another state, the fee's GST is IGST, like the phone's. */
  @Test
  void toAnotherStateTheFeesGstIsIgst() {
    add(black, 1);
    assertThat(change(rule().required("version").asLong(), 4_900, null).status()).isEqualTo(204);

    JsonNode quote = quote(office);

    assertThat(amounts(quote.required("delivery"), "feePaise", "taxablePaise", "cgstPaise", "sgstPaise", "igstPaise"))
        .containsExactly(4_900L, 4_153L, 0L, 0L, 747L);
    assertThat(quote.required("totalPaise").asLong()).isEqualTo(PHONE + 4_900);
  }

  @Test
  void anEmptyCartPaysNoFee() {
    assertThat(change(rule().required("version").asLong(), 4_900, null).status()).isEqualTo(204);

    JsonNode quote = quote(home);

    assertThat(quote.required("delivery").required("feePaise").asLong()).isZero();
    assertThat(quote.required("totalPaise").asLong()).isZero();
    assertThat(quote.required("problems")).extracting(JsonNode::asString).containsExactly("EMPTY_CART");
  }

  /**
   * The fee and its value come from one query, so a quote never mixes two versions of the rule. The other query of
   * the schema reads the rule of cash with the shopper's open cash orders (#134).
   */
  @Test
  void aQuoteReadsTheRuleWithOneQuery() {
    assertThat(change(rule().required("version").asLong(), 4_900, 5_000_000L).status()).isEqualTo(204);
    add(black, 1);
    add(blue, 1);

    long queries =
        statements.causedBy(() -> assertThat(ask(home).status()).isEqualTo(200), "orders");

    assertThat(queries).isEqualTo(2);
    assertThat(quote(home).required("delivery").required("feePaise").asLong()).as("2999900 and 3199900").isZero();
  }

  // Helpers.

  private JsonNode rule() {
    Answer answer = browser.get(RULE);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private Answer change(long version, long fee, Long freeFrom) {
    var form = new HashMap<String, Object>();
    form.put("feePaise", fee);
    form.put("freeFromPaise", freeFrom);
    return browser.put(RULE + "?version=" + version, form);
  }

  private void add(String sku, int quantity) {
    Answer answer = shopper.browser().post(Store.ITEMS, Map.of("sku", sku, "quantity", quantity));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
  }

  private String address(String state, String pincode) {
    var form = new HashMap<String, Object>();
    form.putAll(Map.of("name", "Priya Sharma", "phone", "9876543210", "line1", "Flat 4B, Lotus Apartments"));
    form.putAll(Map.of("city", "Somewhere", "state", state, "pincode", pincode));
    Answer answer = shopper.browser().post("/api/v1/me/addresses", form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).required("id").asString();
  }

  private Answer ask(String address) {
    return shopper.browser().post(QUOTE, Map.of("addressId", address, "paymentMethod", "ONLINE"));
  }

  private JsonNode quote(String address) {
    Answer answer = ask(address);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private static List<Long> amounts(JsonNode node, String... fields) {
    return List.of(fields).stream().map(field -> node.required(field).asLong()).toList();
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
                         WHERE action = 'DELIVERY_FEE_CHANGED' AND subject IS NULL
                           AND actor = 'ADMIN' AND actor_id = ?
                         ORDER BY happened_at
                        """,
                        String.class,
                        who.id()),
                found -> found.size() >= expected);
    assertThat(entries).hasSize(expected);
    return entries;
  }

  /** How many changes of the rule the history holds from both admins. Each admin of a test is new. */
  private long changesCountedFor(Person one, Person other) {
    return database.queryForObject(
        """
        SELECT count(*) FROM audit.audit_log
         WHERE action = 'DELIVERY_FEE_CHANGED' AND actor = 'ADMIN' AND actor_id IN (?, ?)
        """,
        Long.class,
        one.id(),
        other.id());
  }
}
