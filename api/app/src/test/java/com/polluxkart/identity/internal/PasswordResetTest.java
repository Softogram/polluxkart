package com.polluxkart.identity.internal;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.identity.api.PasswordChanged;
import com.polluxkart.notification.api.PasswordChangedEmail;
import com.polluxkart.notification.api.ResetPasswordEmail;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** How somebody who forgot their password gets a new one, and what a stranger cannot do with that. */
class PasswordResetTest extends IdentityIntegrationTest {

  private static final String RAHUL = "rahul@example.com";
  private static final Answer DONE = new Answer(204, null, "", null);

  @Autowired private LinkCleanup cleanup;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private PlatformTransactionManager transactions;

  private UUID priya;

  @BeforeEach
  void haveAccounts() {
    priya = addAccount(PRIYA);
    addAccount(RAHUL);
    database.update("DELETE FROM platform.event_publication WHERE listener_id LIKE 'identity.%'");
  }

  @Test
  void theLinkGivesANewPasswordAndSignsEverybodyOut(CapturedOutput output) {
    List<Browser> before = List.of(signedIn(PRIYA), signedIn(PRIYA));
    Browser rahul = signedIn(RAHUL);
    var browser = browser();

    assertThat(ask(PRIYA)).isEqualTo(DONE);
    String secret = onlySecret();
    assertThat(choose(browser, secret, OTHER_PASSWORD)).isEqualTo(DONE);

    assertThat(before).noneMatch(IdentityIntegrationTest::isSignedIn);
    assertThat(isSignedIn(browser)).as("an admin has a second step to do").isFalse();
    assertThat(signIn(browser, PRIYA, PASSWORD).code()).isEqualTo("invalid_credentials");
    assertThat(signIn(browser, PRIYA, OTHER_PASSWORD)).isEqualTo(DONE);
    assertThat(isSignedIn(rahul)).isTrue();
    assertThat(signIn(browser(), RAHUL, PASSWORD)).isEqualTo(DONE);
    assertThat(Logs.withEvent(output, "password_reset"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("userId").asString()).isEqualTo(priya.toString()));
  }

  /** In case it was not they who did it. */
  @Test
  void theOwnerHearsThatThePasswordWasChanged() {
    ask(PRIYA);
    choose(onlySecret(), OTHER_PASSWORD);
    awaitListeners();

    assertThat(INBOX)
        .extracting(Sent::to, Sent::email)
        .contains(tuple(PRIYA, new PasswordChangedEmail(CLOCK.instant())))
        .hasSize(2);
  }

  @Test
  void anUnknownAddressGetsTheSameAnswerAndNoEmail(CapturedOutput output) {
    Answer known;
    Answer unknown;
    int eventsOfTheFirst;
    // Nobody may wait for the email, because the time would tell that there is one.
    POST_OFFICE.lock();
    try {
      known = ask(PRIYA);
      eventsOfTheFirst = events();
      unknown = ask("nobody@example.com");
    } finally {
      POST_OFFICE.unlock();
    }

    assertThat(known).isEqualTo(DONE).isEqualTo(unknown);
    assertThat(eventsOfTheFirst).as("both write the same to the database").isEqualTo(1);
    assertThat(events()).isEqualTo(2);
    awaitListeners();
    assertThat(INBOX).extracting(Sent::to).containsExactly(PRIYA);
    assertThat(Logs.withEvent(output, "password_reset_of_an_unknown_address")).hasSize(1);
  }

  /** Their events are equal, and must not be taken for one. */
  @Test
  void twoWhoAskAtTheSameMomentBothGetTheirEmail() throws Exception {
    for (int round = 0; round < 10; round++) {
      CLOCK.advance(Duration.ofHours(1));
      atOnce(() -> ask("nobody@example.com"), () -> ask("no-one@example.com"));
      atOnce(() -> ask(PRIYA), () -> ask(PRIYA));
    }

    awaitListeners();
    assertThat(INBOX).hasSize(20);
  }

