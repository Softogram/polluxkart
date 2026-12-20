package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** The program run as {@code java -jar app.jar migrate}. The password comes from application.yml. */
@ExtendWith(OutputCaptureExtension.class)
class MigrateCommandTest {

  @Test
  void bringsTheDatabaseUpToDateWithoutOpeningTheShop(CapturedOutput output) {
    String database = TestDatabase.createEmpty();

    PolluxKartApplication.main(
        new String[] {"migrate", "--polluxkart.database.url=" + database});

    var migrator =
        new JdbcTemplate(
            new DriverManagerDataSource(database, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD));
    assertThat(
            migrator.queryForObject(
                "SELECT count(*) FROM platform.flyway_schema_history", Integer.class))
        .isPositive();
    assertThat(output).doesNotContain("Tomcat").doesNotContain(TestDatabase.MIGRATOR_PASSWORD);
  }

  @Test
  void failsWhenTheDatabaseRefuses() {
    assertThatThrownBy(
            () ->
                PolluxKartApplication.main(
                    new String[] {
                      "migrate",
                      "--polluxkart.database.url=" + TestDatabase.shared(),
                      "--polluxkart.database.migrator-password=wrong"
                    }))
        .isInstanceOf(Exception.class)
        .hasStackTraceContaining("pk_migrator");
  }

  /** Otherwise a typing mistake in a deploy script would open the shop and skip the migrations. */
  @Test
  void refusesACommandItDoesNotKnow() {
    assertThatThrownBy(() -> PolluxKartApplication.main(new String[] {"migrte"}))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("unknown command [migrte], the only one is migrate");
  }
}
