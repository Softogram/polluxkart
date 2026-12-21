package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.Pincode;
import com.polluxkart.inventory.internal.persistence.DeliveryAnswers;
import com.polluxkart.shared.IndianState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The migration of #327, which turns the 36 zones of #122 into delivery areas, on a database of its own as
 * #122 left it. It must change no answer: every pincode reads after it what it read before.
 */
class DeliveryAreasMigrationTest {

  /** The last migration of inventory before #327. */
  private static final String BEFORE = "20261221060000";

  /** What #122 asked, written down here as it was, so that the old answers do not depend on new code. */
  private static final String OLD_ESTIMATE =
      """
      SELECT p.pincode, p.district, p.state, z.rule, z.fewest_days, z.most_days
        FROM inventory.pincodes p
        JOIN inventory.delivery_zones z ON z.state = p.state
      """;

  /** A rule of the database or a right, and not a mistake in the SQL of the test. */
  private static final String BROKEN_RULE = "(?s).*(violates|permission denied|cannot delete).*";

  private static JdbcTemplate shop;
  private static JdbcTemplate migrator;
  private static Map<String, String> before;
  private static List<String> pincodes;

  /**
   * One pincode in each state and union territory, two in some, and the made-up ones of the sample; the
   * states decided in every way that #122 allowed.
   */
  @BeforeAll
  static void aShopAsIssue122LeftIt() {
    String url = TestDatabase.createEmpty();
    List<String> others = new ArrayList<>(Migrations.SCHEMAS);
    others.remove("inventory");
    new Migrations("db/migration", others).run(url, TestDatabase.MIGRATOR_PASSWORD);
    Flyway.configure()
        .dataSource(url, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD)
        .schemas("inventory")
        .locations("classpath:db/migration/inventory")
        .target(BEFORE)
        .load()
        .migrate();
    shop = new JdbcTemplate(new DriverManagerDataSource(url, "pk_app", TestDatabase.APP_PASSWORD));
    migrator = new JdbcTemplate(new DriverManagerDataSource(url, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD));
    assertThat(shop.queryForObject("SELECT count(*) FROM inventory.delivery_zones", Integer.class)).isEqualTo(36);

    IndianState[] states = IndianState.values();
    for (int at = 0; at < states.length; at++) {
      shop.update(
          "INSERT INTO inventory.pincodes (pincode, district, state) VALUES (?, ?, ?)",
          String.valueOf(500_000 + at),
          "Sample " + at,
          states[at].name());
      if (at % 3 == 0) {
        shop.update(
            "INSERT INTO inventory.pincodes (pincode, district, state) VALUES (?, ?, ?)",
            String.valueOf(510_000 + at),
            "Sample Two",
            states[at].name());
      }
      // Not decided, in days, not delivered, and days of every length.
      switch (at % 4) {
        case 0 -> {}
        case 1 -> zone(states[at], "IN_DAYS", 1 + at % 5, 1 + at % 5 + at % 7);
        case 2 -> zone(states[at], "NOT_DELIVERED", null, null);
        default -> zone(states[at], "IN_DAYS", 30, 30);
      }
    }
    for (String[] sample :
        List.of(
            new String[] {"999001", "Sample North", "UTTAR_PRADESH"},
            new String[] {"999011", "Sample Hills", "LADAKH"},
            new String[] {"999021", "Sample Coast", "GOA"},
            new String[] {"999031", "Sample Island", "ANDAMAN_AND_NICOBAR_ISLANDS"},
            new String[] {"999041", "Sample Valley", "JAMMU_AND_KASHMIR"})) {
      shop.update("INSERT INTO inventory.pincodes (pincode, district, state) VALUES (?, ?, ?)", (Object[]) sample);
    }
    zone(IndianState.JAMMU_AND_KASHMIR, "IN_DAYS", 4, 9);
    zone(IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU, "NOT_DELIVERED", null, null);
    zone(IndianState.ANDAMAN_AND_NICOBAR_ISLANDS, "IN_DAYS", 7, 12);

    before = new TreeMap<>();
    shop.query(
        OLD_ESTIMATE,
        row -> {
          String rule = row.getString("rule");
          String outcome = rule.equals("IN_DAYS") || rule.equals("NOT_DELIVERED") ? rule : "NOT_DECIDED";
          before.put(
              row.getString("pincode"),
              String.join(
                  " ",
                  outcome,
                  row.getString("district"),
                  row.getString("state"),
                  String.valueOf(row.getObject("fewest_days")),
                  String.valueOf(row.getObject("most_days"))));
        });
    pincodes = List.copyOf(before.keySet());
    before.put("999999", "UNKNOWN_PINCODE null null null null");

    new Migrations().run(url, TestDatabase.MIGRATOR_PASSWORD);
  }

