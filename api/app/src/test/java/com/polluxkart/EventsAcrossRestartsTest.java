package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.sample.api.SamplePlaced;
import com.polluxkart.shared.Money;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Starts and stops the whole program, and lets it deliver events by itself. */
class EventsAcrossRestartsTest {

  private static final MovableClock CLOCK = new MovableClock();
  private static final AtomicInteger DELIVERED = new AtomicInteger();
  private static volatile CountDownLatch started;
  private static volatile boolean broken;

  private String database;

  @BeforeEach
  void aShopWithNoEvents() {
    database = TestDatabase.createEmpty();
    new Migrations().run(database, TestDatabase.MIGRATOR_PASSWORD);
    DELIVERED.set(0);
    started = new CountDownLatch(1);
    broken = false;
  }

  @Test
  void anEventThatFailedBeforeAStopIsDeliveredAfterTheNextStart() {
    broken = true;
    try (var shop = open()) {
      publishIn(shop);
      await().untilAsserted(() -> assertThat(status()).isEqualTo("FAILED"));
    }

    broken = false;
    CLOCK.advance(Duration.ofMinutes(1));
    try (var shop = open()) {
      await()
          .atMost(Duration.ofSeconds(20))
          .untilAsserted(() -> assertThat(status()).isEqualTo("COMPLETED"));
    }
    assertThat(DELIVERED).hasValue(1);
  }

  /** Otherwise every release would cut off some emails, and they would be minutes late. */
  @Test
  void aStopWaitsForAListenerThatIsRunning() throws Exception {
    try (var shop = open()) {
      publishIn(shop);
      assertThat(started.await(20, TimeUnit.SECONDS)).isTrue();
    }

    assertThat(DELIVERED).hasValue(1);
    assertThat(status()).isEqualTo("COMPLETED");
  }

  /** Spring pauses a program between two classes of tests, and then goes on with the same one. */
  @Test
  void afterAPauseListenersRunAsBefore() {
    try (var shop = open()) {
      shop.pause();
      shop.restart();
      publishIn(shop);
      await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> assertThat(DELIVERED).hasValue(1));
    }
  }

  private ConfigurableApplicationContext open() {
    return new SpringApplicationBuilder(PolluxKartApplication.class, Shop.class)
        .run(
            "--polluxkart.database.url=" + database,
            "--polluxkart.jobs.scheduled=true",
            "--server.port=0");
  }

  private static void publishIn(ConfigurableApplicationContext shop) {
    new TransactionTemplate(shop.getBean(PlatformTransactionManager.class))
        .executeWithoutResult(
            status ->
                shop.publishEvent(new SamplePlaced("order-1", new Money(100), CLOCK.instant())));
  }

  private String status() {
    return new JdbcTemplate(
            new DriverManagerDataSource(database, "pk_app", TestDatabase.APP_PASSWORD))
        .queryForObject("SELECT status FROM platform.event_publication", String.class);
  }

  static class SlowListener {

    @ApplicationModuleListener(id = "sample.slow")
    void on(SamplePlaced event) throws InterruptedException {
      started.countDown();
      if (broken) {
        throw new IllegalStateException("not now");
      }
      Thread.sleep(1500);
      DELIVERED.incrementAndGet();
    }
  }

  static class Shop {

    @Bean
    SlowListener slowListener() {
      return new SlowListener();
    }

    @Bean
    @Primary
    Clock movableClock() {
      return CLOCK;
    }
  }
}
