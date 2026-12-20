package com.polluxkart.identity.internal;

import static com.polluxkart.identity.internal.AdminCodes.CODES_PER_USER;
import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.Browser;
import com.polluxkart.Browser.Answer;
import com.polluxkart.Logs;
import com.polluxkart.identity.internal.persistence.Authenticators;
import com.polluxkart.notification.api.AuthenticatorSetUpEmail;
import com.polluxkart.shared.UserId;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** An admin signs in with the password and the code from their phone. */
@ExtendWith(OutputCaptureExtension.class)
class AdminCodesTest extends IdentityIntegrationTest {

  private static final String APP = "/api/v1/me/authenticator";
  private static final String NO_SUCH_PAGE = "/api/v1/admin/nothing-is-here";

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping routes;

  @Autowired private SessionCleanup cleanup;
  @Autowired private Authenticators authenticators;

  private UUID priya;

  @BeforeEach
  void priyaIsAnAdmin() {
    priya = addAccount(PRIYA);
    database.update("UPDATE identity.users SET role = 'ADMIN'");
  }

  @Test
  void theFirstTimeTheySetUpAnApp(CapturedOutput output) {
    Browser browser = signedIn(PRIYA);
    assertThat(browser.get(APP).body()).isEqualTo("{\"setUp\":false}");
    assertThat(browser.get(NO_SUCH_PAGE).code()).isEqualTo("totp_required");
    String halfOpen = browser.session();

    var answer = browser.post(APP, Map.of());
    assertThat(answer.status()).isEqualTo(201);
    JsonNode app = new JsonMapper().readTree(answer.body());
    String key = app.path("key").asString();
    assertThat(key).matches("[A-Z2-7]{32}");
    assertThat(URI.create(app.path("address").asString()))
        .hasToString(
            "otpauth://totp/127.0.0.1:priya.sharma%40example.com?secret="
                + key
                + "&issuer=127.0.0.1");

    assertThat(enter(browser, codeOf(key)).status()).isEqualTo(204);

    // Past the rule for admins, so that now the address itself counts.
    assertThat(browser.get(NO_SUCH_PAGE).code()).isEqualTo("not_found");
    assertThat(browser.get("/api/v1/me").body()).contains("\"role\":\"ADMIN\"");
    assertThat(browser.session()).isNotEqualTo(halfOpen);
    assertThat(browser().with(halfOpen).get(APP).status()).isEqualTo(401);
    Logs.assertNeverMention(output, key, codeOf(key));
  }

  @Test
  void afterThatTheyOnlyEnterACode() {
    String key = setUpAnApp();

    Browser browser = signedIn(PRIYA);
    assertThat(browser.get(APP).body()).isEqualTo("{\"setUp\":true}");
    assertThat(browser.get(NO_SUCH_PAGE).code()).isEqualTo("totp_required");

    assertThat(enter(browser, codeOf(key)).status()).isEqualTo(204);
    assertThat(browser.get(NO_SUCH_PAGE).code()).isEqualTo("not_found");
  }

  /** Reads the real list of addresses, so one that is added later is closed without anyone's help. */
  @Test
  void withoutTheCodeNothingElseIsOpen() {
    setUpAnApp();
    Browser browser = signedIn(PRIYA);
    var forEverybody = Set.of("/api/v1/health", "/api/v1/csrf");
    var open = new ArrayList<String>();

    int tried = 0;
    for (var mapping : routes.getHandlerMethods().keySet()) {
      for (String pattern : mapping.getPatternValues()) {
        if (forEverybody.contains(pattern)
            || pattern.matches("/api/v1/(test|webhooks)/.*")
            || pattern.matches("/api/v1/auth/(?!logout-others|code).*")
            || !pattern.startsWith("/api/")) {
          continue;
        }
        for (RequestMethod method : mapping.getMethodsCondition().getMethods()) {
          tried++;
          if (!"totp_required".equals(call(browser, method, pattern).code())) {
            open.add(method + " " + pattern);
          }
        }
      }
    }

    assertThat(tried).isGreaterThan(5);
    assertThat(open)
        .containsExactlyInAnyOrder("GET " + APP, "POST " + APP, "POST /api/v1/auth/code");
  }

