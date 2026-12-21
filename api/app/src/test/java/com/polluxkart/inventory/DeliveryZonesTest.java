package com.polluxkart.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.AuditLog;
import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.People;
import com.polluxkart.People.Person;
import com.polluxkart.inventory.api.PincodeDirectoryApi;
import com.polluxkart.shared.IndianState;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The 36 zones, what admins say about each, and who may say it, over a real database with the rights of the
 * running shop. Each test puts the zones back as a new shop has them.
 */
@IntegrationTest
class DeliveryZonesTest {

  private static final String ZONES = "/api/v1/admin/inventory/delivery-zones";
  private static final String GOA = ZONES + "/GOA";
  private static final JsonMapper JSON = new JsonMapper();

  @LocalServerPort private int port;
  @Autowired private People people;
  @Autowired private JdbcTemplate database;
  @Autowired private PincodeDirectoryApi directory;

  private Person admin;
  private Browser browser;

  @BeforeEach
  void anAdmin() {
    admin = people.admin(port);
    browser = admin.browser();
  }

  @AfterEach
  void zonesAsANewShopHasThem() {
    database.update(
        "UPDATE inventory.delivery_zones SET rule = 'NOT_DECIDED', fewest_days = NULL, most_days = NULL");
  }

  @Test
  void everyStateAndUnionTerritoryIsAZoneThatNobodyDecidedYet() {
    JsonNode zones = zones();

    assertThat(zones.size()).isEqualTo(36);
    assertThat(StreamSupport.stream(zones.spliterator(), false).map(zone -> zone.path("state").asString()))
        .containsExactlyInAnyOrderElementsOf(Arrays.stream(IndianState.values()).map(Enum::name).toList())
        .isSorted();
    for (JsonNode zone : zones) {
      assertThat(zone.path("rule").asString()).isEqualTo("NOT_DECIDED");
      assertThat(zone.path("fewestDays").isNull()).isTrue();
      assertThat(zone.path("mostDays").isNull()).isTrue();
    }
  }

  @Test
  void eachZoneCountsItsPincodes() {
    int before = zone("SIKKIM").path("pincodes").asInt();
    directory.importDirectory("pincode,district,statename\n500001,SAMPLE,SIKKIM\n500002,SAMPLE,Sikkim\n");

    assertThat(zone("SIKKIM").path("pincodes").asInt()).isEqualTo(before + 2);
  }

  @Test
  void anAdminGivesAZoneItsDays() {
    long version = zone("GOA").path("version").asLong();

    Answer answer = change(version, "IN_DAYS", 2, 4);

    assertThat(answer.status()).as(answer.body()).isEqualTo(204);
    JsonNode goa = zone("GOA");
    assertThat(goa.path("rule").asString()).isEqualTo("IN_DAYS");
    assertThat(goa.path("fewestDays").asInt()).isEqualTo(2);
    assertThat(goa.path("mostDays").asInt()).isEqualTo(4);
    assertThat(goa.path("version").asLong()).isEqualTo(version + 1);
    assertThat(zone("KERALA").path("rule").asString()).as("a neighbour").isEqualTo("NOT_DECIDED");
    assertThat(AuditLog.of(database, admin, "GOA", 1))
        .containsExactly("DELIVERY_ZONE_CHANGED DELIVERY_DAYS null->2 to 4, DELIVERY_RULE NOT_DECIDED->IN_DAYS");
  }

  @Test
  void theAuditLogSaysWhatWasDifferent() {
    change(version(), "IN_DAYS", 2, 4);
    change(version(), "IN_DAYS", 3, 5);
    change(version(), "NOT_DELIVERED", null, null);
    change(version(), "NOT_DECIDED", null, null);

    assertThat(AuditLog.of(database, admin, "GOA", 4))
        .containsExactly(
            "DELIVERY_ZONE_CHANGED DELIVERY_DAYS null->2 to 4, DELIVERY_RULE NOT_DECIDED->IN_DAYS",
            "DELIVERY_ZONE_CHANGED DELIVERY_DAYS 2 to 4->3 to 5",
            "DELIVERY_ZONE_CHANGED DELIVERY_DAYS 3 to 5->null, DELIVERY_RULE IN_DAYS->NOT_DELIVERED",
            "DELIVERY_ZONE_CHANGED DELIVERY_RULE NOT_DELIVERED->NOT_DECIDED");
  }

  /** A save that changes nothing leaves no trace. */
  @Test
  void aSaveThatChangesNothingLeavesNoTrace() {
    change(version(), "IN_DAYS", 2, 4);
    JsonNode before = zone("GOA");

    Answer same = change(before.path("version").asLong(), "IN_DAYS", 2, 4);

    assertThat(same.status()).as(same.body()).isEqualTo(204);
    assertThat(zone("GOA")).isEqualTo(before);
    assertThat(change(before.path("version").asLong(), "NOT_DELIVERED", null, null).status()).isEqualTo(204);
    assertThat(AuditLog.of(database, admin, "GOA", 2)).hasSize(2);
  }

