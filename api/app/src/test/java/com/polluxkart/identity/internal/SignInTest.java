package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.IntegrationTest;
import com.polluxkart.Logs;
import com.polluxkart.MovableClock;
import com.polluxkart.shared.Secret;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.RestTestClient;

/** Who is signed in, for how long, and what a stranger can find out. */
@IntegrationTest
@Import({SignInTest.Time.class, CountedPasswords.class})
@ExtendWith(OutputCaptureExtension.class)
class SignInTest {

  private static final String PRIYA = "priya.sharma@example.com";
  private static final String PASSWORD = "monsoon over Pune";
  private static final String HASH = new Passwords().hash(new Secret(PASSWORD));

  private static final MovableClock CLOCK = new MovableClock();

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate database;
  @Autowired private SessionCleanup cleanup;

  private final List<Browser> browsers = new ArrayList<>();
  private UUID priya;

  @BeforeEach
  void priyaHasAnAccount() {
    database.update("DELETE FROM identity.users");
    priya = addAccount(PRIYA);
    // What an earlier test used up of a limit is forgotten by then.
    CLOCK.advance(Duration.ofHours(1));
  }

  @AfterEach
  void nothingSecretIsInTheLogs(CapturedOutput output) {
    Logs.assertNeverMention(output, PRIYA, PASSWORD);
    for (Browser browser : browsers) {
      // Shorter ones are the made-up cookies of a test.
      if (browser.session().length() == 43) {
        Logs.assertNeverMention(output, browser.session());
      }
    }
  }

  @Test
  void whoSignsInIsKnownFromThenOn(CapturedOutput output) {
    Browser browser = browser();
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");

    assertThat(signIn(browser, PRIYA, PASSWORD)).isEqualTo(new Answer(204, null, "", null));

    assertThat(browser.cookiesOfLastAnswer())
        .singleElement()
        .asString()
        .matches(
            "__Host-pk_session=[A-Za-z0-9_-]{43}; Path=/; Max-Age=15552000; Expires=[^;]+; Secure; HttpOnly; SameSite=Lax");
    assertThat(browser.get("/api/v1/me").body())
        .isEqualTo("{\"email\":\"priya.sharma@example.com\",\"role\":\"CUSTOMER\"}");
    assertThat(Logs.withEvent(output, "signed_in"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("userId").asString()).isEqualTo(priya.toString()));
  }

  /** Spring Security would delete the cookie for forms, and the next form would be refused. */
  @Test
  void anAnswerToWhoIsSignedInLeavesTheOtherCookiesAlone() {
    Browser browser = signedIn();

    assertThat(browser.get("/api/v1/me").status()).isEqualTo(200);

    assertThat(browser.cookiesOfLastAnswer()).isEmpty();
  }

  @Test
  void theDatabaseDoesNotHoldWhatTheBrowserHolds() {
    Browser browser = signedIn();

    Map<String, Object> row = database.queryForMap("SELECT * FROM identity.user_sessions");
    assertThat((byte[]) row.get("token_hash")).hasSize(32);
    assertThat(database.queryForObject("SELECT s::text FROM identity.user_sessions s", String.class))
        .doesNotContain(browser.session());
  }

  /** The same words after the same work, or anybody could find out who shops here. */
  @Test
  void aWrongPasswordAndAnUnknownAddressLookTheSame() {
    var answers = new ArrayList<List<Object>>();
    for (String email : List.of(PRIYA, "nobody@example.com")) {
      CountedPasswords.SLOW_WORK.set(0);
      Answer answer = signIn(browser(), email, "monsoon over Mumbai");
      answers.add(
          List.<Object>of(
              answer.status(),
              answer.code(),
              answer.body().replaceAll("\"requestId\":\"[^\"]+\"", ""),
              CountedPasswords.SLOW_WORK.get()));
    }

    assertThat(answers.get(0)).isEqualTo(answers.get(1));
    assertThat(answers.get(0)).startsWith(401, "invalid_credentials").endsWith(1);
    assertThat(sessions()).isZero();
  }

  @Test
  void capitalsInTheAddressMakeNoDifference() {
    assertThat(signIn(browser(), "PRIYA.Sharma@Example.com", PASSWORD).status()).isEqualTo(204);
  }