  @Test
  void aShopperHasNothingToDoWithAnyOfThis() {
    addAccount("rahul@example.com");
    Browser shopper = signedIn("rahul@example.com");

    assertThat(shopper.get(NO_SUCH_PAGE).code()).isEqualTo("forbidden");
    assertThat(shopper.get(APP).code()).isEqualTo("forbidden");
    assertThat(shopper.post(APP, Map.of()).code()).isEqualTo("forbidden");
    assertThat(enter(shopper, "123456").code()).isEqualTo("forbidden");
    assertThat(shopper.get("/api/v1/me").status()).isEqualTo(200);
  }

  @Test
  void aWrongCodeOpensNothing() {
    String key = setUpAnApp();
    Browser browser = signedIn(PRIYA);
    String right = codeOf(key);
    String wrong = (right.charAt(0) == '1' ? "2" : "1") + right.substring(1);

    assertThat(enter(browser, wrong).code()).isEqualTo("wrong_code");
    assertThat(enter(browser, codeOf(key, Duration.ofMinutes(-1))).code()).isEqualTo("wrong_code");
    assertThat(browser.get(NO_SUCH_PAGE).code()).isEqualTo("totp_required");

    assertThat(enter(browser, right).status()).isEqualTo(204);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "12345", "1234567", "12345a", "123 456", "١٢٣٤٥٦"})
  void whatCannotBeACodeIsNotEvenCounted(String text) {
    setUpAnApp();
    Browser browser = signedIn(PRIYA);

    for (int i = 0; i < 6; i++) {
      assertThat(enter(browser, text).code()).isEqualTo("validation_failed");
    }
  }

  /** Somebody who looks over their shoulder has seen the password and this code. */
  @Test
  void aCodeWorksOnceAndSoDoesNoneBeforeIt() {
    String key = setUpAnApp();
    String earlier = codeOf(key, Duration.ofSeconds(-30));
    String now = codeOf(key);
    enter(signedIn(PRIYA), now);

    Browser other = signedIn(PRIYA);
    assertThat(enter(other, now).code()).isEqualTo("wrong_code");
    assertThat(enter(other, earlier).code()).isEqualTo("wrong_code");

    CLOCK.advance(Duration.ofSeconds(30));
    assertThat(enter(other, codeOf(key)).status()).isEqualTo(204);
  }

  @Test
  void twoWithTheSameCodeAtTheSameMoment() throws Exception {
    String key = setUpAnApp();
    Browser one = signedIn(PRIYA);
    Browser other = signedIn(PRIYA);
    String code = codeOf(key);

    List<Answer> answers = atOnce(() -> enter(one, code), () -> enter(other, code));

    assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(204, 400);
  }

  @Test
  void nobodyCanGoOnGuessing() {
    String key = setUpAnApp();
    // The first code was a try too.
    CLOCK.advance(CODES_PER_USER.per());
    var start = CLOCK.instant();
    Browser browser = signedIn(PRIYA);

    for (int i = 0; i < 5; i++) {
      assertThat(enter(browser, "00000" + i).status()).isEqualTo(400);
    }
    var refused = enter(browser, codeOf(key));
    assertThat(refused.code()).isEqualTo("rate_limited");
    assertThat(refused.retryAfter()).isEqualTo("180");
    // Another session of the same account does not help.
    assertThat(enter(signedIn(PRIYA), codeOf(key)).code()).isEqualTo("rate_limited");
    // And another admin does not notice.
    addAccount("rahul@example.com");
    database.update("UPDATE identity.users SET role = 'ADMIN'");
    assertThat(enter(signedIn("rahul@example.com"), "123456").code()).isEqualTo("wrong_code");

    awaitListeners();
    assertThat(
            database.queryForList(
                "SELECT actor FROM audit.audit_log"
                    + " WHERE action = 'USER_CODES_BLOCKED' AND subject = ? AND happened_at >= ?",
                String.class,
                priya.toString(),
                java.sql.Timestamp.from(start)))
        .containsExactly("STRANGER");
  }

  /** Otherwise somebody who knows the password could look at the key first, and wait. */
  @Test
  void eachStartHasItsOwnKeyAndOnlyTheLastOneCounts() {
    String seenByAStranger = begin(signedIn(PRIYA));
    Browser browser = signedIn(PRIYA);
    String key = begin(browser);

    assertThat(key).isNotEqualTo(seenByAStranger);
    assertThat(enter(browser, codeOf(seenByAStranger)).code()).isEqualTo("wrong_code");
    assertThat(enter(browser, codeOf(key)).status()).isEqualTo(204);
  }

  /** The code was right when we looked, and then somebody began again before we wrote it down. */
  @Test
  void aCodeOfTheKeyBeforeDoesNotFinishTheNewOne() {
    var admin = new UserId(priya);
    begin(signedIn(PRIYA));
    byte[] before = authenticators.find(admin).orElseThrow().key();
    begin(signedIn(PRIYA));

    assertThat(authenticators.use(admin, before, 1)).isFalse();
    assertThat(authenticators.find(admin).orElseThrow().isSetUp()).isFalse();
  }

  @Test
  void anAppThatIsSetUpStays() {
    String key = setUpAnApp();
    Browser withPasswordOnly = signedIn(PRIYA);

    assertThat(withPasswordOnly.post(APP, Map.of()).code()).isEqualTo("authenticator_exists");

    assertThat(enter(withPasswordOnly, codeOf(key)).status()).isEqualTo(204);
    assertThat(withPasswordOnly.post(APP, Map.of()).code()).isEqualTo("authenticator_exists");
  }

  @Test
  void withoutAnAppNoCodeIsRight() {
    assertThat(enter(signedIn(PRIYA), "123456").code()).isEqualTo("wrong_code");
  }

  @Test
  void theDatabaseHoldsTheKeyEncryptedAndForThisAccountOnly() {
    String key = setUpAnApp();
    byte[] stored =
        database.queryForObject("SELECT app_key FROM identity.authenticators", byte[].class);
    assertThat(AppCodes.readable(stored)).doesNotContain(key);
    assertThat(stored).hasSize(12 + 20 + 16);

    // Somebody who can write to the database gives their own app to another admin.
    UUID rahul = addAccount("rahul@example.com");
    database.update("UPDATE identity.users SET role = 'ADMIN'");
    database.update("UPDATE identity.authenticators SET user_id = ?, last_step = 1", rahul);
    assertThat(enter(signedIn("rahul@example.com"), codeOf(key)).code())
        .isEqualTo("internal_error");
  }

  @Test
  void theyAndTheAuditLogHearOfANewApp() {
    var start = CLOCK.instant();
    String key = setUpAnApp();
    enter(signedIn(PRIYA), codeOf(key));
    awaitListeners();

    assertThat(INBOX)
        .singleElement()
        .satisfies(
            sent -> {
              assertThat(sent.to()).isEqualTo(PRIYA);
              assertThat(sent.email()).isInstanceOf(AuthenticatorSetUpEmail.class);
            });
    assertThat(
            database.queryForList(
                "SELECT actor || ' ' || action FROM audit.audit_log"
                    + " WHERE actor_id = ? AND happened_at >= ?",
                String.class,
                priya,
                java.sql.Timestamp.from(start)))
        .containsExactly("ADMIN USER_AUTHENTICATOR_SET_UP");
  }

  @Test
  void theyAreSignedOutAfterHalfAnHourWithoutAVisit() {
    Browser browser = signedInWithCode();

    CLOCK.advance(Duration.ofMinutes(29));
    assertThat(isSignedIn(browser)).isTrue();
    CLOCK.advance(Duration.ofMinutes(29));
    assertThat(isSignedIn(browser)).isTrue();
    assertThat(browser.get("/api/v1/me/sessions").body()).contains("\"current\":true");
    CLOCK.advance(Duration.ofMinutes(30));

    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
  }

  @Test
  void theyAreSignedOutAfterTwelveHoursInAnyCase() {
    Browser browser = signedInWithCode();

    for (int i = 0; i < 12 * 60 / 20 - 1; i++) {
      CLOCK.advance(Duration.ofMinutes(20));
      assertThat(isSignedIn(browser)).isTrue();
    }
    CLOCK.advance(Duration.ofMinutes(20));

    assertThat(browser.get("/api/v1/me").code()).isEqualTo("unauthenticated");
  }

  @Test
  void whatIsOverIsDeletedAndCannotBeSeen() {
    addAccount("rahul@example.com");
    signedIn("rahul@example.com");
    signedInWithCode();
    CLOCK.advance(Duration.ofMinutes(31));
    Browser browser = signedInWithCode();

    assertThat(browser.get("/api/v1/me/sessions").body()).containsOnlyOnce("\"current\"");
    cleanup.run();

    assertThat(
            database.queryForList(
                "SELECT u.email::text FROM identity.user_sessions s"
                    + " JOIN identity.users u ON u.id = s.user_id ORDER BY 1",
                String.class))
        .containsExactly(PRIYA, "rahul@example.com");
  }

  @Test
  void aNewPasswordAsksForACodeAgain() {
    Browser browser = signedInWithCode();

    var changed =
        browser.post(
            "/api/v1/me/password",
            Map.of("currentPassword", PASSWORD, "password", OTHER_PASSWORD));

    assertThat(changed.status()).isEqualTo(204);
    assertThat(browser.get("/api/v1/me").code()).isEqualTo("totp_required");
    assertThat(browser.get(APP).body()).isEqualTo("{\"setUp\":true}");
  }

  private String appKey;

  private Browser signedInWithCode() {
    if (appKey == null) {
      appKey = setUpAnApp();
    }
    Browser browser = signedIn(PRIYA);
    assertThat(enter(browser, codeOf(appKey)).status()).isEqualTo(204);
    return browser;
  }

  /** In another browser, and a minute ago. */
  private String setUpAnApp() {
    Browser browser = signedIn(PRIYA);
    String key = begin(browser);
    assertThat(enter(browser, codeOf(key)).status()).isEqualTo(204);
    CLOCK.advance(Duration.ofMinutes(1));
    return key;
  }

  private static String begin(Browser browser) {
    return new JsonMapper()
        .readTree(browser.post(APP, Map.of()).body())
        .path("key")
        .asString();
  }

  private static Answer enter(Browser browser, String code) {
    return browser.post("/api/v1/auth/code", Map.of("code", code));
  }

  private static Answer call(Browser browser, RequestMethod method, String pattern) {
    String path = pattern.replaceAll("\\{[^}]+}", "1");
    return switch (method) {
      case GET -> browser.get(path);
      case POST -> browser.post(path, Map.of());
      case PUT -> browser.put(path, Map.of());
      case DELETE -> browser.delete(path);
      default -> throw new IllegalStateException("teach Browser to send " + method);
    };
  }

  private static String codeOf(String key) {
    return codeOf(key, Duration.ZERO);
  }

  /** What the phone shows, at another moment than now. */
  private static String codeOf(String key, Duration later) {
    long step = CLOCK.instant().plus(later).getEpochSecond() / 30;
    var bits = new StringBuilder();
    for (char letter : key.toCharArray()) {
      int value = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(letter);
      bits.append("%5s".formatted(Integer.toBinaryString(value)).replace(' ', '0'));
    }
    byte[] bytes = new byte[bits.length() / 8];
    for (int i = 0; i < bytes.length; i++) {
      bytes[i] = (byte) Integer.parseInt(bits.substring(i * 8, i * 8 + 8), 2);
    }
    return AppCodes.codeAt(step, bytes);
  }
}
