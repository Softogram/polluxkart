package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.net.ServerSocket;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** The program run as {@code java -jar app.jar make-admin ...}, as somebody does on the server. */
@ExtendWith(OutputCaptureExtension.class)
class AdminCommandTest {

  private static final String PRIYA = "priya.sharma@example.com";

  private static String url;
  private static JdbcTemplate database;

  private String priya;

  @BeforeAll
  static void aShopOfItsOwn() {
    url = TestDatabase.createEmpty();
    new Migrations().run(url, TestDatabase.MIGRATOR_PASSWORD);
    database =
        new JdbcTemplate(new DriverManagerDataSource(url, "pk_app", TestDatabase.APP_PASSWORD));
  }

  @BeforeEach
  void priyaIsAShopperWithTwoDevices() {
    database.update("DELETE FROM identity.users");
    priya =
        database.queryForObject(
            "INSERT INTO identity.users (email, password_hash, created_at)"
                + " VALUES (?, 'a hash', now()) RETURNING id::text",
            String.class,
            PRIYA);
    for (String token : new String[] {"phone", "laptop"}) {
      database.update(
          "INSERT INTO identity.user_sessions (user_id, token_hash, created_at, last_used_at)"
              + " VALUES (?::uuid, ?, now(), now())",
          priya,
          token.getBytes());
    }
  }

  @Test
  void makesAnAdminOfSomebodyWithAnAccount(CapturedOutput output) {
    database.update("INSERT INTO identity.users (email, created_at) VALUES ('rahul@example.com', now())");
    int before = output.getOut().length();

    makeAdmin("Priya.Sharma@example.com");

    assertThat(user()).containsEntry("role", "ADMIN").containsEntry("password_hash", "a hash");
    assertThat(count("identity.users WHERE role = 'ADMIN'")).as("and of nobody else").isOne();
    assertThat(count("identity.user_sessions WHERE user_id = '" + priya + "'")).isZero();
    assertThat(
            database.queryForList(
                "SELECT actor, action, changes::text FROM audit.audit_log WHERE subject = ?",
                priya))
        .singleElement()
        .isEqualTo(
            Map.of(
                "actor", "OPERATOR",
                "action", "USER_MADE_ADMIN",
                "changes",
                "[{\"after\": \"ADMIN\", \"field\": \"USER_ROLE\", \"before\": \"CUSTOMER\"}]"));
    // One line that says it, and nothing about who it was, because a container's output is kept.
    assertThat(output.getOut().substring(before).strip().lines())
        .singleElement()
        .asString()
        .contains("\"Done. They are signed out everywhere, and an admin when they sign in again.\"")
        .doesNotContain("@example.com");
  }

  @Test
  void leavesVisitorsAndJobsToTheShopThatIsOpen() throws IOException {
    try (var openShop = new ServerSocket(0)) {
      makeAdmin(
          PRIYA,
          "--server.port=" + openShop.getLocalPort(),
          "--polluxkart.jobs.scheduled=true");
    }

    assertThat(user()).containsEntry("role", "ADMIN");
    assertThat(count("platform.shedlock")).as("jobs that ran").isZero();
  }

  @Test
  void theSecondTimeChangesNothing(CapturedOutput output) {
    makeAdmin(PRIYA);
    database.update(
        "INSERT INTO identity.user_sessions (user_id, token_hash, created_at, last_used_at)"
            + " VALUES (?::uuid, 'signed in again', now(), now())",
        priya);

    makeAdmin(PRIYA);

    assertThat(output).contains("Nothing has changed, because they are an admin already.");
    assertThat(count("identity.user_sessions WHERE user_id = '" + priya + "'")).isOne();
    assertThat(count("audit.audit_log WHERE subject = '" + priya + "'")).isOne();
  }

  /** Otherwise a typing mistake could make an admin of a stranger. */
  @Test
  void neverCreatesAnAccount() {
    assertThatThrownBy(() -> makeAdmin("pria.sharma@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageStartingWith("No account has this address.");

    assertThat(count("identity.users")).isOne();
    assertThat(user()).containsEntry("role", "CUSTOMER");
  }

  @Test
  void leavesADisabledAccountAlone() {
    database.update("UPDATE identity.users SET status = 'DISABLED'");

    assertThatThrownBy(() -> makeAdmin(PRIYA))
        .hasMessageStartingWith("No account has this address.");

    assertThat(user()).containsEntry("role", "CUSTOMER");
  }

  @Test
  void anAdminWhoLostTheirPhoneCanSetUpAnotherOne(CapturedOutput output) {
    database.update("UPDATE identity.users SET role = 'ADMIN'");
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, last_step, created_at)"
            + " VALUES (?::uuid, 'encrypted', 1, now())",
        priya);

    run("forget-authenticator", PRIYA);
    run("forget-authenticator", PRIYA);

    assertThat(output).containsOnlyOnce("Done. They are signed out everywhere.");
    assertThat(output).containsOnlyOnce("Nothing has changed, because they have no app.");
    assertThat(count("identity.authenticators")).isZero();
    assertThat(count("identity.user_sessions")).isZero();
    assertThat(user()).containsEntry("role", "ADMIN");
    assertThat(
            database.queryForList(
                "SELECT actor || ' ' || action FROM audit.audit_log WHERE subject = ?",
                String.class,
                priya))
        .containsExactly("OPERATOR USER_AUTHENTICATOR_REMOVED");
  }