  @Test
  void aSessionThatIsNotUsedEndsAfter30Days() {
    Browser browser = signedIn();

    CLOCK.advance(Duration.ofDays(30).minusSeconds(1));
    assertThat(browser.get("/api/v1/me").status()).isEqualTo(200);
    CLOCK.advance(Duration.ofDays(30));
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
  }

  @Test
  void aSessionThatIsUsedEndsAfter180Days() {
    Browser browser = signedIn();

    for (int day = 20; day < 180; day += 20) {
      CLOCK.advance(Duration.ofDays(20));
      assertThat(browser.get("/api/v1/me").status()).as("day %d", day).isEqualTo(200);
    }
    CLOCK.advance(Duration.ofDays(20));
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
  }

  /** A page asks several times at once, and each of them would otherwise write to the database. */
  @Test
  void theLastUseIsWrittenDownOnceAMinute() {
    Browser browser = signedIn();
    Instant start = CLOCK.instant();

    CLOCK.advance(Duration.ofSeconds(59));
    browser.get("/api/v1/me");
    assertThat(lastUse()).isEqualTo(start);

    CLOCK.advance(Duration.ofSeconds(1));
    browser.get("/api/v1/me");
    assertThat(lastUse()).isEqualTo(start.plusSeconds(60));
  }

  /** The first version believed for a whole day what it had once written into the browser. */
  @Test
  void aChangeOfTheAccountCountsFromTheNextRequestOn() {
    Browser browser = signedIn();

    database.update("UPDATE identity.users SET role = 'ADMIN'");
    assertThat(browser.get("/api/v1/me").body()).contains("\"role\":\"ADMIN\"");

    database.update("UPDATE identity.users SET status = 'DISABLED'");
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
    assertThat(signIn(browser(), PRIYA, PASSWORD).code()).isEqualTo("invalid_credentials");
  }

  @Test
  void signingOutEndsThisSessionAndNoOther(CapturedOutput output) {
    Browser phone = signedIn();
    Browser laptop = signedIn();
    String old = phone.session();

    assertThat(phone.post("/api/v1/auth/logout", Map.of()).status()).isEqualTo(204);

    assertThat(phone.cookiesOfLastAnswer())
        .singleElement()
        .asString()
        .startsWith("__Host-pk_session=; Path=/; Max-Age=0;")
        .endsWith("; Secure; HttpOnly; SameSite=Lax");
    assertThat(browser().with(old).get("/api/v1/me").code()).isEqualTo("unauthenticated");
    assertThat(laptop.get("/api/v1/me").status()).isEqualTo(200);
    assertThat(Logs.withEvent(output, "signed_out"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("caller").asString()).isEqualTo(priya.toString()));
    assertThat(phone.post("/api/v1/auth/logout", Map.of()).status()).as("once more").isEqualTo(204);
  }

  /** Somebody may have put a cookie of their own into this browser, and wait for Priya to sign in. */
  @Test
  void signingInAlwaysBeginsANewSession() {
    Browser browser = browser().with("planted-by-a-stranger");
    signIn(browser, PRIYA, PASSWORD);
    String first = browser.session();
    assertThat(first).isNotEqualTo("planted-by-a-stranger");

    signIn(browser, PRIYA, PASSWORD);

    assertThat(browser.session()).isNotEqualTo(first);
    assertThat(browser().with(first).get("/api/v1/me").status()).isEqualTo(401);
    assertThat(sessions()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "made-up", "%20", "a b"})
  void aCookieThatIsWorthNothingMakesAStranger(String cookie) {
    Browser browser = browser().with(cookie);

    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
    assertThat(browser.get("/api/v1/health").status()).isEqualTo(200);
  }

  /** Nobody reaches the admin area yet, and the log says who tried. */
  @Test
  void aShopperIsNotLetIntoTheAdminArea(CapturedOutput output) {
    assertThat(browser().get("/api/v1/admin/anything").code()).isEqualTo("unauthenticated");
    assertThat(signedIn().get("/api/v1/admin/anything").code()).isEqualTo("forbidden");

    assertThat(Logs.withEvent(output, "request_refused"))
        .filteredOn(line -> line.path("code").asString().equals("forbidden"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("caller").asString()).isEqualTo(priya.toString()));
  }