  @Test
  void aDisabledAccountGetsNoEmail() {
    database.update("UPDATE identity.users SET status = 'DISABLED' WHERE id = ?", priya);

    assertThat(ask(PRIYA)).isEqualTo(DONE);

    awaitListeners();
    assertThat(INBOX).isEmpty();
  }

  @Test
  void capitalsMakeNoDifference() {
    ask("Priya.Sharma@Example.com");

    awaitListeners();
    assertThat(INBOX).extracting(Sent::to).containsExactly(PRIYA);
  }

  @Test
  void theDatabaseHoldsNeitherTheLinkNorTheAddress() {
    ask(PRIYA);
    String secret = onlySecret();

    assertThat(
            database.queryForObject("SELECT token_hash FROM identity.password_resets", byte[].class))
        .hasSize(32);
    for (String table :
        List.of(
            "identity.password_resets",
            "notification.email_outbox",
            "platform.event_publication")) {
      assertThat(database.queryForList("SELECT t::text FROM " + table + " t", String.class))
          .isNotEmpty()
          .noneMatch(row -> row.contains(secret) || row.contains(PRIYA));
    }
  }

  @Test
  void aLinkWorksOnceAndEndsTheOthers() {
    ask(PRIYA);
    ask(PRIYA);
    awaitListeners();
    String first = INBOX.get(0).secret();
    String second = INBOX.get(1).secret();

    assertThat(choose(first, OTHER_PASSWORD)).isEqualTo(DONE);

    assertThat(choose(first, "yet another one").code()).isEqualTo("link_expired");
    assertThat(choose(second, "yet another one").code()).isEqualTo("link_expired");
    assertThat(signIn(browser(), PRIYA, OTHER_PASSWORD)).isEqualTo(DONE);
  }

  @Test
  void aLinkWorksForHalfAnHour() {
    ask(PRIYA);
    String secret = onlySecret();
    CLOCK.advance(Duration.ofMinutes(30));
    assertThat(choose(secret, OTHER_PASSWORD))
        .extracting(Answer::status, Answer::code)
        .containsExactly(409, "link_expired");
    assertThat(signIn(browser(), PRIYA, PASSWORD)).as("nothing changed").isEqualTo(DONE);

    INBOX.clear();
    ask(PRIYA);
    secret = onlySecret();
    CLOCK.advance(Duration.ofMinutes(30).minusSeconds(1));
    assertThat(choose(secret, OTHER_PASSWORD)).isEqualTo(DONE);
  }

