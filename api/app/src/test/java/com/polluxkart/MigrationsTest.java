package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class MigrationsTest {

  static final List<String> SCHEMAS = Migrations.SCHEMAS;

  /** A made-up service that follows the pattern written down for every service. */
  private static final Migrations SAMPLE =
      new Migrations("migrationfixtures/good", List.of("sample"));

  @Test
  void buildsEverySchemaFromNothingAndThenHasNothingLeftToDo() {
    String database = TestDatabase.createEmpty();

    assertThat(new Migrations().run(database, TestDatabase.MIGRATOR_PASSWORD)).isPositive();
    assertThat(new Migrations().run(database, TestDatabase.MIGRATOR_PASSWORD)).isZero();

    assertThat(
            migrator(database)
                .queryForList(
                    "SELECT schemaname FROM pg_tables WHERE tablename = 'flyway_schema_history'",
                    String.class))
        .containsExactlyInAnyOrderElementsOf(SCHEMAS);
  }

  /** A folder that is missing from the list, or in the wrong module, would silently never run. */
  @Test
  void everyMigrationFolderBelongsToItsModuleAndIsOnTheList() throws IOException {
    var modulesBySchema = new TreeMap<String, String>();
    try (var folders = Files.newDirectoryStream(Path.of(".."), Files::isDirectory)) {
      for (Path module : folders) {
        Path migrations = module.resolve("src/main/resources/db/migration");
        if (Files.isDirectory(migrations)) {
          try (var schemas = Files.newDirectoryStream(migrations)) {
            schemas.forEach(
                schema ->
                    modulesBySchema.put(
                        schema.getFileName().toString(), module.getFileName().toString()));
          }
        }
      }
    }

    assertThat(modulesBySchema.keySet()).containsExactlyInAnyOrderElementsOf(SCHEMAS);
    // "order" is a reserved word in SQL, and app's own tables are called platform.
    var exceptions = Map.of("orders", "order", "platform", "app");
    assertThat(modulesBySchema)
        .allSatisfy(
            (schema, module) ->
                assertThat(module).isEqualTo(exceptions.getOrDefault(schema, schema)));
  }

  /** Alone in a database, so using another service's tables fails because they are not there. */
  @ParameterizedTest
  @FieldSource("SCHEMAS")
  void aServicesMigrationsStayInItsOwnSchema(String schema) {
    String database = TestDatabase.createEmpty();
    new Migrations("db/migration", withPlatform(schema))
        .run(database, TestDatabase.MIGRATOR_PASSWORD);

    assertThat(schemasWithTables(database)).isSubsetOf(withPlatform(schema));
  }

  @Test
  void aMigrationThatLeavesItsSchemaIsNoticed() {
    String database = TestDatabase.createEmpty();
    new Migrations("migrationfixtures/bad", List.of("trespasser"))
        .run(database, TestDatabase.MIGRATOR_PASSWORD);

    assertThat(schemasWithTables(database)).contains("public");
  }

  @ParameterizedTest
  @ValueSource(strings = {"misnamed", "nowhere"})
  void aFileOrFolderFlywayWouldSkipStopsIt(String schema) {
    var migrations = new Migrations("migrationfixtures/bad", List.of(schema));

    assertThatThrownBy(
            () -> migrations.run(TestDatabase.createEmpty(), TestDatabase.MIGRATOR_PASSWORD))
        .isInstanceOf(FlywayException.class);
  }

  /** PostgreSQL would name the shopper whose rows are in the way, and this ends up in a log. */
  @Test
  void aMigrationThatFailsNamesTheRuleAndNotTheRow() {
    var migrations = new Migrations("migrationfixtures/bad", List.of("duplicates"));

    assertThatThrownBy(
            () -> migrations.run(TestDatabase.createEmpty(), TestDatabase.MIGRATOR_PASSWORD))
        .isInstanceOf(FlywayException.class)
        .satisfies(
            e -> {
              var text = new StringWriter();
              e.printStackTrace(new PrintWriter(text));
              assertThat(text.toString()).contains("one_account_each");
              Logs.assertNeverMention(text.toString(), "priya@example.com");
            });
  }

  @Test
  void theShopCanChangeRowsButNotTables() {
    JdbcTemplate shop = shopOnTheSample();

    assertThatCode(
            () -> {
              shop.update("INSERT INTO sample.things (name) VALUES ('lamp')");
              shop.update("UPDATE sample.things SET name = 'phone'");
              shop.queryForObject("SELECT name FROM sample.things", String.class);
              shop.update("DELETE FROM sample.things");
            })
        .doesNotThrowAnyException();
    assertDenied(shop, "CREATE TABLE sample.more (id int)");
    assertDenied(shop, "CREATE TABLE public.more (id int)");
    assertDenied(shop, "CREATE SCHEMA more");
    assertNotOwner(shop, "ALTER TABLE sample.things ADD COLUMN more int");
    assertNotOwner(shop, "DROP TABLE sample.things");
    assertDenied(shop, "TRUNCATE sample.things");
    assertDenied(shop, "SELECT * FROM sample.flyway_schema_history");
  }

  @Test
  void theShopCannotRewriteHistory() {
    JdbcTemplate shop = shopOnTheSample();

    shop.update("INSERT INTO sample.history (note) VALUES ('sold')");
    assertThat(shop.queryForObject("SELECT note FROM sample.history", String.class))
        .isEqualTo("sold");
    assertDenied(shop, "UPDATE sample.history SET note = 'returned'");
    assertDenied(shop, "DELETE FROM sample.history");
  }

  /** The comparison quietly becomes case-sensitive when the shop cannot see the extension. */
  @Test
  void theShopComparesEmailsWithoutRegardToCase() {
    JdbcTemplate shop = connect(TestDatabase.shared(), "pk_app", TestDatabase.APP_PASSWORD);

    assertThat(shop.queryForObject("SELECT 'A@Shop.in'::citext = 'a@shop.in'", Boolean.class))
        .isTrue();
    assertThat(shop.queryForObject("SELECT similarity('samsang', 'samsung') > 0.3", Boolean.class))
        .isTrue();
  }

  private static JdbcTemplate shopOnTheSample() {
    String database = TestDatabase.createEmpty();
    SAMPLE.run(database, TestDatabase.MIGRATOR_PASSWORD);
    return connect(database, "pk_app", TestDatabase.APP_PASSWORD);
  }

  private static void assertDenied(JdbcTemplate shop, String sql) {
    assertThatThrownBy(() -> shop.execute(sql))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("permission denied");
  }

  private static void assertNotOwner(JdbcTemplate shop, String sql) {
    assertThatThrownBy(() -> shop.execute(sql))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("must be owner");
  }

  private static List<String> withPlatform(String schema) {
    return schema.equals("platform") ? List.of(schema) : List.of("platform", schema);
  }

  private static List<String> schemasWithTables(String database) {
    return migrator(database)
        .queryForList(
            """
            SELECT DISTINCT schemaname FROM pg_tables
             WHERE schemaname NOT IN ('pg_catalog', 'information_schema')
            """,
            String.class);
  }

  private static JdbcTemplate migrator(String database) {
    return connect(database, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD);
  }

  private static JdbcTemplate connect(String database, String user, String password) {
    return new JdbcTemplate(new DriverManagerDataSource(database, user, password));
  }
}
