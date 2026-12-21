package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.shared.IndianState;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The delivery areas that admins add, in their order, over a real database with the rights of the running
 * shop. Each test brings in pincodes of its own around a middle of its own, so that a circle of one test
 * covers nothing of another, and puts the areas back as a new shop has them.
 */
@IntegrationTest
class DeliveryAreasTest {

  private static final String AREAS = "/api/v1/admin/inventory/delivery-areas";
  private static final JsonMapper JSON = new JsonMapper();

  /** Pincodes that no other test uses: 800000 and up, a hundred for each test. */
  private static final AtomicInteger NEXT = new AtomicInteger(800_000);

  /** Each test has a middle of its own, 0.4 degrees, about 44 km, north of the one before. */
  private static final AtomicInteger MIDDLES = new AtomicInteger();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;
  @Autowired private InventoryApi inventory;

  private Person admin;
  private Browser browser;
  private int first;
  private String middleLatitude;
  private String north;
  private String south;

  /**
   * Seven pincodes: 0, 1 and 6 in the district North, 2 and 3 in South, all of Madhya Pradesh; 4 in Goa and 5
   * in Ladakh. 0 is about 3 km from the middle, 1 about 12 km, 2 about 45 km, and 3 and 6 have no point.
   */
  @BeforeEach
  void pincodesOfItsOwn() {
    admin = people.admin(port);
    browser = admin.browser();
    first = NEXT.getAndAdd(100);
    double middle = 21.0 + MIDDLES.getAndIncrement() * 0.4;
    middleLatitude = degrees(middle);
    north = "North " + first;
    south = "South " + first;
    directory.importDirectory(
        Areas.file(
            p(0) + ",NORTH " + first + ",MADHYA PRADESH," + degrees(middle + 0.02) + ",79.020000",
            p(1) + ",NORTH " + first + ",MADHYA PRADESH," + degrees(middle + 0.1) + ",79.050000",
            p(2) + ",SOUTH " + first + ",MADHYA PRADESH," + degrees(middle + 0.3) + ",79.300000",
            p(3) + ",SOUTH " + first + ",MADHYA PRADESH,NA,NA",
            p(4) + ",COAST " + first + ",GOA,15.490000,73.830000",
            p(5) + ",HILLS " + first + ",LADAKH,34.150000,77.580000",
            p(6) + ",NORTH " + first + ",MADHYA PRADESH,NA,NA"));
  }

  @AfterEach
  void areasAsANewShopHasThem() {
    Areas.asANewShopHasThem(database);
  }

  @Test
  void aNewShopHasOnlyEverywhereElseAndPromisesNothing() {
    JsonNode items = items();

    assertThat(items.size()).isEqualTo(1);
    JsonNode rest = items.path(0);
    assertThat(rest.path("name").asString()).isEqualTo("Everywhere else");
    assertThat(rest.path("everywhereElse").asBoolean()).isTrue();
    assertThat(rest.path("rule").asString()).isEqualTo("NOT_DECIDED");
    assertThat(rest.path("cashOnDelivery").asBoolean()).isFalse();
    assertThat(rest.path("covers").toString())
        .isEqualTo("{\"states\":0,\"districts\":0,\"pincodes\":0,\"circles\":0}");
    assertThat(rest.path("answersFor").asInt()).isEqualTo(inShop());
    assertThat(estimate(0).outcome()).isEqualTo(DeliveryOutcome.NOT_DECIDED);
  }

  @Test
  void eachKindOfPartAnswersForWhatItCovers() {
    add(Areas.form("Goa", Areas.parts("states", List.of("GOA")), "IN_DAYS", 2, 4, false));
    add(
        Areas.form(
            "Hills",
            Areas.parts("districts", List.of(district("LADAKH", "HILLS " + first))),
            "IN_DAYS",
            3,
            5,
            false));
    add(Areas.form("A list", Areas.parts("pincodes", List.of(p(3))), "IN_DAYS", 4, 6, false));
    add(circleForm("A circle", 15_000, 1, 2, true));

    assertThat(days(4)).isEqualTo("2 to 4");
    assertThat(days(5)).isEqualTo("3 to 5");
    assertThat(days(3)).isEqualTo("4 to 6");
    assertThat(days(0)).isEqualTo("1 to 2");
    assertThat(days(1)).isEqualTo("1 to 2");
    assertThat(estimate(2).outcome()).as("no area covers it").isEqualTo(DeliveryOutcome.NOT_DECIDED);
    assertThat(estimate(6).outcome()).as("in the circle's district, without a point").isEqualTo(DeliveryOutcome.NOT_DECIDED);
  }

  /** Districts of the same name stand in several states, such as Aurangabad in Bihar and in Maharashtra. */
  @Test
  void aDistrictCoversOnlyItsOwnStateWhereAnotherStateHasOneOfTheSameName() {
    directory.importDirectory(Areas.file(p(7) + ",NORTH " + first + ",CHHATTISGARH,NA,NA"));
    add(districtForm("North", 2, 4));

    assertThat(days(0)).isEqualTo("2 to 4");
    assertThat(estimate(7).district()).isEqualTo(north);
    assertThat(estimate(7).outcome()).as("North of Chhattisgarh").isEqualTo(DeliveryOutcome.NOT_DECIDED);
  }