  @Test
  void aChangedLinkIsRefused() {
    Browser before = signedIn(PRIYA);
    ask(PRIYA);
    String secret = onlySecret();
    String changed = (secret.startsWith("A") ? "B" : "A") + secret.substring(1);

    assertThat(choose(changed, OTHER_PASSWORD).code()).isEqualTo("link_expired");

    assertThat(isSignedIn(before)).isTrue();
    assertThat(signIn(browser(), PRIYA, PASSWORD)).isEqualTo(DONE);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void ofTwoAtTheSameMomentOnlyOneIsTaken(boolean sameLink) throws Exception {
    for (int round = 0; round < 10; round++) {
      INBOX.clear();
      CLOCK.advance(Duration.ofHours(1));
      ask(PRIYA);
      ask(PRIYA);
      awaitListeners();
      String one = INBOX.get(0).secret();
      String other = sameLink ? one : INBOX.get(1).secret();

      List<Answer> answers =
          atOnce(() -> choose(one, "the first of two"), () -> choose(other, "the second of two"));

      assertThat(answers)
          .extracting(Answer::status, Answer::code)
          .containsExactlyInAnyOrder(tuple(204, null), tuple(409, "link_expired"));
      String taken = answers.getFirst().equals(DONE) ? "the first of two" : "the second of two";
      assertThat(signIn(browser(), PRIYA, taken)).isEqualTo(DONE);
    }
  }

  @ParameterizedTest
  @CsvSource({
    "seven77,                  validation_failed",
    "'          ',             validation_failed",
    "Password123,              password_too_common",
    "PRIYA.SHARMA@example.com, password_too_common"
  })
  void aPasswordThatIsRefusedLeavesTheLinkAsItIs(String password, String code) {
    ask(PRIYA);
    String secret = onlySecret();

    assertThat(choose(secret, password))
        .extracting(Answer::status, Answer::code)
        .containsExactly(400, code);

    assertThat(choose(secret, OTHER_PASSWORD)).isEqualTo(DONE);
  }

  @Test
  void whatIsNoAddressIsRefused() {
    assertThat(ask("priya.sharma@example").body())
        .contains("{\"field\":\"email\",\"code\":\"invalid_format\"}");
  }

  /** Also when nobody has the address, or the limit would tell. */
  @ParameterizedTest
  @ValueSource(strings = {PRIYA, "nobody@example.com"})
  void oneAddressCanAskThreeTimesAnHour(String email) {
    for (String spelling : List.of(email, email.toUpperCase(Locale.ROOT), email)) {
      assertThat(ask(spelling)).isEqualTo(DONE);
    }

    Answer refused = ask(email);

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isEqualTo("1200");
    assertThat(ask(RAHUL)).isEqualTo(DONE);
  }

  @Test
  void oneConnectionCanAskTwentyTimesAnHour() {
    Browser browser = browserFrom("203.0.113.9");
    for (int i = 0; i < 20; i++) {
      assertThat(ask(browser, "shopper" + i + "@example.com")).isEqualTo(DONE);
    }

    assertThat(ask(browser, PRIYA).code()).isEqualTo("rate_limited");
    assertThat(ask(browserFrom("203.0.113.10"), PRIYA)).as("somebody else").isEqualTo(DONE);
  }

  @Test
  void oneConnectionCanTryAHundredLinks() {
    Browser browser = browserFrom("203.0.113.9");
    for (int i = 0; i < 100; i++) {
      assertThat(choose(browser, "made-up-" + i, PASSWORD).code()).isEqualTo("link_expired");
    }

    assertThat(choose(browser, "made-up", PASSWORD).code()).isEqualTo("rate_limited");
  }

  /** As after a server that died between writing the email and noting that it did. */
  @Test
  void theSameNewsTwiceIsOneEmail() {
    var news = new PasswordChanged(new UserId(priya), CLOCK.instant());
    for (int i = 0; i < 2; i++) {
      new TransactionTemplate(transactions).executeWithoutResult(open -> events.publishEvent(news));
      awaitListeners();
    }

    assertThat(INBOX).as("asked for").hasSize(2);
    assertThat(database.queryForList("SELECT id FROM notification.email_outbox")).hasSize(1);
  }

  @Test
  void linksThatNobodyUsedAreDeleted() {
    ask(PRIYA);
    awaitListeners();
    CLOCK.advance(Duration.ofMinutes(29));
    ask(RAHUL);
    awaitListeners();
    CLOCK.advance(Duration.ofMinutes(1));

    assertThat(cleanup.run()).isEqualTo(1);

    assertThat(choose(INBOX.get(1).secret(), OTHER_PASSWORD)).isEqualTo(DONE);
  }

  private Answer ask(String email) {
    return ask(browser(), email);
  }

  private static Answer ask(Browser browser, String email) {
    return browser.post("/api/v1/auth/password-reset/request", Map.of("email", email));
  }

  private Answer choose(String secret, String password) {
    return choose(browser(), secret, password);
  }

  private static Answer choose(Browser browser, String secret, String password) {
    return browser.post(
        "/api/v1/auth/password-reset/confirm", Map.of("token", secret, "password", password));
  }

  private String onlySecret() {
    awaitListeners();
    assertThat(INBOX).singleElement().extracting(Sent::email).isInstanceOf(ResetPasswordEmail.class);
    return INBOX.getFirst().secret();
  }

  private int events() {
    return database.queryForObject(
        "SELECT count(*) FROM platform.event_publication WHERE listener_id LIKE 'identity.%'",
        Integer.class);
  }
}
