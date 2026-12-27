package com.polluxkart;

import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;

/**
 * Brings the database up to date, one schema after another. Each service has its own files and its own
 * record of which ones ran, so it can move to its own database later and take both with it.
 */
final class Migrations {

  /** In the order they run. A service adds its schema here together with its first migration. */
  static final List<String> SCHEMAS =
      List.of(
          "platform", "notification", "audit", "identity", "media", "catalog", "inventory", "cart",
          "shipping", "promotion", "payment", "invoice", "orders", "review");

  private final String folder;
  private final List<String> schemas;

  Migrations() {
    this("db/migration", SCHEMAS);
  }

  Migrations(String folder, List<String> schemas) {
    this.folder = folder;
    this.schemas = schemas;
  }

  /** Returns how many files it applied. */
  int run(String url, String migratorPassword) {
    int applied = 0;
    for (String schema : schemas) {
      applied +=
          Flyway.configure()
              .dataSource(url, "pk_migrator", migratorPassword)
              // An error names the rule that a row breaks, and not the values in that row.
              .jdbcProperties(Map.of("logServerErrorDetail", "false"))
              .schemas(schema)
              .locations("classpath:" + folder + "/" + schema)
              // Flyway skips a missing folder or a misspelled file name unless it is told not to.
              .failOnMissingLocations(true)
              .validateMigrationNaming(true)
              .load()
              .migrate()
              .migrationsExecuted;
    }
    return applied;
  }
}
