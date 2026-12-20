package com.polluxkart.identity.internal;

import static com.polluxkart.Browser.atOnce;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.GoogleStandIn;
import com.polluxkart.Logs;
import com.polluxkart.identity.internal.google.Google;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** How somebody signs in with Google, at a stand-in that checks what Google checks. */
@ExtendWith(OutputCaptureExtension.class)
class GoogleSignInTest extends IdentityIntegrationTest {

  /** Google handles the emails of this one, and not those of {@link #PRIYA}. */
  private static final String RAHUL = "rahul.made.up.for.a.test@gmail.com";

  private static final String RAHUL_AT_GOOGLE = "10769150350006150715113082367";
  private static final String PRIYA_AT_GOOGLE = "21769150350006150715113082367";
  private static final String FAILED = "/login?next=%2F&problem=google_failed";

  @AfterEach
  void nothingOfGoogleIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, RAHUL, RAHUL_AT_GOOGLE, PRIYA_AT_GOOGLE, "code=", "nonce=");
  }

  @Test
  void theFirstTimeTheyGetAnAccountAndAfterThatTheyFindItAgain() {
    Browser phone = browser();

    assertThat(withGoogle(phone, RAHUL_AT_GOOGLE, RAHUL)).isEqualTo("/");

    assertThat(me(phone)).contains(RAHUL, "\"hasPassword\":false");
    assertThat(EVENTS).hasSize(1);
    Browser laptop = browser();
    assertThat(withGoogle(laptop, RAHUL_AT_GOOGLE, RAHUL)).isEqualTo("/");
    assertThat(isSignedIn(laptop)).isTrue();
    assertThat(isSignedIn(phone)).isTrue();
    assertThat(accounts()).isEqualTo(1);
    assertThat(EVENTS).hasSize(1);
  }

  /** Google may give them another address, and somebody else the old one. */
  @Test
  void theirNumberAtGoogleCountsAndNotTheAddress() {
    addAccount(PRIYA);
    withGoogle(browser(), RAHUL_AT_GOOGLE, RAHUL);

    Browser withNewAddress = browser();
    withGoogle(withNewAddress, RAHUL_AT_GOOGLE, PRIYA);

    assertThat(me(withNewAddress)).contains(RAHUL);
    assertThat(accounts()).isEqualTo(2);
  }

  @Test
  void anAccountWithAPasswordIsFoundAndKeepsItsPassword() {
    addAccount(RAHUL.toUpperCase());

    Browser browser = browser();
    assertThat(withGoogle(browser, RAHUL_AT_GOOGLE, RAHUL)).isEqualTo("/");

    assertThat(me(browser)).containsIgnoringCase(RAHUL).contains("\"hasPassword\":true");
    assertThat(accounts()).isEqualTo(1);
    assertThat(signIn(browser(), RAHUL, PASSWORD).status()).isEqualTo(204);
  }

  /** They may have confirmed it at Google years ago, when it was still theirs. */
  @ParameterizedTest
  @ValueSource(strings = {PRIYA, "priya@notgmail.com", "priya@gmail.com.example"})
  void anAccountWithAnAddressThatGoogleDoesNotRunStaysClosed(String email) {
    addAccount(email);
    Browser browser = browser();

    assertThat(withGoogle(browser, PRIYA_AT_GOOGLE, email))
        .isEqualTo("/login?next=%2F&problem=google_not_linked");
    assertThat(isSignedIn(browser)).isFalse();

    Map<String, ?> atAnOrganisation =
        Map.of("email", email, "email_verified", true, "hd", "example.com");
    assertThat(withGoogle(browser, PRIYA_AT_GOOGLE, atAnOrganisation, "")).isEqualTo("/");
    assertThat(isSignedIn(browser)).isTrue();
  }

  /** A stranger was here first, with an address that was theirs at some time. */
  @Test
  void whoeverReadsTheEmailsOfTheAddressGetsTheAccountBack() {
    Browser stranger = browser();
    withGoogle(stranger, PRIYA_AT_GOOGLE, PRIYA);

    browser().post("/api/v1/auth/password-reset/request", Map.of("email", PRIYA));
    awaitListeners();
    String secret = INBOX.getFirst().secret();
    browser()
        .post(
            "/api/v1/auth/password-reset/confirm", Map.of("token", secret, "password", PASSWORD));

    assertThat(isSignedIn(stranger)).isFalse();
    assertThat(withGoogle(stranger, PRIYA_AT_GOOGLE, PRIYA)).contains("google_not_linked");
    assertThat(signIn(browser(), PRIYA, PASSWORD).status()).isEqualTo(204);
  }

  @Test
  void anotherPersonWithTheSameAddressAtGoogleTakesThePlaceOfTheFirst() {
    withGoogle(browser(), RAHUL_AT_GOOGLE, RAHUL);

    assertThat(withGoogle(browser(), PRIYA_AT_GOOGLE, RAHUL)).isEqualTo("/");

    assertThat(accounts()).isEqualTo(1);
    assertThat(
            database.queryForObject("SELECT google_subject FROM identity.users", String.class))
        .isEqualTo(PRIYA_AT_GOOGLE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"false", "no word about it", "not an address"})
  void anAddressThatGoogleHasNotConfirmedIsWorthNothing(String what) {
    Map<String, ?> claims =
        switch (what) {
          case "false" -> Map.of("email", RAHUL, "email_verified", false);
          case "not an address" -> Map.of("email", "rahul", "email_verified", true);
          default -> Map.of("email", RAHUL);
        };

    assertThat(withGoogle(browser(), RAHUL_AT_GOOGLE, claims, ""))
        .isEqualTo("/login?next=%2F&problem=google_email_unconfirmed");
    assertThat(accounts()).isZero();
  }

  /** The browser brings something else back than what it left with. */
  @ParameterizedTest
  @CsvSource({"state", "nonce", "code_challenge"})
  void everySecretIsCompared(String changed) {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");
    String page = browser.pageOfLastAnswer();
    assertThat(page).contains("&" + changed + "=");
    // The secrets are random, so the new letter must not be the one that is there by chance.
    String other =
        Pattern.compile("(?<=&" + changed + "=).")
            .matcher(page)
            .replaceFirst(letter -> letter.group().equals("a") ? "b" : "a");

    comeBack(browser, GoogleStandIn.signIn(other, RAHUL_AT_GOOGLE, confirmed(RAHUL)));

    assertThat(browser.pageOfLastAnswer()).isEqualTo(FAILED);
    assertThat(accounts()).isZero();
  }

  /** Otherwise a stranger could sign somebody in to the stranger's own account. */
  @Test
  void aBrowserThatDidNotLeaveCannotComeBack() {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");
    URI back = GoogleStandIn.signIn(browser.pageOfLastAnswer(), RAHUL_AT_GOOGLE, confirmed(RAHUL));

    Browser other = browser();
    comeBack(other, back);
    assertThat(other.pageOfLastAnswer()).isEqualTo("/login?problem=google_failed");
    other.get("/api/v1/auth/google/start");
    comeBack(other, back);
    assertThat(other.pageOfLastAnswer()).isEqualTo(FAILED);
    assertThat(accounts()).isZero();

    comeBack(browser, back);
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void aCodeWorksOnce() {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");
    Browser copy = browser().withCookiesOf(browser);
    URI back = GoogleStandIn.signIn(browser.pageOfLastAnswer(), RAHUL_AT_GOOGLE, confirmed(RAHUL));

    comeBack(browser, back);
    comeBack(copy, back);

    assertThat(isSignedIn(browser)).isTrue();
    assertThat(copy.pageOfLastAnswer()).isEqualTo(FAILED);
    assertThat(isSignedIn(copy)).isFalse();
  }

  @Test
  void theCookieOfTheVisitIsClosedToScriptsAndGoneAfterwards() {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start?next=/account");
    assertThat(browser.cookiesOfLastAnswer())
        .singleElement()
        .asString()
        .startsWith("__Host-pk_google=")
        .contains("; Path=/", "; Max-Age=600", "; Secure", "; HttpOnly", "; SameSite=Lax");

    comeBack(
        browser,
        GoogleStandIn.signIn(browser.pageOfLastAnswer(), RAHUL_AT_GOOGLE, confirmed(RAHUL)));
    assertThat(browser.cookiesOfLastAnswer())
        .anySatisfy(cookie -> assertThat(cookie).startsWith("__Host-pk_google=; Path=/; Max-Age=0"));
  }

  @Test
  void weAskGoogleForTheAddressOnlyAndLetThemChooseTheAccount() {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start");

    assertThat(valuesIn(URI.create(browser.pageOfLastAnswer())))
        .containsEntry("scope", "openid email")
        .containsEntry("prompt", "select_account")
        .containsEntry("response_type", "code")
        .containsEntry("code_challenge_method", "S256")
        .containsEntry("redirect_uri", "http://127.0.0.1:" + port + Google.CALLBACK);
  }

  @ParameterizedTest
  @CsvSource({
    "/account,                      /account",
    "/search?q=a%20b&brand=c#top,   /search?q=a%20b&brand=c#top",
    "https://evil.test/,            /",
    "//evil.test,                   /",
    "/\\evil.test,                /",
    "/%09/evil.test,                /%09/evil.test",
    "'/\t/evil.test',              /",
    "/a\\b,                       /",
    "/a;b,                          /",
    "account,                       /"
  })
  void theyGoOnWhereTheyWantedToButNeverToAnotherWebsite(String next, String page) {
    assertThat(withGoogle(browser(), RAHUL_AT_GOOGLE, confirmed(RAHUL), next.replace("\\t", "\t")))
        .isEqualTo(page);
  }

  @Test
  void whoeverChangesTheirMindComesBackToTheSignInPage() {
    Browser browser = browser();
    browser.get("/api/v1/auth/google/start?next=/account");
    String state = valuesIn(URI.create(browser.pageOfLastAnswer())).get("state");

    browser.get(Google.CALLBACK + "?error=access_denied&state=" + state);

    assertThat(browser.pageOfLastAnswer()).isEqualTo("/login?next=%2Faccount");
  }

  @ParameterizedTest
  @ValueSource(strings = {"status = 'DISABLED'", "role = 'ADMIN'"})
  void someAccountsStayClosed(String change) {
    addAccount(RAHUL);
    database.update("UPDATE identity.users SET " + change);

    Browser browser = browser();
    assertThat(withGoogle(browser, RAHUL_AT_GOOGLE, RAHUL)).isEqualTo(FAILED);

    assertThat(isSignedIn(browser)).isFalse();
    assertThat(
            database.queryForObject("SELECT google_subject FROM identity.users", String.class))
        .isNull();
  }

  @Test
  void aRegistrationThatWaitsForItsLinkIsOver() {
    browser().post("/api/v1/auth/register", Map.of("email", RAHUL, "password", OTHER_PASSWORD));
    String secret = INBOX.getFirst().secret();

    withGoogle(browser(), RAHUL_AT_GOOGLE, RAHUL);

    assertThat(
            database.queryForObject("SELECT count(*) FROM identity.registrations", Integer.class))
        .isZero();
    var answer =
        browser()
            .post(
                "/api/v1/auth/verify-email", Map.of("token", secret, "password", OTHER_PASSWORD));
    assertThat(answer.code()).isEqualTo("link_expired");
  }

  /** The time of an answer would tell which accounts have no password. */
  @Test
  void noPasswordOpensAnAccountWithoutOne() {
    Browser browser = browser();
    withGoogle(browser, RAHUL_AT_GOOGLE, RAHUL);
    SLOW_WORK.set(0);

    assertThat(signIn(browser(), RAHUL, PASSWORD).code()).isEqualTo("invalid_credentials");
    assertThat(SLOW_WORK).hasValue(1);
    var change = Map.of("currentPassword", PASSWORD, "password", OTHER_PASSWORD);
    assertThat(browser.post("/api/v1/me/password", change).code())
        .isEqualTo("wrong_current_password");
  }

  @Test
  void twoAtTheSameMomentGetOneAccount() throws Exception {
    for (int round = 0; round < 10; round++) {
      startWithNobody();
      Browser phone = browser();
      Browser laptop = browser();

      atOnce(
          () -> {
            withGoogle(phone, PRIYA_AT_GOOGLE, PRIYA);
            return null;
          },
          () -> {
            withGoogle(laptop, PRIYA_AT_GOOGLE, PRIYA);
            return null;
          });

      assertThat(List.of(phone, laptop)).allMatch(IdentityIntegrationTest::isSignedIn);
      assertThat(accounts()).isEqualTo(1);
    }
  }

  @Test
  void oneConnectionCannotAskGoogleWithoutEnd() {
    Browser browser = browserFrom("203.0.113.96");
    for (int i = 0; i < 100; i++) {
      browser.get("/api/v1/auth/google/start");
      String state = valuesIn(URI.create(browser.pageOfLastAnswer())).get("state");
      browser.get(Google.CALLBACK + "?code=made-up&state=" + state);
      assertThat(browser.pageOfLastAnswer()).isEqualTo(FAILED);
    }

    assertThat(withGoogle(browser, RAHUL_AT_GOOGLE, RAHUL))
        .isEqualTo("/login?next=%2F&problem=rate_limited");
    CLOCK.advance(Duration.ofMinutes(15));
    assertThat(withGoogle(browser, RAHUL_AT_GOOGLE, RAHUL)).isEqualTo("/");
  }

  private static Map<String, ?> confirmed(String email) {
    return Map.of("email", email, "email_verified", true);
  }

  private static String withGoogle(Browser browser, String subject, String email) {
    return withGoogle(browser, subject, confirmed(email), "");
  }

  /** The whole way, and returns the page where it ends. */
  private static String withGoogle(
      Browser browser, String subject, Map<String, ?> claims, String next) {
    String wish = next.isEmpty() ? "" : "?next=" + URLEncoder.encode(next, StandardCharsets.UTF_8);
    assertThat(browser.get("/api/v1/auth/google/start" + wish).status()).isEqualTo(302);
    comeBack(browser, GoogleStandIn.signIn(browser.pageOfLastAnswer(), subject, claims));
    return browser.pageOfLastAnswer();
  }

  private static void comeBack(Browser browser, URI back) {
    assertThat(browser.get(back.getRawPath() + "?" + back.getRawQuery()).status()).isEqualTo(302);
  }

  private static Map<String, String> valuesIn(URI address) {
    return Arrays.stream(address.getRawQuery().split("&"))
        .map(pair -> pair.split("=", 2))
        .collect(
            Collectors.toMap(
                pair -> pair[0], pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
  }

  private static String me(Browser browser) {
    return browser.get("/api/v1/me").body();
  }

  private int accounts() {
    return database.queryForObject("SELECT count(*) FROM identity.users", Integer.class);
  }
}