  /** The second admin saw an older zone, and must not undo what the first one saved. */
  @Test
  void anAdminWhoSawAnOlderZoneIsRefused() throws Exception {
    long version = version();
    Browser other = people.admin(port).browser();

    List<Answer> answers =
        Browser.atOnce(
            () -> browser.put(GOA + "?version=" + version, form("IN_DAYS", 2, 4)),
            () -> other.put(GOA + "?version=" + version, form("NOT_DELIVERED", null, null)));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 409);
    Answer refused = answers.stream().filter(one -> one.status() == 409).findFirst().orElseThrow();
    assertThat(refused.code()).isEqualTo("concurrent_update");
    assertThat(version()).isEqualTo(version + 1);
    assertThat(change(version, "IN_DAYS", 9, 9).code()).isEqualTo("concurrent_update");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "IN_DAYS,,",
        "IN_DAYS,2,",
        "IN_DAYS,,4",
        "IN_DAYS,0,4",
        "IN_DAYS,5,4",
        "IN_DAYS,2,31",
        "IN_DAYS,-1,2",
        "NOT_DELIVERED,2,4",
        "NOT_DELIVERED,2,",
        "NOT_DECIDED,,4"
      })
  void daysThatDoNotFitAreRefused(String asked) {
    String[] parts = (asked + " ").split(",");
    Integer fewest = parts[1].isBlank() ? null : Integer.valueOf(parts[1].strip());
    Integer most = parts[2].isBlank() ? null : Integer.valueOf(parts[2].strip());

    Answer answer = change(version(), parts[0], fewest, most);

    assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    assertThat(answer.code()).isEqualTo("days_do_not_fit");
    assertThat(zone("GOA").path("rule").asString()).isEqualTo("NOT_DECIDED");
  }

  @Test
  void oneDayAndThirtyDaysAreDaysToo() {
    assertThat(change(version(), "IN_DAYS", 1, 1).status()).isEqualTo(204);
    assertThat(change(version(), "IN_DAYS", 1, 30).status()).isEqualTo(204);
    assertThat(zone("GOA").path("mostDays").asInt()).isEqualTo(30);
  }

  @Test
  void whatIsNoChangeIsRefused() {
    long version = version();
    for (Answer answer :
        List.of(
            browser.put(GOA, form("IN_DAYS", 2, 4)),
            browser.put(GOA + "?version=" + version, Map.of("fewestDays", 2, "mostDays", 4)),
            browser.put(GOA + "?version=" + version, Map.of("rule", "SOMETIMES")),
            browser.put(ZONES + "/ATLANTIS?version=" + version, form("IN_DAYS", 2, 4)))) {
      assertThat(answer.status()).as(answer.body()).isEqualTo(400);
    }
    assertThat(zone("GOA").path("rule").asString()).isEqualTo("NOT_DECIDED");
  }

  /** There are exactly 36 zones. The shop changes them, and never adds or takes one away. */
  @Test
  void theShopKeepsExactlyTheZonesOfIndia() {
    String rights =
        """
        SELECT string_agg(right_name, ' ' ORDER BY right_name)
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege('inventory.delivery_zones', right_name)
        """;

    assertThat(database.queryForObject(rights, String.class)).isEqualTo("SELECT UPDATE");
    assertThatThrownBy(() -> database.update("DELETE FROM inventory.delivery_zones WHERE state = 'GOA'"))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  /** Our own rule comes first, and the database refuses the same, whatever the code does. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "rule = 'IN_DAYS'",
        "rule = 'IN_DAYS', fewest_days = 2",
        "rule = 'IN_DAYS', fewest_days = 5, most_days = 4",
        "rule = 'IN_DAYS', fewest_days = 0, most_days = 4",
        "rule = 'IN_DAYS', fewest_days = 2, most_days = 31",
        "rule = 'NOT_DELIVERED', fewest_days = 2, most_days = 4",
        "rule = 'NOT_DECIDED', most_days = 4",
        "rule = 'SOMETIMES'"
      })
  void theDatabaseRefusesDaysThatDoNotFit(String change) {
    assertThatThrownBy(
            () -> database.update("UPDATE inventory.delivery_zones SET " + change + " WHERE state = 'GOA'"))
        .isInstanceOf(DataAccessException.class);
  }

  private JsonNode zones() {
    Answer answer = browser.get(ZONES);
    assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    return JSON.readTree(answer.body()).path("items");
  }

  private JsonNode zone(String state) {
    return StreamSupport.stream(zones().spliterator(), false)
        .filter(zone -> zone.path("state").asString().equals(state))
        .findFirst()
        .orElseThrow();
  }

  private long version() {
    return zone("GOA").path("version").asLong();
  }

  private Answer change(long version, String rule, Integer fewest, Integer most) {
    return browser.put(GOA + "?version=" + version, form(rule, fewest, most));
  }

  /** A field that is null is left out, as the website leaves it out. */
  private static Map<String, Object> form(String rule, Integer fewest, Integer most) {
    Map<String, Object> form = new HashMap<>();
    form.put("rule", rule);
    if (fewest != null) {
      form.put("fewestDays", fewest);
    }
    if (most != null) {
      form.put("mostDays", most);
    }
    return form;
  }
}