  @Test
  void everyPincodeReadsWhatItReadBefore() {
    DeliveryAnswers answers = new DeliveryAnswers(JdbcClient.create(shop));
    Map<String, String> after = new TreeMap<>();
    for (String pincode : before.keySet()) {
      DeliveryEstimate estimate = answers.estimateFor(new Pincode(pincode));
      assertThat(estimate.cashOnDelivery()).as("nobody said yes to cash yet").isFalse();
      after.put(
          pincode,
          String.join(
              " ",
              estimate.outcome().name(),
              String.valueOf(estimate.district()),
              estimate.state() == null ? "null" : estimate.state().name(),
              String.valueOf(estimate.fewestDays()),
              String.valueOf(estimate.mostDays())));
    }

    assertThat(after).hasSize(before.size()).isEqualTo(before);
    assertThat(before.values()).as("every kind of answer was asked")
        .anyMatch(answer -> answer.startsWith("IN_DAYS"))
        .anyMatch(answer -> answer.startsWith("NOT_DELIVERED"))
        .anyMatch(answer -> answer.startsWith("NOT_DECIDED"))
        .anyMatch(answer -> answer.startsWith("UNKNOWN_PINCODE"));
  }

  /** The view that counts and previews use gives each pincode the same area as the one question. */
  @Test
  void theViewOfAnswersAgreesWithTheEstimateOfEachPincode() {
    Map<String, String> fromView = new TreeMap<>();
    shop.query(
        """
        SELECT d.pincode, a.rule, a.fewest_days, a.most_days
          FROM inventory.delivery_answers d
          JOIN inventory.delivery_areas a ON a.id = d.area_id
        """,
        row -> {
          fromView.put(
              row.getString("pincode"),
              row.getString("rule") + " " + row.getObject("fewest_days") + " " + row.getObject("most_days"));
        });

    assertThat(fromView.keySet()).containsExactlyElementsOf(pincodes);
    for (String pincode : pincodes) {
      String[] old = before.get(pincode).split(" ");
      assertThat(fromView.get(pincode))
          .as(pincode)
          .isEqualTo(old[0] + " " + old[old.length - 2] + " " + old[old.length - 1]);
    }
  }

  @Test
  void eachDecidedStateBecameAnAreaOfItsOwnInTheOrderOfTheirNames() {
    List<String> areas =
        shop.queryForList(
            """
            SELECT a.name || ': ' || coalesce(string_agg(p.kind || ' ' || p.state, ', '), 'nothing') || ', '
                   || a.rule || ' ' || coalesce(a.fewest_days || ' to ' || a.most_days, '-')
                   || CASE WHEN a.cash_on_delivery THEN ', cash' ELSE '' END
              FROM inventory.delivery_areas a
              LEFT JOIN inventory.delivery_area_parts p ON p.area_id = a.id
             GROUP BY a.id
             ORDER BY a.position NULLS LAST
            """,
            String.class);

    assertThat(areas)
        .contains(
            "Andaman and Nicobar Islands: STATE ANDAMAN_AND_NICOBAR_ISLANDS, IN_DAYS 7 to 12",
            "Dadra and Nagar Haveli and Daman and Diu: STATE DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU, NOT_DELIVERED -",
            "Jammu and Kashmir: STATE JAMMU_AND_KASHMIR, IN_DAYS 4 to 9")
        .endsWith("Everywhere else: nothing, NOT_DECIDED -")
        .noneMatch(area -> area.contains(", cash"));
    List<String> names = areas.stream().map(area -> area.substring(0, area.indexOf(':'))).toList();
    assertThat(names.subList(0, names.size() - 1)).isSorted();
    int decided =
        (int)
            Arrays.stream(IndianState.values())
                .filter(state -> state.ordinal() % 4 != 0 || isChangedLater(state))
                .count();
    assertThat(areas).hasSize(decided + 1);
  }

