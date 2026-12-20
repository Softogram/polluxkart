package com.polluxkart.identity.internal.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.GoogleStandIn;
import com.polluxkart.shared.Secret;
import com.polluxkart.shared.ServiceException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.util.UriComponentsBuilder;

/** What the shop believes when somebody claims to be Google. */
class GoogleTest {

  private static final String GOOGLE = GoogleStandIn.of("google");
  private static final String STRANGER = GoogleStandIn.of("a-stranger");
  private static final String NOWHERE = "http://localhost:1/";

  @Test
  void believesGoogle() {
    assertThat(ask("the-shop", GOOGLE + "/token", GOOGLE + "/jwks", GOOGLE, Map.of()).subject())
        .isEqualTo("1234567890");
  }

  @Test
  void believesNobodyElse() {
    assertRefused("the-shop", GOOGLE + "/token", STRANGER + "/jwks", GOOGLE, Map.of());
    assertRefused("the-shop", GOOGLE + "/token", GOOGLE + "/jwks", STRANGER, Map.of());
  }

  /** Google signs answers for every shop in the world. */
  @Test
  void believesNoAnswerThatWasMadeForAnotherShop() {
    var forAnother = Map.of("aud", "another-shop", "azp", "another-shop");

    assertRefused("the-shop", GOOGLE + "/token", GOOGLE + "/jwks", GOOGLE, forAnother);
  }

  @Test
  void saysItDidNotWorkWhenGoogleCannotBeReached() {
    assertRefused("the-shop", NOWHERE, GOOGLE + "/jwks", GOOGLE, Map.of());
    assertRefused("the-shop", GOOGLE + "/token", NOWHERE, GOOGLE, Map.of());
  }

  @Test
  @Timeout(30)
  void doesNotWaitForEver() throws IOException {
    // It accepts the call and never says a word.
    try (var silent = new ServerSocket(0, 10, InetAddress.getLoopbackAddress())) {
      Instant start = Instant.now();

      assertRefused(
          "the-shop",
          "http://localhost:" + silent.getLocalPort() + "/",
          GOOGLE + "/jwks",
          GOOGLE,
          Map.of());

      assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(9));
    }
  }

  private static void assertRefused(
      String shop, String tokens, String keys, String issuer, Map<String, ?> claims) {
    assertThatThrownBy(() -> ask(shop, tokens, keys, issuer, claims))
        .isInstanceOfSatisfying(
            ServiceException.class,
            refused -> assertThat(refused.errorCode().code()).isEqualTo("google_failed"));
  }

  private static GoogleProfile ask(
      String shop, String tokens, String keys, String issuer, Map<String, ?> more) {
    var google =
        new Google(
            new GoogleSettings(
                shop, new Secret("made-up"), GOOGLE + "/authorize", tokens, keys, issuer));
    var request = new MockHttpServletRequest("GET", "/api/v1/auth/google/start");
    request.setServerName("shop.test");
    var departure = google.departure(request);

    var claims = new HashMap<String, Object>(more);
    claims.put("email", "priya.sharma@example.com");
    claims.put("email_verified", true);
    var back = GoogleStandIn.signIn(departure.page().toString(), "1234567890", claims);

    var brought = UriComponentsBuilder.fromUri(back).build().getQueryParams();
    return google.profile(
        departure.question(),
        "http://shop.test" + Google.CALLBACK,
        URLDecoder.decode(brought.getFirst("state"), StandardCharsets.UTF_8),
        brought.getFirst("code"));
  }
}
