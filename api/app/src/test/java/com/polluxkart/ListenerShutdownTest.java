package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.Timeout.ThreadMode;

/** {@link EventsAcrossRestartsTest} tries the same with the whole program. */
// In a thread of its own, because a program that waits for ever may not notice an interrupt.
@Timeout(value = 10, threadMode = ThreadMode.SEPARATE_THREAD)
class ListenerShutdownTest {

  private final AtomicInteger finished = new AtomicInteger();

  @Test
  void waitsAlsoForAListenerWhoseThreadHasNotStarted() {
    var shutdown = new ListenerShutdown(Duration.ofMinutes(1));
    var listener = shutdown.decorate(finished::incrementAndGet);
    Thread.startVirtualThread(
        () -> {
          sleep(Duration.ofMillis(300));
          listener.run();
        });

    shutdown.stop();

    assertThat(finished).hasValue(1);
  }

  /** A listener may publish an event itself, and somebody else listens to that one. */
  @Test
  void waitsForWhatAListenerStarts() {
    var shutdown = new ListenerShutdown(Duration.ofMinutes(1));
    var first =
        shutdown.decorate(
            () -> {
              var second = shutdown.decorate(finished::incrementAndGet);
              Thread.startVirtualThread(
                  () -> {
                    sleep(Duration.ofMillis(300));
                    second.run();
                  });
            });
    Thread.startVirtualThread(first);

    shutdown.stop();

    assertThat(finished).hasValue(1);
  }

  @Test
  void doesNotWaitForEver() {
    var shutdown = new ListenerShutdown(Duration.ofMillis(300));
    var _ = shutdown.decorate(finished::incrementAndGet);
    long start = System.nanoTime();

    shutdown.stop();

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(300));
  }

  @Test
  void aListenerThatFailedIsFinishedToo() {
    var shutdown = new ListenerShutdown(Duration.ofMinutes(1));
    var listener =
        shutdown.decorate(
            () -> {
              throw new IllegalStateException("not now");
            });
    assertThatThrownBy(listener::run).hasMessage("not now");

    shutdown.stop();
  }

  private static void sleep(Duration time) {
    try {
      Thread.sleep(time);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
