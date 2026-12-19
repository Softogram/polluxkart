package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** Anyone may call the public check as often as they like, so it must not reach the database each time. */
class StoreHealthTest {

  private final AtomicInteger checks = new AtomicInteger();
  private final MovableClock clock = new MovableClock();
  private volatile boolean up = true;
  private final StoreHealth health =
      new StoreHealth(
          () -> {
            checks.incrementAndGet();
            return up;
          },
          clock);

  @Test
  void asksAgainOnlyWhenTheLastAnswerIsOld() {
    assertThat(health.isUp()).isTrue();
    up = false;
    clock.advance(StoreHealth.KEEP_FOR.minusMillis(1));
    assertThat(health.isUp()).isTrue();
    assertThat(checks).hasValue(1);

    clock.advance(Duration.ofMillis(1));
    assertThat(health.isUp()).isFalse();
    assertThat(health.isUp()).isFalse();
    assertThat(checks).hasValue(2);
  }

  @Test
  void manyCallersAtOnceCauseOneCheck() throws Exception {
    var go = new CountDownLatch(1);
    try (var callers = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int i = 0; i < 200; i++) {
        callers.submit(
            () -> {
              go.await();
              return health.isUp();
            });
      }
      go.countDown();
    }

    assertThat(checks).hasValue(1);
  }
}