  @Test
  void theHigherAreaAnswersAndAMoveChangesTheAnswerAtOnce() {
    String district = add(districtForm("North", 2, 4));
    String circle = add(circleForm("Near", 15_000, 1, 1, false));

    assertThat(days(0)).as("the new area went first").isEqualTo("1 to 1");
    assertThat(order()).containsExactly(circle, district, everywhereElse());

    Answer moved = reorder(listVersion(), district, circle);

    assertThat(moved.status()).as(moved.body()).isEqualTo(204);
    assertThat(order()).containsExactly(district, circle, everywhereElse());
    assertThat(days(0)).isEqualTo("2 to 4");
    assertThat(days(1)).isEqualTo("2 to 4");
  }

  @Test
  void everywhereElseAnswersForEveryPincodeThatNoAreaCovers() {
    add(districtForm("North", 2, 4));

    Answer saved = change(everywhereElse(), versionOf(everywhereElse()), everywhereElseForm("IN_DAYS", 5, 7, true));

    assertThat(saved.status()).as(saved.body()).isEqualTo(204);
    assertThat(days(0)).isEqualTo("2 to 4");
    assertThat(days(2)).isEqualTo("5 to 7");
    assertThat(days(5)).isEqualTo("5 to 7");
    assertThat(estimate(2).cashOnDelivery()).isTrue();
  }

  @Test
  void cashOnDeliveryIsSwitchedOnAndOffAreaByArea() {
    String id = add(Areas.form("North", districtParts(), "IN_DAYS", 2, 4, true));

    assertThat(estimate(0).cashOnDelivery()).isTrue();
    assertThat(new Browser(port).get("/api/v1/delivery-estimate?pincode=" + p(0)).body())
        .contains("\"cashOnDelivery\":true");
    assertThat(estimate(2).cashOnDelivery()).as("another area").isFalse();

    change(id, versionOf(id), Areas.form("North", districtParts(), "IN_DAYS", 2, 4, false));

    assertThat(estimate(0).cashOnDelivery()).isFalse();
    assertThat(new Browser(port).get("/api/v1/delivery-estimate?pincode=" + p(0)).body())
        .contains("\"cashOnDelivery\":false");
  }

  @ParameterizedTest
  @ValueSource(strings = {"NOT_DELIVERED", "NOT_DECIDED"})
  void cashOnDeliveryOnlyWhereTheShopDelivers(String rule) {
    Answer added = browser.post(AREAS, Areas.form("North", districtParts(), rule, null, null, true));
    String id = add(districtForm("North", 2, 4));
    Answer changed = change(id, versionOf(id), Areas.form("North", districtParts(), rule, null, null, true));

    assertThat(added.status()).as(added.body()).isEqualTo(400);
    assertThat(added.code()).isEqualTo("cash_needs_delivery");
    assertThat(changed.code()).isEqualTo("cash_needs_delivery");
    assertThat(items().size()).isEqualTo(2);
    assertThat(days(0)).isEqualTo("2 to 4");
  }

  @Test
  void anAreaNeedsPartsAndANameOfItsOwn() {
    add(districtForm("North", 2, 4));

    Answer empty = browser.post(AREAS, Areas.form("Empty", Areas.parts(), "IN_DAYS", 2, 4, false));
    Answer same = browser.post(AREAS, Areas.form("  NORTH ", districtParts(), "IN_DAYS", 2, 4, false));
    Answer rest = browser.post(AREAS, Areas.form("everywhere ELSE", districtParts(), "IN_DAYS", 2, 4, false));

    assertThat(empty.status()).isEqualTo(400);
    assertThat(empty.code()).isEqualTo("area_covers_nothing");
    assertThat(same.status()).isEqualTo(409);
    assertThat(same.code()).isEqualTo("area_name_taken");
    assertThat(rest.code()).isEqualTo("area_name_taken");
    assertThat(items().size()).isEqualTo(2);
  }