  @Test
  void aPasswordCannotBeGuessed() {
    for (int i = 0; i < 10; i++) {
      String spelling = i % 2 == 0 ? PRIYA : "PRIYA.sharma@example.com";
      assertThat(signIn(browser(), spelling, "guess " + i).code()).isEqualTo("invalid_credentials");
    }

    Answer refused = signIn(browser(), PRIYA, PASSWORD);

    assertThat(refused.status()).isEqualTo(429);
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isEqualTo("90");
    addAccount("rahul@example.com");
    assertThat(signIn(browser(), "rahul@example.com", PASSWORD).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofSeconds(90));
    assertThat(signIn(browser(), PRIYA, PASSWORD).status()).as("never locked").isEqualTo(204);
  }

  /** One password tried on many addresses. */
  @Test
  void oneConnectionCanTryAHundredTimes() {
    var connection = new Browser(port, "203.0.113.9");
    for (int i = 0; i < 100; i++) {
      assertThat(signIn(connection, "shopper" + i + "@example.com", "password").status())
          .isEqualTo(401);
    }

    assertThat(signIn(connection, PRIYA, PASSWORD).code()).isEqualTo("rate_limited");
    assertThat(signIn(new Browser(port, "203.0.113.10"), PRIYA, PASSWORD).status()).isEqualTo(204);
  }

  @ParameterizedTest
  @CsvSource({
    "priya.sharma,             monsoon, email,    invalid_format",
    "priya.sharma@example.com, '',      password, required"
  })
  void aFormWithAMistakeSaysWhere(String email, String password, String field, String code) {
    Answer answer = signIn(browser(), email, password);

    assertThat(answer.code()).isEqualTo("validation_failed");
    assertThat(answer.body()).contains("{\"field\":\"%s\",\"code\":\"%s\"}".formatted(field, code));
  }

  /** Otherwise another website could sign a shopper in to a stranger's account, or out of their own. */
  @ParameterizedTest
  @ValueSource(strings = {"login", "logout"})
  void anotherWebsiteCannotDoThis(String address) {
    RestTestClient.bindToServer()
        .baseUrl("http://127.0.0.1:" + port)
        .build()
        .post()
        .uri("/api/v1/auth/" + address)
        .contentType(MediaType.APPLICATION_JSON)
        .body(Map.of("email", PRIYA, "password", PASSWORD))
        .exchange()
        .expectStatus()
        .isForbidden()
        .expectBody()
        .jsonPath("$.code")
        .isEqualTo("csrf_invalid");
  }

  @Test
  void sessionsThatAreOverAreDeleted() {
    signedIn();
    CLOCK.advance(Duration.ofDays(29));
    Browser used = signedIn();
    CLOCK.advance(Duration.ofDays(1));

    assertThat(cleanup.run()).isEqualTo(1);

    assertThat(sessions()).isEqualTo(1);
    assertThat(used.get("/api/v1/me").status()).isEqualTo(200);
  }

  @Test
  void aSessionThatWasUsedUntilTheEndIsDeletedToo() {
    Browser browser = signedIn();
    for (int day = 20; day < 180; day += 20) {
      CLOCK.advance(Duration.ofDays(20));
      browser.get("/api/v1/me");
    }
    assertThat(cleanup.run()).isZero();

    CLOCK.advance(Duration.ofDays(20));

    assertThat(cleanup.run()).isEqualTo(1);
  }

  private UUID addAccount(String email) {
    return database.queryForObject(
        "INSERT INTO identity.users (email, password_hash, created_at) VALUES (?, ?, now()) RETURNING id",
        UUID.class,
        email,
        HASH);
  }

  private Browser browser() {
    var browser = new Browser(port);
    browsers.add(browser);
    return browser;
  }

  private Browser signedIn() {
    Browser browser = browser();
    assertThat(signIn(browser, PRIYA, PASSWORD).status()).isEqualTo(204);
    return browser;
  }

  private static Answer signIn(Browser browser, String email, String password) {
    return browser.post("/api/v1/auth/login", Map.of("email", email, "password", password));
  }

  private int sessions() {
    return database.queryForObject("SELECT count(*) FROM identity.user_sessions", Integer.class);
  }

  private Instant lastUse() {
    return database
        .queryForObject("SELECT last_used_at FROM identity.user_sessions", java.sql.Timestamp.class)
        .toInstant();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Time {

    @Bean
    @Primary
    Clock testClock() {
      return CLOCK;
    }
  }
}
