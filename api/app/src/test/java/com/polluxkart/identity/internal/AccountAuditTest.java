package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.GoogleStandIn;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What the audit log says about accounts. Nothing can be deleted there, so a test reads what is new. */
class AccountAuditTest extends IdentityIntegrationTest {

  private static final String RAHUL = "rahul.made.up.for.a.test@gmail.com";

  /** What other tests left behind. Their clocks may be ahead of ours, so a time could not tell. */
  private Set<UUID> before;

  record Entry(String actor, UUID actorId, String action, String subject, String requestId) {}

  @BeforeEach
  void remember() {
    before = Set.copyOf(log().keySet());
  }

  @ParameterizedTest
  @ValueSource(strings = {"CUSTOMER", "ADMIN"})
  void aChangedPassword(String role) {
    UUID priya = addAccount(PRIYA);
    Browser browser = signedIn(PRIYA);
    database.update("UPDATE identity.users SET role = ?", role);
    database.update("UPDATE identity.user_sessions SET code_entered = true");

    change(browser, OTHER_PASSWORD, "never the right one");
    assertThat(entries()).isEmpty();

    change(browser, PASSWORD, OTHER_PASSWORD);
    assertThat(entries())
        .containsExactly(
            new Entry(
                role, priya, "USER_PASSWORD_CHANGED", priya.toString(), browser.idOfLastAnswer()));
  }

  @Test
  void aPasswordThatWasChosenWithALink() {
    UUID priya = addAccount(PRIYA);
    Browser browser = browser();
    browser.post("/api/v1/auth/password-reset/request", Map.of("email", PRIYA));
    awaitListeners();
    String secret = INBOX.getFirst().secret();

    browser.post(
        "/api/v1/auth/password-reset/confirm", Map.of("token", secret, "password", OTHER_PASSWORD));

    assertThat(entries())
        .containsExactly(byAStranger("USER_PASSWORD_RESET", priya.toString(), browser));
  }

  @Test
  void devicesThatWereSignedOut() {
    UUID priya = addAccount(PRIYA);
    Browser laptop = signedIn(PRIYA);
    laptop.post("/api/v1/auth/logout-others", Map.of());
    laptop.delete("/api/v1/me/sessions/" + UUID.randomUUID());
    assertThat(entries()).isEmpty();

    signedIn(PRIYA);
    signedIn(PRIYA);

    UUID phone =
        database.queryForObject(
            "SELECT id FROM identity.user_sessions ORDER BY id DESC LIMIT 1", UUID.class);
    assertThat(laptop.delete("/api/v1/me/sessions/" + phone).status()).isEqualTo(204);
    laptop.post("/api/v1/auth/logout-others", Map.of());

    assertThat(entries())
        .hasSize(2)
        .allSatisfy(
            entry -> {
              assertThat(entry.action()).isEqualTo("USER_DEVICES_SIGNED_OUT");
              assertThat(entry.actorId()).isEqualTo(priya);
            });
  }

  @Test
  void anAccountThatGoogleOpensFromNowOn() {
    UUID rahul = addAccount(RAHUL);

    withGoogle("1076915035000615071511308", RAHUL);
    withGoogle("1076915035000615071511308", RAHUL);
    withGoogle("2176915035000615071511308", "new.here.for.a.test@gmail.com");

    assertThat(entries())
        .singleElement()
        .satisfies(
            entry -> {
              assertThat(entry.action()).isEqualTo("USER_LINKED_TO_GOOGLE");
              assertThat(entry.actor()).isEqualTo("CUSTOMER");
              assertThat(entry.subject()).isEqualTo(rahul.toString());
            });
  }

  /** The time of the answer must not tell whether there is an account, so both leave an entry. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void tooManyWrongPasswordsOnceAnHour(boolean hasAccount) {
    String priya = hasAccount ? addAccount(PRIYA).toString() : null;
    Browser browser = browser();

    for (int i = 0; i < 10; i++) {
      signIn(browser, PRIYA, OTHER_PASSWORD);
    }
    assertThat(entries()).isEmpty();
    signIn(browser, PRIYA, OTHER_PASSWORD);
    var first = byAStranger("USER_SIGN_IN_BLOCKED", priya, browser);
    for (int i = 0; i < 4; i++) {
      assertThat(signIn(browser, PRIYA.toUpperCase(), OTHER_PASSWORD).code())
          .isEqualTo("rate_limited");
    }
    assertThat(entries()).containsExactly(first);

    CLOCK.advance(Duration.ofHours(1));
    for (int i = 0; i < 11; i++) {
      signIn(browser, PRIYA, OTHER_PASSWORD);
    }
    assertThat(entries())
        .containsExactly(first, byAStranger("USER_SIGN_IN_BLOCKED", priya, browser));
  }

  @Test
  void eachAddressHasAnEntryOfItsOwn() {
    String priya = addAccount(PRIYA).toString();
    String rahul = addAccount(RAHUL).toString();

    for (int i = 0; i < 11; i++) {
      signIn(browser(), PRIYA, OTHER_PASSWORD);
      signIn(browser(), RAHUL, OTHER_PASSWORD);
    }

    assertThat(entries()).extracting(Entry::subject).containsExactlyInAnyOrder(priya, rahul);
  }

  private static Entry byAStranger(String action, String subject, Browser lastRequestOf) {
    return new Entry("STRANGER", null, action, subject, lastRequestOf.idOfLastAnswer());
  }

  private static void change(Browser browser, String from, String to) {
    browser.post("/api/v1/me/password", Map.of("currentPassword", from, "password", to));
  }

  private void withGoogle(String subject, String email) {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");
    var back =
        GoogleStandIn.signIn(
            browser.pageOfLastAnswer(), subject, Map.of("email", email, "email_verified", true));
    browser.get(back.getRawPath() + "?" + back.getRawQuery());
    assertThat(isSignedIn(browser)).isTrue();
  }

  /** What was added since the test began, the oldest first. */
  private List<Entry> entries() {
    Map<UUID, Entry> added = log();
    added.keySet().removeAll(before);
    return List.copyOf(added.values());
  }

  private Map<UUID, Entry> log() {
    awaitListeners();
    var log = new LinkedHashMap<UUID, Entry>();
    database.query(
        "SELECT id, actor, actor_id, action, subject, request_id FROM audit.audit_log ORDER BY happened_at, id",
        row -> {
          log.put(
              row.getObject("id", UUID.class),
              new Entry(
                  row.getString("actor"),
                  row.getObject("actor_id", UUID.class),
                  row.getString("action"),
                  row.getString("subject"),
                  row.getString("request_id")));
        });
    return log;
  }
}
