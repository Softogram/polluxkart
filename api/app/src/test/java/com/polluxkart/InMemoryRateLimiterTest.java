package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Limit;
import com.polluxkart.shared.ServiceException;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class InMemoryRateLimiterTest {

  private static final Limit SIGN_IN = new Limit("sign_in", 3, Duration.ofMinutes(15));

  private final MovableClock clock = new MovableClock();
  private final InMemoryRateLimiter limiter = new InMemoryRateLimiter(clock);

  @Test
  void refusesTheOneAfterTheLastAndSaysHowLongToWait() {
    useUp(SIGN_IN, "priya");

    // Three in fifteen minutes is one every five, so that is when the next one is free.
    assertThat(limiter.waitFor(SIGN_IN, "priya")).isEqualTo(Duration.ofMinutes(5));
    assertThatThrownBy(() -> limiter.count(SIGN_IN, "priya"))
        .isInstanceOfSatisfying(
            ServiceException.class,
            e -> {
              assertThat(e.errorCode()).isEqualTo(CommonErrorCode.RATE_LIMITED);
              assertThat(e).hasMessageContaining("sign_in").hasMessageNotContaining("priya");
            });
  }

  @Test
  void attemptsComeBackWithTime() {
    useUp(SIGN_IN, "priya");

    clock.advance(Duration.ofMinutes(5).minusMillis(1));
    assertThat(limiter.waitFor(SIGN_IN, "priya")).isPositive();
    clock.advance(Duration.ofMillis(1));
    assertThat(limiter.waitFor(SIGN_IN, "priya")).isZero();
    assertThat(limiter.waitFor(SIGN_IN, "priya")).isPositive();

    clock.advance(Duration.ofMinutes(15));
    useUp(SIGN_IN, "priya");
  }

  @Test
  void countsEachPersonAndEachLimitByItself() {
    useUp(SIGN_IN, "priya");

    useUp(SIGN_IN, "rahul");
    useUp(new Limit("reset", 3, Duration.ofMinutes(15)), "priya");
  }

  @Test
  void countsRightWhenEverythingArrivesAtOnce() {
    var limit = new Limit("orders", 50, Duration.ofHours(1));
    var allowed = new AtomicInteger();
    try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 1000; i++) {
        callers.submit(
            () -> {
              if (limiter.waitFor(limit, "priya").isZero()) {
                allowed.incrementAndGet();
              }
            });
      }
    }

    assertThat(allowed).hasValue(50);
  }

  @Test
  void aFloodAgainstOneLimitLeavesTheOthersAlone() {
    useUp(SIGN_IN, "priya");
    var requests = new Limit("requests", 600, Duration.ofMinutes(1));

    for (int i = 0; i < InMemoryRateLimiter.MOST_KEPT * 2; i++) {
      limiter.waitFor(requests, "visitor-" + i);
    }

    assertThat(limiter.waitFor(SIGN_IN, "priya")).isPositive();
  }

  /** Otherwise an attacker with many addresses could fill the memory. */
  @Test
  void keepsOnlySoMany() {
    for (int i = 0; i < InMemoryRateLimiter.MOST_KEPT * 2; i++) {
      limiter.waitFor(SIGN_IN, "visitor-" + i);
    }

    assertThat(limiter.kept(SIGN_IN))
        .isPositive()
        .isLessThanOrEqualTo(InMemoryRateLimiter.MOST_KEPT);
  }

  @Test
  void forgetsWhoeverHasBeenAwayLongEnough() {
    useUp(SIGN_IN, "priya");
    assertThat(limiter.kept(SIGN_IN)).isEqualTo(1);

    clock.advance(Duration.ofMinutes(16));
    assertThat(limiter.kept(SIGN_IN)).isZero();
  }

  private void useUp(Limit limit, String who) {
    for (int i = 0; i < limit.times(); i++) {
      assertThat(limiter.waitFor(limit, who)).as("attempt " + (i + 1)).isZero();
    }
    assertThat(limiter.waitFor(limit, who)).as("one more").isPositive();
  }
}
