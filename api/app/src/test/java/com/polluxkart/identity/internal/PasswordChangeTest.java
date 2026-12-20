package com.polluxkart.identity.internal;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.notification.api.PasswordChangedEmail;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;

/** How somebody who is signed in changes their password. */
class PasswordChangeTest extends IdentityIntegrationTest {

  private static final String RAHUL = "rahul@example.com";
  private static final Answer DONE = new Answer(204, null, "", null);

  @BeforeEach
  void haveAccounts() {
    addAccount(PRIYA);
    addAccount(RAHUL);
  }

  @Test
  void theNewPasswordWorksAndAllOtherDevicesAreSignedOut(CapturedOutput output) {
    Browser phone = signedIn(PRIYA);
    Browser laptop = signedIn(PRIYA);
    Browser rahul = signedIn(RAHUL);
    Browser copyOfTheOldCookie = browser().with(laptop.session());

    assertThat(change(laptop, PASSWORD, OTHER_PASSWORD)).isEqualTo(DONE);

    assertThat(isSignedIn(laptop)).isTrue();
    assertThat(isSignedIn(copyOfTheOldCookie)).as("this device has a new session").isFalse();
    assertThat(isSignedIn(phone)).isFalse();
    assertThat(isSignedIn(rahul)).isTrue();
    assertThat(signIn(browser(), PRIYA, PASSWORD).code()).isEqualTo("invalid_credentials");
    assertThat(signIn(browser(), PRIYA, OTHER_PASSWORD)).isEqualTo(DONE);
    assertThat(signIn(browser(), RAHUL, PASSWORD)).isEqualTo(DONE);
    assertThat(Logs.withEvent(output, "password_changed")).hasSize(1);
  }

  @Test
  void theOwnerGetsAnEmailAboutIt() {
    change(signedIn(PRIYA), PASSWORD, OTHER_PASSWORD);

    awaitListeners();
    assertThat(INBOX)
        .extracting(Sent::to, Sent::email)
        .containsExactly(tuple(PRIYA, new PasswordChangedEmail(CLOCK.instant())));
  }

  /** Otherwise an old email could still undo the change. */
  @Test
  void aLinkThatWasAskedForBeforeEnds() {
    browser().post("/api/v1/auth/password-reset/request", Map.of("email", PRIYA));
    awaitListeners();
    String secret = INBOX.getFirst().secret();

    change(signedIn(PRIYA), PASSWORD, OTHER_PASSWORD);

    var answer =
        browser()
            .post(
                "/api/v1/auth/password-reset/confirm",
                Map.of("token", secret, "password", "yet another one"));
    assertThat(answer.code()).isEqualTo("link_expired");
  }

  @ParameterizedTest
  @CsvSource({
    "a stranger was here, yet another one,          wrong_current_password",
    "monsoon over Pune,   seven77,                  validation_failed",
    "'',                  yet another one,          validation_failed",
    "monsoon over Pune,   Password123,              password_too_common",
    "monsoon over Pune,   priya.sharma@example.com, password_too_common"
  })
  void aChangeThatIsRefusedLeavesEverythingAsItIs(String current, String password, String code) {
    Browser phone = signedIn(PRIYA);
    Browser laptop = signedIn(PRIYA);

    assertThat(change(laptop, current, password))
        .extracting(Answer::status, Answer::code)
        .containsExactly(400, code);

    assertThat(isSignedIn(phone)).isTrue();
    assertThat(isSignedIn(laptop)).isTrue();
    assertThat(signIn(browser(), PRIYA, PASSWORD)).isEqualTo(DONE);
    awaitListeners();
    assertThat(INBOX).isEmpty();
  }

  @Test
  void aStrangerCannotChangeAnything() {
    assertThat(change(browser(), PASSWORD, OTHER_PASSWORD).status()).isEqualTo(401);
  }

  /** Somebody at a computer that another person left open. */
  @Test
  void theCurrentPasswordCannotBeGuessed() {
    Browser browser = signedIn(PRIYA);
    for (int i = 0; i < 10; i++) {
      assertThat(change(browser, "wrong number " + i, OTHER_PASSWORD).code())
          .isEqualTo("wrong_current_password");
    }

    assertThat(change(signedIn(PRIYA), PASSWORD, OTHER_PASSWORD).code()).isEqualTo("rate_limited");
    assertThat(change(signedIn(RAHUL), PASSWORD, OTHER_PASSWORD)).isEqualTo(DONE);
    CLOCK.advance(Duration.ofMinutes(15));
    assertThat(change(browser, PASSWORD, OTHER_PASSWORD)).isEqualTo(DONE);
  }

  /** The second one must not win with a password that is the old one by now. */
  @Test
  void ofTwoChangesAtTheSameMomentOnlyOneIsTaken() throws Exception {
    for (int round = 0; round < 10; round++) {
      startWithNobody();
      haveAccounts();
      Browser phone = signedIn(PRIYA);
      Browser laptop = signedIn(PRIYA);

      List<Answer> answers =
          atOnce(
              () -> change(phone, PASSWORD, "the first of two"),
              () -> change(laptop, PASSWORD, "the second of two"));

      assertThat(answers).filteredOn(DONE::equals).hasSize(1);
      boolean first = answers.getFirst().equals(DONE);
      assertThat(isSignedIn(first ? phone : laptop)).isTrue();
      assertThat(isSignedIn(first ? laptop : phone)).isFalse();
      assertThat(signIn(browser(), PRIYA, first ? "the first of two" : "the second of two"))
          .isEqualTo(DONE);
    }
  }

  private static Answer change(Browser browser, String current, String password) {
    return browser.post(
        "/api/v1/me/password", Map.of("currentPassword", current, "password", password));
  }
}
