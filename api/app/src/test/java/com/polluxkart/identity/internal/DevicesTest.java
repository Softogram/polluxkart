package com.polluxkart.identity.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.polluxkart.Browser;
import com.polluxkart.Logs;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The list of browsers in which somebody is signed in, and how they end it from another one. */
class DevicesTest extends IdentityIntegrationTest {

  private static final String RAHUL = "rahul@example.com";
  private static final String PHONE =
      "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36";
  private static final String LAPTOP =
      "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:146.0) Gecko/20100101 Firefox/146.0";

  @BeforeEach
  void haveAccounts() {
    addAccount(PRIYA);
    addAccount(RAHUL);
  }

  @Test
  void theListShowsEachOfMyDevicesAndNothingMore() {
    Instant start = CLOCK.instant();
    signedInWith(LAPTOP, PRIYA);
    signedInWith(LAPTOP, RAHUL);
    CLOCK.advance(Duration.ofHours(1));
    Browser phone = signedInWith(PHONE, PRIYA);
    CLOCK.advance(Duration.ofMinutes(5));

    List<JsonNode> devices = devicesOf(phone);

    assertThat(devices)
        .extracting(
            device -> device.path("browser").asString(),
            device -> Instant.parse(device.path("signedInAt").asString()),
            device -> Instant.parse(device.path("lastUsedAt").asString()),
            device -> device.path("current").asBoolean())
        .containsExactly(
            tuple(
                "Chrome on Android",
                start.plus(Duration.ofHours(1)),
                start.plus(Duration.ofMinutes(65)),
                true),
            tuple("Firefox on Windows", start, start, false));
    // Above all no token, no hash and no internet address.
    assertThat(devices)
        .allSatisfy(
            device ->
                assertThat(device.propertyNames())
                    .containsExactlyInAnyOrder(
                        "id", "browser", "signedInAt", "lastUsedAt", "current"));
  }

  @Test
  void aDeviceWhoseTimeIsOverIsNotInTheList() {
    signedIn(PRIYA);
    CLOCK.advance(Duration.ofDays(30));

    assertThat(devicesOf(signedIn(PRIYA))).hasSize(1);
  }

  @Test
  void aLostPhoneIsSignedOutFromTheLaptop(CapturedOutput output) {
    Browser phone = signedInWith(PHONE, PRIYA);
    Browser laptop = signedInWith(LAPTOP, PRIYA);
    Browser tablet = signedIn(PRIYA);

    assertThat(laptop.delete("/api/v1/me/sessions/" + idOf("Chrome on Android")).status())
        .isEqualTo(204);

    assertThat(isSignedIn(phone)).isFalse();
    assertThat(isSignedIn(laptop)).isTrue();
    assertThat(isSignedIn(tablet)).isTrue();
    assertThat(Logs.withEvent(output, "device_signed_out")).hasSize(1);
  }

  /** The answer is the same as for an id that does not exist, so nobody learns that it does. */
  @Test
  void nobodySignsOutSomebodyElse() {
    Browser priya = signedInWith(PHONE, PRIYA);
    Browser rahul = signedIn(RAHUL);

    for (UUID id : List.of(idOf("Chrome on Android"), UUID.randomUUID())) {
      var answer = rahul.delete("/api/v1/me/sessions/" + id);
      assertThat(answer.status()).isEqualTo(404);
      assertThat(answer.code()).isEqualTo("session_not_found");
    }

    assertThat(isSignedIn(priya)).isTrue();
  }

  @Test
  void allOtherDevicesAreSignedOutAtOnce(CapturedOutput output) {
    Browser phone = signedIn(PRIYA);
    Browser laptop = signedIn(PRIYA);
    Browser tablet = signedIn(PRIYA);
    Browser rahul = signedIn(RAHUL);

    assertThat(laptop.post("/api/v1/auth/logout-others", Map.of()).status()).isEqualTo(204);

    assertThat(isSignedIn(phone)).isFalse();
    assertThat(isSignedIn(tablet)).isFalse();
    assertThat(isSignedIn(laptop)).as("the one that asked").isTrue();
    assertThat(isSignedIn(rahul)).as("somebody else").isTrue();
    assertThat(Logs.withEvent(output, "other_devices_signed_out"))
        .singleElement()
        .satisfies(line -> assertThat(line.path("ended").asInt()).isEqualTo(2));
  }

  @Test
  void aStrangerLearnsAndEndsNothing() {
    Browser priya = signedInWith(PHONE, PRIYA);
    Browser stranger = browser();

    assertThat(stranger.get("/api/v1/me/sessions").status()).isEqualTo(401);
    assertThat(stranger.delete("/api/v1/me/sessions/" + idOf("Chrome on Android")).status())
        .isEqualTo(401);
    assertThat(stranger.post("/api/v1/auth/logout-others", Map.of()).status()).isEqualTo(401);

    assertThat(isSignedIn(priya)).isTrue();
  }

  /** What these browsers really send, at the end of 2026. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          Chrome on Windows           | Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36
          Edge on Windows             | Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0
          Edge on Android             | Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36 EdgA/143.0.0.0
          Samsung Internet on Android | Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/29.0 Chrome/136.0.0.0 Mobile Safari/537.36
          Opera on Android            | Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Mobile Safari/537.36 OPR/93.0.0.0
          Firefox on Android          | Mozilla/5.0 (Android 15; Mobile; rv:146.0) Gecko/146.0 Firefox/146.0
          Safari on iPhone            | Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.1 Mobile/15E148 Safari/604.1
          Chrome on iPhone            | Mozilla/5.0 (iPhone; CPU iPhone OS 18_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/143.0.0.0 Mobile/15E148 Safari/604.1
          Safari on Mac               | Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.1 Safari/605.1.15
          Chrome on Chromebook        | Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36
          Linux                       | SomethingNew/1.0 (X11; Linux x86_64)
                                      | curl/8.7.1
          """)
  void aBrowserGetsANameThatItsOwnerKnows(String name, String userAgent) {
    signedInWith(userAgent, PRIYA);

    assertThat(database.queryForObject("SELECT browser FROM identity.user_sessions", String.class))
        .isEqualTo(name);
  }

  private Browser signedInWith(String userAgent, String email) {
    Browser browser = browser().calling(userAgent);
    assertThat(signIn(browser, email, PASSWORD).status()).isEqualTo(204);
    return browser;
  }

  private static List<JsonNode> devicesOf(Browser browser) {
    var answer = browser.get("/api/v1/me/sessions");
    assertThat(answer.status()).isEqualTo(200);
    return new JsonMapper().readTree(answer.body()).path("items").valueStream().toList();
  }

  private UUID idOf(String browser) {
    return database.queryForObject(
        "SELECT id FROM identity.user_sessions WHERE browser = ?", UUID.class, browser);
  }
}
