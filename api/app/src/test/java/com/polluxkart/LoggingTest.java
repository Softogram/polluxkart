package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Secret;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** What the program writes while it starts, and what a database error may say. */
@ExtendWith(OutputCaptureExtension.class)
class LoggingTest {

  private int before;

  /** The database starts first, so that its own lines are not taken for ours. */
  @BeforeEach
  void skipWhatIsAlreadyThere(CapturedOutput output) {
    TestDatabase.shared();
    before = output.getAll().length();
  }

  @Test
  void everyLineOfAStartIsJson(CapturedOutput output) {
    start("--server.port=0").close();

    String written = output.getAll().substring(before);
    Logs.assertNeverMention(
        written, TestDatabase.APP_PASSWORD, TestDatabase.MIGRATOR_PASSWORD);
    assertThat(Logs.readAll(written))
        .isNotEmpty()
        .allSatisfy(
            line -> {
              assertThat(line.path("level").asString()).isNotBlank();
              assertThat(line.path("message").asString()).isNotBlank();
              assertThat(line.path("@timestamp").asString()).isNotBlank();
              // Spring Security writes such a line when it makes up a password of its own.
              assertThat(line.path("message").asString()).doesNotContain("security password");
            });
  }

  @Test
  void aStartThatFailsIsJsonToo(CapturedOutput output) {
    assertThatThrownBy(() -> start("--polluxkart.site.public-url=nonsense"))
        .isInstanceOf(Exception.class);

    assertThat(Logs.readAll(output.getAll().substring(before)))
        .filteredOn(line -> line.path("level").asString().equals("ERROR"))
        .singleElement()
        .satisfies(
            line ->
                assertThat(line.path("message").asString()).contains("POLLUXKART_SITE_PUBLIC_URL"));
  }

  /** PostgreSQL explains a duplicate by repeating the row's value, which can be a shopper's email. */
  @Test
  void aDatabaseErrorNamesTheRuleAndNotTheValue() {
    String database = TestDatabase.createEmpty();
    var migrator =
        new JdbcTemplate(
            new DriverManagerDataSource(database, "pk_migrator", TestDatabase.MIGRATOR_PASSWORD));
    migrator.execute("CREATE SCHEMA test");
    migrator.execute("CREATE TABLE test.shopper (email text CONSTRAINT one_account_each UNIQUE)");
    migrator.execute("GRANT USAGE ON SCHEMA test TO pk_app");
    migrator.execute("GRANT SELECT, INSERT ON test.shopper TO pk_app");
    var settings = new DatabaseSettings(database, new Secret(TestDatabase.APP_PASSWORD));
    var shop = new JdbcTemplate(new DatabaseConfiguration().dataSource(settings));
    String insert = "INSERT INTO test.shopper VALUES (?)";
    shop.update(insert, "priya@example.com");

    assertThatThrownBy(() -> shop.update(insert, "priya@example.com"))
        .isInstanceOf(DuplicateKeyException.class)
        .satisfies(LoggingTest::assertNamesOnlyTheRule);
    assertThatThrownBy(
            () -> shop.batchUpdate(insert, List.<Object[]>of(new Object[] {"priya@example.com"})))
        .isInstanceOf(DuplicateKeyException.class)
        .satisfies(LoggingTest::assertNamesOnlyTheRule);
  }

  private static void assertNamesOnlyTheRule(Throwable e) {
    var text = new StringWriter();
    e.printStackTrace(new PrintWriter(text));
    assertThat(text.toString()).contains("one_account_each");
    Logs.assertNeverMention(text.toString(), "priya@example.com");
  }

  private static ConfigurableApplicationContext start(String setting) {
    return new SpringApplicationBuilder(PolluxKartApplication.class)
        .run(setting, "--polluxkart.database.url=" + TestDatabase.shared());
  }
}