  /** The states keep only their names, which the pincodes and the parts of areas point at. */
  @Test
  void theStatesStayAndKeepNothingElse() {
    assertThat(
            shop.queryForList(
                """
                SELECT column_name FROM information_schema.columns
                 WHERE table_schema = 'inventory' AND table_name = 'states'
                """,
                String.class))
        .containsExactly("state");
    assertThat(shop.queryForObject("SELECT count(*) FROM inventory.states", Integer.class)).isEqualTo(36);
  }

  @Test
  void aNewShopHasOnlyEverywhereElse() {
    String url = TestDatabase.createEmpty();
    new Migrations().run(url, TestDatabase.MIGRATOR_PASSWORD);
    var fresh = new JdbcTemplate(new DriverManagerDataSource(url, "pk_app", TestDatabase.APP_PASSWORD));

    assertThat(
            fresh.queryForList(
                "SELECT name || ' ' || everywhere_else || ' ' || rule || ' ' || (position IS NULL) FROM inventory.delivery_areas",
                String.class))
        .containsExactly("Everywhere else true NOT_DECIDED true");
    assertThat(fresh.queryForObject("SELECT count(*) FROM inventory.delivery_area_parts", Integer.class)).isZero();
  }

  /** The shop reads the states, and changes an area only in what an admin may change. */
  @Test
  void theShopHasOnlyTheRightsItNeeds() {
    assertThat(rights("inventory.states")).isEqualTo("SELECT");
    assertThat(rights("inventory.delivery_areas")).isEqualTo("DELETE INSERT SELECT");
    assertThat(columns("inventory.delivery_areas"))
        .isEqualTo("cash_on_delivery fewest_days most_days name position rule version");
    assertThat(rights("inventory.delivery_area_parts")).isEqualTo("DELETE INSERT SELECT");
    assertThat(columns("inventory.delivery_area_parts")).isEmpty();
    assertThat(rights("inventory.delivery_area_list")).isEqualTo("SELECT");
    assertThat(columns("inventory.delivery_area_list")).isEqualTo("version");
    assertThat(rights("inventory.delivery_coverage")).isEqualTo("SELECT");
    assertThat(rights("inventory.delivery_answers")).isEqualTo("SELECT");
    assertThat(rights("inventory.pincodes")).isEqualTo("INSERT SELECT UPDATE");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE inventory.states SET state = 'ATLANTIS' WHERE state = 'GOA'",
        "DELETE FROM inventory.states WHERE state = 'GOA'",
        "DELETE FROM inventory.delivery_areas WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET everywhere_else = true WHERE NOT everywhere_else",
        "UPDATE inventory.delivery_areas SET id = uuidv7() WHERE everywhere_else",
        "UPDATE inventory.delivery_area_list SET everywhere_else = NULL",
        "DELETE FROM inventory.delivery_area_list",
        "INSERT INTO inventory.delivery_area_list (id, everywhere_else) SELECT false, everywhere_else FROM inventory.delivery_area_list",
        "UPDATE inventory.delivery_area_parts SET state = 'GOA'"
      })
  void theShopMayNot(String change) {
    assertThatThrownBy(() -> shop.update(change)).as(change).isInstanceOf(DataAccessException.class)
        .hasMessageMatching(BROKEN_RULE);
  }

  /** Our own rules come first, and the database refuses the same, whatever the code does. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "UPDATE inventory.delivery_areas SET rule = 'IN_DAYS' WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'IN_DAYS', fewest_days = 5, most_days = 4 WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'IN_DAYS', fewest_days = 0, most_days = 4 WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'IN_DAYS', fewest_days = 2, most_days = 31 WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'NOT_DELIVERED', fewest_days = 2, most_days = 4 WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'NOT_DELIVERED', cash_on_delivery = true WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET cash_on_delivery = true WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET rule = 'SOMETIMES' WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET name = 'Rest of India' WHERE everywhere_else",
        "UPDATE inventory.delivery_areas SET position = 100 WHERE everywhere_else",
        "INSERT INTO inventory.delivery_areas (name, position) VALUES ('', 100)",
        "INSERT INTO inventory.delivery_areas (name, position) VALUES (repeat('a', 61), 100)",
        "INSERT INTO inventory.delivery_areas (name, position) VALUES ('No place', NULL)",
        "INSERT INTO inventory.delivery_areas (name, position) VALUES ('EVERYWHERE ELSE', 100)",
        "INSERT INTO inventory.delivery_areas (name, everywhere_else) VALUES ('Everywhere else', true)",
        "INSERT INTO inventory.delivery_areas (name, position) SELECT 'Same place', min(position) FROM inventory.delivery_areas",
        "INSERT INTO inventory.delivery_areas (name, position) VALUES ('jammu AND kashmir', 100)"
      })
  void theDatabaseRefusesAnAreaThatCannotBe(String change) {
    assertThatThrownBy(() -> shop.update(change)).as(change).isInstanceOf(DataAccessException.class)
        .hasMessageMatching(BROKEN_RULE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "'STATE', 'ANDAMAN_AND_NICOBAR_ISLANDS', NULL, NULL, NULL, NULL, NULL",
        "'STATE', NULL, NULL, NULL, NULL, NULL, NULL",
        "'STATE', 'ATLANTIS', NULL, NULL, NULL, NULL, NULL",
        "'STATE', 'KERALA', 'Sample', NULL, NULL, NULL, NULL",
        "'DISTRICT', 'KERALA', NULL, NULL, NULL, NULL, NULL",
        "'DISTRICT', 'KERALA', '', NULL, NULL, NULL, NULL",
        "'PINCODE', NULL, NULL, '099999', NULL, NULL, NULL",
        "'PINCODE', NULL, NULL, '99999', NULL, NULL, NULL",
        "'CIRCLE', NULL, NULL, NULL, 22, 79, NULL",
        "'CIRCLE', NULL, NULL, NULL, 22, 79, 999",
        "'CIRCLE', NULL, NULL, NULL, 22, 79, 500001",
        "'CIRCLE', NULL, NULL, NULL, 5.9, 79, 15000",
        "'CIRCLE', NULL, NULL, NULL, 22, 98.1, 15000",
        "'CIRCLE', 'GOA', NULL, NULL, 22, 79, 15000",
        "'SHAPE', NULL, NULL, NULL, NULL, NULL, NULL"
      })
  void theDatabaseRefusesAPartThatCannotBe(String values) {
    String area =
        shop.queryForObject(
            "SELECT id::text FROM inventory.delivery_areas WHERE name = 'Andaman and Nicobar Islands'", String.class);

    assertThatThrownBy(
            () ->
                shop.update(
                    "INSERT INTO inventory.delivery_area_parts (area_id, kind, state, district, pincode, latitude, longitude, radius_metres) VALUES (?::uuid, "
                        + values
                        + ")",
                    area))
        .as(values)
        .isInstanceOf(DataAccessException.class)
        .hasMessageMatching(BROKEN_RULE);
  }

  @Test
  void everywhereElseHasNoParts() {
    String rest = shop.queryForObject("SELECT id::text FROM inventory.delivery_areas WHERE everywhere_else", String.class);

    for (String flag : List.of("false", "true")) {
      assertThatThrownBy(
              () ->
                  shop.update(
                      "INSERT INTO inventory.delivery_area_parts (area_id, of_everywhere_else, kind, state) VALUES (?::uuid, "
                          + flag
                          + ", 'STATE', 'KERALA')",
                      rest))
          .as(flag)
          .isInstanceOf(DataAccessException.class)
        .hasMessageMatching(BROKEN_RULE);
    }
  }

  private static boolean isChangedLater(IndianState state) {
    return state == IndianState.JAMMU_AND_KASHMIR
        || state == IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU
        || state == IndianState.ANDAMAN_AND_NICOBAR_ISLANDS;
  }

  private static void zone(IndianState state, String rule, Integer fewest, Integer most) {
    shop.update(
        "UPDATE inventory.delivery_zones SET rule = ?, fewest_days = ?, most_days = ? WHERE state = ?",
        rule,
        fewest,
        most,
        state.name());
  }

  private static String rights(String table) {
    return shop.queryForObject(
        """
        SELECT coalesce(string_agg(right_name, ' ' ORDER BY right_name), '')
          FROM unnest(ARRAY['SELECT', 'INSERT', 'UPDATE', 'DELETE', 'TRUNCATE']) AS right_name
         WHERE has_table_privilege(?, right_name)
        """,
        String.class,
        table);
  }

  /** The columns that the shop may change, when it may not change the whole row. */
  private static String columns(String table) {
    return migrator.queryForObject(
        """
        SELECT coalesce(string_agg(column_name, ' ' ORDER BY column_name), '')
          FROM information_schema.column_privileges
         WHERE table_schema || '.' || table_name = ? AND grantee = 'pk_app' AND privilege_type = 'UPDATE'
        """,
        String.class,
        table);
  }
}