  @Test
  void anAdminWhoLeavesIsAShopperAgain(CapturedOutput output) {
    database.update("UPDATE identity.users SET role = 'ADMIN'");
    database.update(
        "INSERT INTO identity.authenticators (user_id, app_key, last_step, created_at)"
            + " VALUES (?::uuid, 'encrypted', 1, now())",
        priya);
    database.update(
        "INSERT INTO identity.users (email, role, created_at) VALUES ('rahul@example.com', 'ADMIN', now())");

    run("remove-admin", "Priya.Sharma@example.com");
    run("remove-admin", PRIYA);

    assertThat(output)
        .containsOnlyOnce("Done. They are signed out everywhere, and a shopper when they sign in again.");
    assertThat(output).containsOnlyOnce("Nothing has changed, because they are no admin.");
    assertThat(user()).containsEntry("role", "CUSTOMER").containsEntry("password_hash", "a hash");
    assertThat(count("identity.users WHERE role = 'ADMIN'")).as("the other admin stays").isOne();
    assertThat(count("identity.user_sessions")).isZero();
    assertThat(count("identity.authenticators")).isZero();
    assertThat(
            database.queryForList(
                "SELECT actor, action, changes::text FROM audit.audit_log WHERE subject = ?",
                priya))
        .singleElement()
        .isEqualTo(
            Map.of(
                "actor", "OPERATOR",
                "action", "USER_ADMIN_REMOVED",
                "changes",
                "[{\"after\": \"CUSTOMER\", \"field\": \"USER_ROLE\", \"before\": \"ADMIN\"}]"));
  }

  /** Taking a right away is always safe, also from an account that an admin closed. */
  @Test
  void aDisabledAdminLosesTheRightToo() {
    database.update("UPDATE identity.users SET role = 'ADMIN', status = 'DISABLED'");

    run("remove-admin", PRIYA);

    assertThat(user()).containsEntry("role", "CUSTOMER").containsEntry("status", "DISABLED");
    assertThatThrownBy(() -> run("remove-admin", "pria.sharma@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("No account has this address.");
  }

  @Test
  void anAddressThatBouncedGetsEmailsAgain(CapturedOutput output) {
    database.update(
        "INSERT INTO notification.email_suppressions (email, reason, created_at)"
            + " VALUES (?, 'BOUNCE', now()), ('rahul@example.com', 'BOUNCE', now())",
        PRIYA);

    run("allow-email", "Priya.Sharma@example.com");
    run("allow-email", PRIYA);

    assertThat(output).containsOnlyOnce("Done. The shop sends emails to this address again.");
    assertThat(output)
        .containsOnlyOnce("Nothing has changed, because this address is not on the list.");
    assertThat(
            database.queryForList(
                "SELECT email::text FROM notification.email_suppressions", String.class))
        .containsExactly("rahul@example.com");
  }

  @ParameterizedTest
  @ValueSource(strings = {"make-admin", "make-admin " + PRIYA + " rahul@example.com", "make-admn " + PRIYA})
  void refusesWhatItDoesNotUnderstandAndRepeatsNoAddress(String command) {
    assertThatThrownBy(() -> PolluxKartApplication.main(command.split(" ")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageStartingWith("unknown command make-ad")
        .hasMessageNotContaining("@");
  }

  /**
   * The first version had a web address for this, and its key stood in the code. The page for accounts
   * (#164) changes no admin either, so that one stolen session cannot shut the other admins out.
   */
  @ParameterizedTest
  @ValueSource(strings = {"makeAdmin", "removeAdmin", "makeShopper"})
  void nothingElseChangesWhoIsAnAdmin(String change) {
    var callers =
        new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("com.polluxkart").stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(method -> method.getName().equals(change))
                .flatMap(method -> method.getAccessesToSelf().stream())
                .map(access -> access.getOriginOwner().getSimpleName())
                .toList();

    assertThat(callers).isNotEmpty().isSubsetOf("AdminCommand", "Admins");
  }

  private static void makeAdmin(String email, String... settings) {
    run("make-admin", email, settings);
  }

  private static void run(String command, String email, String... settings) {
    Stream<String> typed = Stream.of(command, email, "--polluxkart.database.url=" + url);
    PolluxKartApplication.main(
        Stream.concat(typed, Arrays.stream(settings)).toArray(String[]::new));
  }

  private Map<String, Object> user() {
    return database.queryForMap("SELECT * FROM identity.users WHERE id = ?::uuid", priya);
  }

  private static int count(String from) {
    return database.queryForObject("SELECT count(*) FROM " + from, Integer.class);
  }
}