  @Test
  void aRenameToANameThatIsTakenIsRefused() {
    add(districtForm("North", 2, 4));
    String other = add(Areas.form("South", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 2, 4, false));

    Answer renamed =
        change(other, versionOf(other), Areas.form("north", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 2, 4, false));

    assertThat(renamed.code()).isEqualTo("area_name_taken");
    assertThat(area(other).path("name").asString()).isEqualTo("South");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "NULL",
      textBlock =
          """
          ''        | name
          '   '     | name
          NULL      | name
          61        | name
          """)
  void aNameOf1To60Letters(String name, String field) {
    String asked = "61".equals(name) ? "A".repeat(61) : name;

    Answer answer = browser.post(AREAS, Areas.form(asked, districtParts(), "IN_DAYS", 2, 4, false));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body()).contains("\"field\":\"" + field + "\"");
  }

  @Test
  void sixtyLettersAreAName() {
    String id = add(Areas.form("A".repeat(60), districtParts(), "IN_DAYS", 2, 4, false));

    assertThat(area(id).path("name").asString()).hasSize(60);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          5.9       | 79        | 15000   | parts.circles[0].latitude
          38.1      | 79        | 15000   | parts.circles[0].latitude
          22        | 67.9      | 15000   | parts.circles[0].longitude
          22        | 98.1      | 15000   | parts.circles[0].longitude
          22.1234567| 79        | 15000   | parts.circles[0].latitude
          22        | 79.1234567| 15000   | parts.circles[0].longitude
          22        | 79        | 999     | parts.circles[0].radiusMetres
          22        | 79        | 500001  | parts.circles[0].radiusMetres
          """)
  void aCircleThatCannotBeIsRefused(String latitude, String longitude, int radius, String field) {
    Answer answer =
        browser.post(
            AREAS,
            Areas.form(
                "A circle",
                Areas.parts("circles", List.of(Areas.circleOf(latitude, longitude, radius))),
                "IN_DAYS",
                2,
                4,
                false));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body()).contains("\"field\":\"" + field + "\"");
  }

  @Test
  void theSmallestAndTheLargestCircleAndTheEdgesOfIndiaAreCircles() {
    for (Object[] circle :
        List.of(
            new Object[] {"6", "68", 1_000},
            new Object[] {"38", "98", 500_000},
            new Object[] {"22.123456", "79.123456", 15_000})) {
      Answer answer =
          browser.post(
              AREAS,
              Areas.form(
                  "Circle " + circle[0],
                  Areas.parts("circles", List.of(Areas.circleOf(circle[0], circle[1], circle[2]))),
                  "IN_DAYS",
                  2,
                  4,
                  false));
      assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"22600", "022600", "22600a", "2260011", " 226001"})
  void whatIsNoPincodeIsRefused(String pincode) {
    Answer answer =
        browser.post(AREAS, Areas.form("A list", Areas.parts("pincodes", List.of(pincode)), "IN_DAYS", 2, 4, false));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body()).contains("\"field\":\"parts.pincodes[0]\"");
  }

  @Test
  void anAreaHasAtMost20000Pincodes1000DistrictsAnd20Circles() {
    List<String> pincodes = IntStream.range(0, 20_001).mapToObj(n -> String.valueOf(100_000 + n)).toList();
    List<Map<String, Object>> districts =
        IntStream.range(0, 1_001).mapToObj(n -> district("GOA", "SAMPLE " + n)).toList();
    List<Map<String, Object>> circles =
        IntStream.range(0, 21).mapToObj(n -> Areas.circleOf("22", "79", 1_000 + n)).toList();

    for (Map<String, Object> parts :
        List.of(
            Areas.parts("pincodes", pincodes),
            Areas.parts("districts", districts),
            Areas.parts("circles", circles))) {
      Answer answer = browser.post(AREAS, Areas.form("Big", parts, "IN_DAYS", 2, 4, false));
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("validation_failed");
    }
    Answer most =
        browser.post(
            AREAS,
            Areas.form(
                "Biggest",
                Areas.parts("pincodes", pincodes.subList(0, 20_000), "circles", circles.subList(0, 20)),
                "IN_DAYS",
                2,
                4,
                false));
    assertThat(most.status()).as("the most").isEqualTo(201);
  }

  @Test
  void theSamePartTwiceCountsOnce() {
    String id =
        add(
            Areas.form(
                "Twice",
                Areas.parts(
                    "states",
                    List.of("GOA", "GOA"),
                    "districts",
                    List.of(district("MADHYA_PRADESH", "NORTH " + first), district("MADHYA_PRADESH", "north " + first)),
                    "pincodes",
                    List.of(p(5), p(5))),
                "IN_DAYS",
                2,
                4,
                false));

    JsonNode parts = area(id).path("parts");
    assertThat(parts.path("states").size()).isEqualTo(1);
    assertThat(parts.path("districts").size()).isEqualTo(1);
    assertThat(parts.path("pincodes").size()).isEqualTo(1);
    assertThat(listed(id).path("covers").toString())
        .isEqualTo("{\"states\":1,\"districts\":1,\"pincodes\":1,\"circles\":0}");
  }

  @Test
  void everywhereElseStaysLastKeepsItsNameAndCoversNothingOfItsOwn() {
    String other = add(districtForm("North", 2, 4));
    String rest = everywhereElse();
    long version = versionOf(rest);

    List<Answer> refused =
        List.of(
            change(rest, version, Areas.form("Rest of India", Areas.parts(), "IN_DAYS", 2, 4, false)),
            change(rest, version, Areas.form("Everywhere else", districtParts(), "IN_DAYS", 2, 4, false)),
            browser.delete(AREAS + "/" + rest + "?version=" + version),
            reorder(listVersion(), rest, other),
            reorder(listVersion(), other, rest));

    for (Answer answer : refused) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("everywhere_else_stays");
    }
    assertThat(order()).containsExactly(other, rest);
    assertThat(listed(rest).path("name").asString()).isEqualTo("Everywhere else");
    assertThat(versionOf(rest)).isEqualTo(version);
  }

  @Test
  void aNewAreaGoesFirstOrLast() {
    String a = add(districtForm("A", 1, 1));
    String b = add(withPlace(Areas.form("B", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false), "LAST"));
    String c = add(withPlace(Areas.form("C", Areas.parts("pincodes", List.of(p(3))), "IN_DAYS", 1, 1, false), "FIRST"));
    String d = add(Areas.form("D", Areas.parts("pincodes", List.of(p(4))), "IN_DAYS", 1, 1, false));

    assertThat(order()).containsExactly(d, c, a, b, everywhereElse());
  }

  @Test
  void twoAdminsWhoAddAtOnceAddBoth() throws Exception {
    Browser other = people.admin(port).browser();

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.post(AREAS, districtForm("North", 2, 4)),
            () -> other.post(AREAS, Areas.form("South", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false)));

    assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
    assertThat(items().size()).isEqualTo(3);
  }

  /** The second admin saw an older area, and must not undo what the first one saved. */
  @Test
  void anAdminWhoSawAnOlderAreaIsRefused() throws Exception {
    String id = add(districtForm("North", 2, 4));
    long version = versionOf(id);
    Browser other = people.admin(port).browser();

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.put(AREAS + "/" + id + "?version=" + version, districtForm("North", 3, 3)),
            () -> other.put(AREAS + "/" + id + "?version=" + version, districtForm("North", 9, 9)));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    Answer refused = answers.stream().filter(one -> one.status() == 409).findFirst().orElseThrow();
    assertThat(refused.code()).isEqualTo("concurrent_update");
    assertThat(versionOf(id)).isEqualTo(version + 1);
  }

  @Test
  void anAdminWhoSawAnOlderOrderIsRefused() throws Exception {
    String a = add(districtForm("A", 1, 1));
    String b = add(Areas.form("B", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false));
    long version = listVersion();
    Browser other = people.admin(port).browser();

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.put(AREAS + "/order?version=" + version, Map.of("areas", List.of(a, b))),
            () -> other.put(AREAS + "/order?version=" + version, Map.of("areas", List.of(a, b))));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    assertThat(order()).containsExactly(a, b, everywhereElse());
    assertThat(reorder(version, b, a).code()).as("an old version stays old").isEqualTo("concurrent_update");
  }

  @Test
  void aNewOrderNamesEachAreaOnce() {
    String a = add(districtForm("A", 1, 1));
    String b = add(Areas.form("B", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false));
    long version = listVersion();

    for (Answer answer :
        List.of(
            reorder(version, a),
            reorder(version, a, a),
            reorder(version, a, b, a),
            reorder(version, a, UUID.randomUUID().toString()))) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
      assertThat(answer.code()).isEqualTo("order_does_not_fit");
    }
    assertThat(order()).containsExactly(b, a, everywhereElse());
    assertThat(listVersion()).isEqualTo(version);
  }

  @Test
  void aDeleteWithAnOlderVersionIsRefusedAndOneWithTheNewestGoes() {
    String below = add(Areas.form("Below", Areas.parts("states", List.of("MADHYA_PRADESH")), "IN_DAYS", 5, 5, false));
    String id = add(districtForm("North", 2, 4));
    long version = versionOf(id);
    change(id, version, districtForm("North", 3, 4));

    Answer old = browser.delete(AREAS + "/" + id + "?version=" + version);
    Answer newest = browser.delete(AREAS + "/" + id + "?version=" + (version + 1));

    assertThat(old.status()).isEqualTo(409);
    assertThat(old.code()).isEqualTo("concurrent_update");
    assertThat(newest.status()).as(newest.body()).isEqualTo(204);
    assertThat(order()).containsExactly(below, everywhereElse());
    assertThat(days(0)).as("the next area that covers it").isEqualTo("5 to 5");
    assertThat(browser.get(AREAS + "/" + id).code()).isEqualTo("area_not_found");
    assertThat(browser.delete(AREAS + "/" + id + "?version=" + (version + 1)).status()).isEqualTo(404);
  }

  @Test
  void theAuditLogSaysWhatWasDifferent() {
    String id = add(districtForm("North", 2, 4));
    change(id, versionOf(id), Areas.form("North", districtParts(), "IN_DAYS", 2, 4, true));
    change(id, versionOf(id), Areas.form("Near", districtParts(), "IN_DAYS", 2, 4, true));
    change(id, versionOf(id), Areas.form("Near", Areas.parts("pincodes", List.of(p(2), p(3))), "IN_DAYS", 2, 4, true));
    change(id, versionOf(id), Areas.form("Near", Areas.parts("pincodes", List.of(p(2), p(3))), "NOT_DELIVERED", null, null, false));
    browser.delete(AREAS + "/" + id + "?version=" + versionOf(id));

    assertThat(AuditLog.of(database, admin, id, 6))
        .containsExactly(
            "DELIVERY_AREA_ADDED AREA_COVERS null->districts MADHYA_PRADESH "
                + north
                + ", AREA_NAME null->North, AREA_ORDER null->FIRST, DELIVERY_DAYS null->2 to 4, DELIVERY_RULE null->IN_DAYS",
            "DELIVERY_AREA_CHANGED CASH_ON_DELIVERY null->yes",
            "DELIVERY_AREA_CHANGED AREA_NAME North->Near",
            "DELIVERY_AREA_CHANGED AREA_COVERS districts MADHYA_PRADESH "
                + north
                + "->2 pincodes: "
                + p(2)
                + ", "
                + p(3),
            "DELIVERY_AREA_CHANGED CASH_ON_DELIVERY yes->null, DELIVERY_DAYS 2 to 4->null, DELIVERY_RULE IN_DAYS->NOT_DELIVERED",
            "DELIVERY_AREA_REMOVED AREA_COVERS 2 pincodes: "
                + p(2)
                + ", "
                + p(3)
                + "->null, AREA_NAME Near->null, DELIVERY_RULE NOT_DELIVERED->null");
  }

  @Test
  void aMoveIsInTheAuditLogWithTheNamesInTheirOrder() {
    String a = add(districtForm("A", 1, 1));
    String b = add(Areas.form("B", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false));

    reorder(listVersion(), a, b);

    assertThat(
            await()
                .atMost(Duration.ofSeconds(10))
                .until(
                    () ->
                        database.queryForList(
                            """
                            SELECT change ->> 'before' || ' -> ' || (change ->> 'after')
                              FROM audit.audit_log, jsonb_array_elements(changes) change
                             WHERE action = 'DELIVERY_AREAS_REORDERED' AND actor_id = ? AND subject IS NULL
                            """,
                            String.class,
                            admin.id()),
                    found -> !found.isEmpty()))
        .containsExactly("B, A -> A, B");
  }

  /** A save of the same, or a move to the same order, leaves no trace and keeps the version. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    String id = add(districtForm("North", 2, 4));
    long version = versionOf(id);
    long order = listVersion();

    Answer same = change(id, version, districtForm(" North ", 2, 4));
    Answer sameOrder = reorder(order, id);

    assertThat(same.status()).as(same.body()).isEqualTo(204);
    assertThat(sameOrder.status()).as(sameOrder.body()).isEqualTo(204);
    assertThat(versionOf(id)).isEqualTo(version);
    assertThat(listVersion()).isEqualTo(order);
    change(id, version, districtForm("North", 3, 4));
    assertThat(AuditLog.of(database, admin, id, 2)).hasSize(2);
  }

  @ParameterizedTest
  @CsvSource({
    "IN_DAYS,,",
    "IN_DAYS,2,",
    "IN_DAYS,0,4",
    "IN_DAYS,5,4",
    "IN_DAYS,2,31",
    "NOT_DELIVERED,2,4",
    "NOT_DECIDED,,4"
  })
  void daysThatDoNotFitAreRefused(String rule, Integer fewest, Integer most) {
    Answer answer = browser.post(AREAS, Areas.form("North", districtParts(), rule, fewest, most, false));

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("days_do_not_fit");
  }

  @Test
  void theListCountsWhatEachAreaAnswersForAndWhatAHigherOneTakes() {
    String district = add(districtForm("North", 2, 4));
    String circle = add(circleForm("Near", 15_000, 1, 1, false));

    JsonNode list = list();
    assertThat(listed(circle).path("answersFor").asInt()).isEqualTo(2);
    assertThat(listed(circle).path("coveredAbove").asInt()).isZero();
    assertThat(listed(district).path("answersFor").asInt()).as("only the one without a point").isEqualTo(1);
    assertThat(listed(district).path("coveredAbove").asInt()).isEqualTo(2);
    assertThat(listed(district).path("covers").path("districts").asInt()).isEqualTo(1);
    assertThat(listed(circle).path("covers").path("circles").asInt()).isEqualTo(1);
    assertThat(listed(everywhereElse()).path("answersFor").asInt()).isEqualTo(inShop() - 3);
    assertThat(list.path("pincodes").asInt()).isEqualTo(inShop());
    assertThat(list.path("withoutPoint").asInt())
        .isEqualTo(database.queryForObject("SELECT count(*) FROM inventory.pincodes WHERE latitude IS NULL", Integer.class));
  }

  @Test
  void anAreaShowsItsPartsAndThePincodesItAnswersFor() {
    String unknown = p(50);
    String id =
        add(
            Areas.form(
                "North and more",
                Areas.parts(
                    "districts",
                    List.of(district("MADHYA_PRADESH", "NORTH " + first)),
                    "pincodes",
                    List.of(p(2), unknown),
                    "circles",
                    List.of(Areas.circleOf(middleLatitude, "79", 15_000))),
                "IN_DAYS",
                2,
                4,
                true));

    JsonNode area = area(id);
    assertThat(area.path("name").asString()).isEqualTo("North and more");
    assertThat(area.path("cashOnDelivery").asBoolean()).isTrue();
    assertThat(area.path("parts").path("districts").toString())
        .isEqualTo("[{\"state\":\"MADHYA_PRADESH\",\"name\":\"" + north + "\",\"pincodes\":3}]");
    assertThat(area.path("parts").path("pincodes").toString()).isEqualTo("[\"" + p(2) + "\",\"" + unknown + "\"]");
    assertThat(area.path("parts").path("circles").path(0).path("pincodes").asInt()).isEqualTo(2);
    assertThat(area.path("parts").path("circles").path(0).path("latitude").decimalValue())
        .isEqualByComparingTo(middleLatitude);
    assertThat(area.path("answersFor").asInt()).isEqualTo(4);
    assertThat(StreamSupport.stream(area.path("answered").spliterator(), false).map(one -> one.path("pincode").asString()))
        .containsExactly(p(0), p(1), p(2), p(6));
    assertThat(area.path("answered").path(3).path("latitude").isNull()).as("no point").isTrue();
    assertThat(area.path("unknownPincodes").toString()).isEqualTo("[\"" + unknown + "\"]");
  }

  @Test
  void anAreaNamesTheFirst100PincodesItAnswersFor() {
    List<String> rows = new ArrayList<>();
    for (int n = 10; n < 115; n++) {
      rows.add(p(n) + ",MANY " + first + ",GOA,NA,NA");
    }
    directory.importDirectory(Areas.file(rows.toArray(String[]::new)));
    String id = add(Areas.form("Many", Areas.parts("districts", List.of(district("GOA", "MANY " + first))), "IN_DAYS", 2, 4, false));

    JsonNode area = area(id);

    assertThat(area.path("answersFor").asInt()).isEqualTo(105);
    assertThat(area.path("answered").size()).isEqualTo(100);
    assertThat(area.path("answered").path(0).path("pincode").asString()).isEqualTo(p(10));
    assertThat(area.path("answered").path(99).path("pincode").asString()).isEqualTo(p(109));
  }

  @Test
  void thePlacesAreEveryStateWithItsDistricts() {
    Answer answer = browser.get(AREAS + "/places");
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode states = JSON.readTree(answer.body()).path("items");

    assertThat(StreamSupport.stream(states.spliterator(), false).map(state -> state.path("state").asString()))
        .containsExactlyElementsOf(Arrays.stream(IndianState.values()).map(Enum::name).toList());
    JsonNode madhyaPradesh =
        StreamSupport.stream(states.spliterator(), false)
            .filter(state -> state.path("state").asString().equals("MADHYA_PRADESH"))
            .findFirst()
            .orElseThrow();
    assertThat(
            StreamSupport.stream(madhyaPradesh.path("districts").spliterator(), false)
                .filter(district -> district.path("name").asString().endsWith(" " + first))
                .map(district -> district.path("name").asString() + " " + district.path("pincodes").asInt()))
        .containsExactly(north + " 3", south + " 2");
  }

  @Test
  void thePreviewOfANewCircleNamesWhatMovesAndSavesNothing() {
    long version = listVersion();
    String rest = everywhereElse();
    long restVersion = versionOf(rest);
    long entries = auditEntries();

    Answer answer = browser.post(AREAS + "/preview", circleForm("Near", 15_000, 1, 1, true));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode preview = JSON.readTree(answer.body());
    assertThat(preview.path("moves").toString())
        .isEqualTo(
            "[{\"from\":\"Everywhere else\",\"to\":\"Near\",\"pincodes\":2,\"first\":[\"%s\",\"%s\"]}]"
                .formatted(p(0), p(1)));
    assertThat(preview.path("answersFor").asInt()).isEqualTo(2);
    assertThat(preview.path("withoutPointCount").asInt()).as("the district of the circle").isEqualTo(1);
    assertThat(preview.path("withoutPoint").path(0).path("pincode").asString()).isEqualTo(p(6));
    assertThat(items().size()).as("nothing was saved").isEqualTo(1);
    assertThat(listVersion()).isEqualTo(version);
    assertThat(versionOf(rest)).isEqualTo(restVersion);
    assertThat(auditEntries()).isEqualTo(entries);
    assertThat(estimate(0).outcome()).isEqualTo(DeliveryOutcome.NOT_DECIDED);
  }

  /** A move names its first 5 pincodes in order, and counts them all. */
  @Test
  void aMoveNamesItsFirstFivePincodes() {
    directory.importDirectory(
        Areas.file(
            IntStream.of(15, 11, 14, 10, 13, 12)
                .mapToObj(at -> p(at) + ",EAST " + first + ",MADHYA PRADESH,NA,NA")
                .toArray(String[]::new)));

    Answer answer =
        browser.post(
            AREAS + "/preview",
            Areas.form(
                "East",
                Areas.parts("districts", List.of(district("MADHYA_PRADESH", "EAST " + first))),
                "IN_DAYS",
                2,
                2,
                false));

    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    assertThat(JSON.readTree(answer.body()).path("moves").toString())
        .isEqualTo(
            "[{\"from\":\"Everywhere else\",\"to\":\"East\",\"pincodes\":6,\"first\":[\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"]}]"
                .formatted(p(10), p(11), p(12), p(13), p(14)));
  }

  @Test
  void thePreviewOfAChangeSendsPincodesToTheNextAreaThatCoversThem() {
    add(Areas.form("A list", Areas.parts("pincodes", List.of(p(0))), "IN_DAYS", 5, 5, false));
    String id =
        add(
            Areas.form(
                "Both",
                Areas.parts("districts", List.of(district("MADHYA_PRADESH", "NORTH " + first), district("MADHYA_PRADESH", "SOUTH " + first))),
                "IN_DAYS",
                2,
                4,
                false));
    long version = versionOf(id);

    JsonNode preview =
        preview(
            id,
            version,
            Map.of(
                "form",
                Areas.form(
                    "Both", Areas.parts("districts", List.of(district("MADHYA_PRADESH", "SOUTH " + first))), "IN_DAYS", 2, 4, false)));

    assertThat(preview.path("moves").toString())
        .isEqualTo(
            "[{\"from\":\"Both\",\"to\":\"Everywhere else\",\"pincodes\":2,\"first\":[\"%s\",\"%s\"]},"
                    .formatted(p(1), p(6))
                + "{\"from\":\"Both\",\"to\":\"A list\",\"pincodes\":1,\"first\":[\"%s\"]}]".formatted(p(0)));
    assertThat(preview.path("answersFor").asInt()).isEqualTo(2);
    assertThat(versionOf(id)).isEqualTo(version);
    assertThat(days(1)).isEqualTo("2 to 4");
  }

  @Test
  void thePreviewOfADeleteAndOfNewDays() {
    String id = add(districtForm("North", 2, 4));
    long version = versionOf(id);

    JsonNode delete = preview(id, version, Map.of());
    JsonNode days = preview(id, version, Map.of("form", districtForm("North", 1, 1)));

    assertThat(delete.path("moves").toString())
        .isEqualTo(
            "[{\"from\":\"North\",\"to\":\"Everywhere else\",\"pincodes\":3,\"first\":[\"%s\",\"%s\",\"%s\"]}]"
                .formatted(p(0), p(1), p(6)));
    assertThat(delete.path("answersFor").asInt()).isZero();
    assertThat(days.path("moves").size()).as("new days move no pincode").isZero();
    assertThat(days.path("answersFor").asInt()).isEqualTo(3);
    assertThat(order()).containsExactly(id, everywhereElse());
    assertThat(days(0)).isEqualTo("2 to 4");
  }

  @Test
  void thePreviewNamesThePincodesThatTheDirectoryLacks() {
    Answer answer =
        browser.post(
            AREAS + "/preview",
            Areas.form("A list", Areas.parts("pincodes", List.of(p(0), p(70), p(71))), "IN_DAYS", 2, 4, false));

    JsonNode preview = JSON.readTree(answer.body());
    assertThat(preview.path("unknownPincodes").toString()).isEqualTo("[\"%s\",\"%s\"]".formatted(p(70), p(71)));
    assertThat(preview.path("answersFor").asInt()).isEqualTo(1);
  }

  @Test
  void aPreviewIsRefusedAsTheSaveWouldBe() {
    String id = add(districtForm("North", 2, 4));
    long version = versionOf(id);
    change(id, version, districtForm("North", 3, 4));

    Answer old = browser.post(AREAS + "/" + id + "/preview?version=" + version, Map.of("form", districtForm("North", 1, 1)));
    Answer cash =
        browser.post(AREAS + "/preview", Areas.form("Cash", districtParts(), "NOT_DELIVERED", null, null, true));
    Answer rest =
        browser.post(
            AREAS + "/" + everywhereElse() + "/preview?version=" + versionOf(everywhereElse()), Map.of());
    Answer nothing = browser.post(AREAS + "/preview", Areas.form("Empty", Areas.parts(), "IN_DAYS", 2, 4, false));

    assertThat(old.code()).isEqualTo("concurrent_update");
    assertThat(cash.code()).isEqualTo("cash_needs_delivery");
    assertThat(rest.code()).isEqualTo("everywhere_else_stays");
    assertThat(nothing.code()).isEqualTo("area_covers_nothing");
  }

  @Test
  void theCheckSaysWhichAreaAnswersAndWhy() {
    String list = add(Areas.form("A list", Areas.parts("pincodes", List.of(p(2))), "IN_DAYS", 1, 1, false));
    String district = add(withPlace(districtForm("North", 2, 2), "LAST"));
    String circle = add(withPlace(circleForm("Near", 15_000, 3, 3, true), "LAST"));
    add(withPlace(Areas.form("Madhya Pradesh", Areas.parts("states", List.of("MADHYA_PRADESH")), "IN_DAYS", 4, 4, false), "LAST"));
    assertThat(order()).containsExactly(list, district, circle, listed(order().get(3)).path("id").asString(), everywhereElse());

    assertThat(check(2)).isEqualTo("A list PINCODE null null [\"Madhya Pradesh\"] IN_DAYS 1 1 false");
    assertThat(check(0)).isEqualTo("North DISTRICT null null [\"Near\",\"Madhya Pradesh\"] IN_DAYS 2 2 false");
    assertThat(check(3)).isEqualTo("Madhya Pradesh STATE null null [] IN_DAYS 4 4 false");
    assertThat(check(5)).isEqualTo("Everywhere else EVERYWHERE_ELSE null null [] NOT_DECIDED null null false");

    reorder(listVersion(), circle, list, district, order().get(3));
    JsonNode near = JSON.readTree(browser.get(AREAS + "/check?pincode=" + p(1)).body());
    assertThat(near.path("because").asString()).isEqualTo("CIRCLE");
    assertThat(near.path("radiusMetres").asInt()).isEqualTo(15_000);
    assertThat(near.path("metres").asInt()).as("about 12 km").isBetween(11_000, 13_000);
    assertThat(near.path("cashOnDelivery").asBoolean()).isTrue();
    assertThat(near.path("district").asString()).isEqualTo(north);
    assertThat(near.path("state").asString()).isEqualTo("MADHYA_PRADESH");
    assertThat(near.path("latitude").decimalValue()).isNotNull();
  }

  /** Within one area, its pincode before its state, and the nearest of its circles. */
  @Test
  void theCheckNamesTheMostExactPartOfAnArea() {
    add(Areas.form("Goa", Areas.parts("states", List.of("GOA"), "pincodes", List.of(p(4))), "IN_DAYS", 2, 2, false));
    add(
        Areas.form(
            "Two circles",
            Areas.parts(
                "circles",
                List.of(
                    Areas.circleOf(degrees(Double.parseDouble(middleLatitude) + 0.3), "79.300000", 100_000),
                    Areas.circleOf(middleLatitude, "79.000000", 15_000))),
            "IN_DAYS",
            3,
            3,
            false));

    assertThat(check(4)).isEqualTo("Goa PINCODE null null [] IN_DAYS 2 2 false");
    JsonNode near = JSON.readTree(browser.get(AREAS + "/check?pincode=" + p(0)).body());
    assertThat(near.path("because").asString()).isEqualTo("CIRCLE");
    assertThat(near.path("radiusMetres").asInt()).as("the nearer circle").isEqualTo(15_000);
    assertThat(near.path("metres").asInt()).as("about 3 km").isBetween(2_000, 4_000);
  }

  @Test
  void theCheckOfAPincodeThatTheShopDoesNotKnow() {
    JsonNode unknown = JSON.readTree(browser.get(AREAS + "/check?pincode=" + p(99)).body());
    Answer notAPincode = browser.get(AREAS + "/check?pincode=22600");

    assertThat(unknown.path("outcome").asString()).isEqualTo("UNKNOWN_PINCODE");
    assertThat(unknown.path("area").isNull()).isTrue();
    assertThat(unknown.path("district").isNull()).isTrue();
    assertThat(notAPincode.status()).isEqualTo(400);
    assertThat(notAPincode.code()).isEqualTo("validation_failed");
  }

  @Test
  void anAreaThatIsNotThereIsNotFound() {
    String nowhere = UUID.randomUUID().toString();

    assertThat(browser.get(AREAS + "/" + nowhere).status()).isEqualTo(404);
    assertThat(change(nowhere, 0, districtForm("North", 2, 4)).code()).isEqualTo("area_not_found");
    assertThat(browser.post(AREAS + "/" + nowhere + "/preview?version=0", Map.of()).code()).isEqualTo("area_not_found");
  }

  private String p(int number) {
    return String.valueOf(first + number);
  }

  private static String degrees(double value) {
    return String.format(Locale.ROOT, "%.6f", value);
  }

  private static Map<String, Object> district(String state, String name) {
    return Map.of("state", state, "name", name);
  }

  private Map<String, Object> districtParts() {
    return Areas.parts("districts", List.of(district("MADHYA_PRADESH", "NORTH " + first)));
  }

  private Map<String, Object> districtForm(String name, int fewest, int most) {
    return Areas.form(name, districtParts(), "IN_DAYS", fewest, most, false);
  }

  private Map<String, Object> circleForm(String name, int radius, int fewest, int most, boolean cash) {
    return Areas.form(
        name,
        Areas.parts("circles", List.of(Areas.circleOf(middleLatitude, "79.000000", radius))),
        "IN_DAYS",
        fewest,
        most,
        cash);
  }

  private static Map<String, Object> everywhereElseForm(String rule, Integer fewest, Integer most, boolean cash) {
    return Areas.form("Everywhere else", Areas.parts(), rule, fewest, most, cash);
  }

  private static Map<String, Object> withPlace(Map<String, Object> form, String place) {
    form.put("place", place);
    return form;
  }

  private String add(Map<String, Object> form) {
    Answer answer = browser.post(AREAS, form);
    assertThat(answer.status()).as(answer.body()).isEqualTo(201);
    return JSON.readTree(answer.body()).path("id").asString();
  }

  private Answer change(String id, long version, Map<String, Object> form) {
    return browser.put(AREAS + "/" + id + "?version=" + version, form);
  }

  private Answer reorder(long version, String... ids) {
    return browser.put(AREAS + "/order?version=" + version, Map.of("areas", List.of(ids)));
  }

  private JsonNode preview(String id, long version, Map<String, Object> body) {
    Answer answer = browser.post(AREAS + "/" + id + "/preview?version=" + version, body);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private JsonNode list() {
    Answer answer = browser.get(AREAS);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private JsonNode items() {
    return list().path("items");
  }

  private JsonNode listed(String id) {
    return StreamSupport.stream(items().spliterator(), false)
        .filter(area -> area.path("id").asString().equals(id))
        .findFirst()
        .orElseThrow();
  }

  private List<String> order() {
    return StreamSupport.stream(items().spliterator(), false).map(area -> area.path("id").asString()).toList();
  }

  private JsonNode area(String id) {
    Answer answer = browser.get(AREAS + "/" + id);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body());
  }

  private String everywhereElse() {
    return order().getLast();
  }

  private long versionOf(String id) {
    return listed(id).path("version").asLong();
  }

  private long listVersion() {
    return list().path("version").asLong();
  }

  private DeliveryEstimate estimate(int number) {
    return inventory.deliveryEstimate(new Pincode(p(number)));
  }

  /** As the page of a product says it. */
  private String days(int number) {
    DeliveryEstimate estimate = estimate(number);
    assertThat(estimate.outcome()).as(p(number)).isEqualTo(DeliveryOutcome.IN_DAYS);
    return estimate.fewestDays() + " to " + estimate.mostDays();
  }

  /** The area, why, the circle, the areas below, and what a shopper reads. */
  private String check(int number) {
    Answer answer = browser.get(AREAS + "/check?pincode=" + p(number));
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    JsonNode check = JSON.readTree(answer.body());
    return String.join(
        " ",
        check.path("areaName").asString(),
        check.path("because").asString(),
        check.path("metres").isNull() ? "null" : check.path("metres").asString(),
        check.path("radiusMetres").isNull() ? "null" : check.path("radiusMetres").asString(),
        check.path("alsoCoveredBy").toString(),
        check.path("outcome").asString(),
        check.path("fewestDays").isNull() ? "null" : check.path("fewestDays").asString(),
        check.path("mostDays").isNull() ? "null" : check.path("mostDays").asString(),
        String.valueOf(check.path("cashOnDelivery").asBoolean()));
  }

  private int inShop() {
    return database.queryForObject("SELECT count(*) FROM inventory.pincodes", Integer.class);
  }

  /**
   * The audit entries of areas, counted where they are kept in the transaction of the change, so nothing has
   * to wait for an entry that must not come.
   */
  private long auditEntries() {
    return database.queryForObject(
        """
        SELECT count(*) FROM platform.event_publication
         WHERE listener_id = 'audit.write' AND serialized_event::jsonb ->> 'action' LIKE 'DELIVERY_AREA%'
        """,
        Long.class);
  }
}
