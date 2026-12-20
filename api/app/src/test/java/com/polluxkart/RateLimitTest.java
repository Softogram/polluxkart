package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Limit;
import com.polluxkart.shared.RateLimiter;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The whole program, allowing five requests a minute. The proxy says who is calling. */
@IntegrationTest
@TestPropertySource(properties = "polluxkart.limits.requests-per-minute=5")
@Import({RateLimitTest.Shop.class, RateLimitTest.Time.class})
@ExtendWith(OutputCaptureExtension.class)
class RateLimitTest {

  private static final String HEALTH = "/api/v1/health";
  private static final MovableClock CLOCK = new MovableClock();

  @LocalServerPort private int port;

  @BeforeEach
  void letTimePass() {
    CLOCK.advance(Duration.ofHours(1));
  }

  @Test
  void theSixthRequestInAMinuteIsRefused() {
    useUp("203.0.113.1");

    var refused = call(HttpMethod.GET, HEALTH, "203.0.113.1");
    assertThat(refused.getStatus().value()).isEqualTo(429);
    assertThat(refused.getResponseHeaders().getFirst("Retry-After")).isEqualTo("12");
    assertThat(refused.getResponseHeaders().getFirst("X-Request-Id")).isNotBlank();
    assertThat(refused.getResponseHeaders().getFirst("X-Content-Type-Options"))
        .isEqualTo("nosniff");
    assertThat(new String(refused.getResponseBodyContent())).contains("\"code\":\"rate_limited\"");

    assertThat(status("203.0.113.2")).as("somebody else").isEqualTo(200);
    CLOCK.advance(Duration.ofSeconds(12));
    assertThat(status("203.0.113.1")).as("after the wait").isEqualTo(200);
    assertThat(status("203.0.113.1")).as("only one came back").isEqualTo(429);
  }

  /** Cheap to refuse: before the token is compared or anyone is looked up. */
  @Test
  void aFloodIsRefusedBeforeAnythingElseIsChecked() {
    useUp("203.0.113.3");

    assertThat(call(HttpMethod.POST, "/api/v1/orders", "203.0.113.3").getStatus().value())
        .isEqualTo(429);
  }

  /** One household gets a whole block of these addresses, and could use a new one each time. */
  @Test
  void addressesOfOneConnectionCountTogether() {
    for (int i = 1; i <= 5; i++) {
      assertThat(status("2001:db8:1:2::" + i)).isEqualTo(200);
    }

    assertThat(status("2001:db8:1:2:ffff::9")).isEqualTo(429);
    assertThat(status("2001:db8:1:3::1")).isEqualTo(200);
  }

  /** Our website builds pages for everyone, and would otherwise soon be refused itself. */
  @Test
  void ourOwnServersAreNotCounted() {
    for (int i = 0; i < 20; i++) {
      assertThat(call(HttpMethod.GET, HEALTH, null).getStatus().value()).isEqualTo(200);
    }
  }

  /** The flood must not continue in the log. */
  @Test
  void oneCallerLeavesOneLineAMinute(CapturedOutput output) {
    useUp("203.0.113.4");
    for (int i = 0; i < 20; i++) {
      assertThat(status("203.0.113.4")).isEqualTo(429);
    }
    assertThat(refusalsIn(output)).isEqualTo(1);
    assertThat(output).contains("\"client\":\"203.0.113.4\"");

    CLOCK.advance(Duration.ofMinutes(1));
    useUp("203.0.113.4");
    assertThat(refusalsIn(output)).isEqualTo(2);
  }

  /** Our proxy never sends this, but a mistake in its settings must not open the door. */
  @Test
  void anAddressNobodyCanReadIsCountedToo() {
    useUp("not-an-address");
    assertThat(status("another-one")).isEqualTo(429);
  }

  @Test
  void aServiceCanLimitWhatOnlyItKnows(CapturedOutput output) {
    for (int i = 0; i < 2; i++) {
      assertThat(call(HttpMethod.GET, "/api/v1/test/sign-in", null).getStatus().value())
          .isEqualTo(200);
    }

    var refused = call(HttpMethod.GET, "/api/v1/test/sign-in", null);
    assertThat(refused.getStatus().value()).isEqualTo(429);
    assertThat(refused.getResponseHeaders().getFirst("Retry-After")).isEqualTo("300");
    assertThat(new String(refused.getResponseBodyContent())).contains("\"code\":\"rate_limited\"");
    assertThat(output).contains("sign_in_per_email");
    Logs.assertNeverMention(output, "priya@example.com");
  }

  private static long refusalsIn(CapturedOutput output) {
    return output.getAll().lines().filter(line -> line.contains("\"rate_limited\"")).count();
  }

  private void useUp(String address) {
    for (int i = 0; i < 5; i++) {
      assertThat(status(address)).isEqualTo(200);
    }
    assertThat(status(address)).isEqualTo(429);
  }

  private int status(String address) {
    return call(HttpMethod.GET, HEALTH, address).getStatus().value();
  }

  private EntityExchangeResult<byte[]> call(HttpMethod method, String path, String address) {
    var client = RestTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).build();
    var request = client.method(method).uri(path);
    if (address != null) {
      request = request.header("X-Forwarded-For", address);
    }
    return request.exchange().expectBody().returnResult();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class Time {
    @Bean
    @Primary
    Clock testClock() {
      return CLOCK;
    }
  }

  @RestController
  static class Shop {
    private static final Limit SIGN_IN =
        new Limit("sign_in_per_email", 2, Duration.ofMinutes(10));

    private final RateLimiter limiter;

    Shop(RateLimiter limiter) {
      this.limiter = limiter;
    }

    @GetMapping("/api/v1/test/sign-in")
    void signIn() {
      limiter.count(SIGN_IN, "priya@example.com");
    }
  }
}
