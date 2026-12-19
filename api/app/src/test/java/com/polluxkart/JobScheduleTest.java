package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.polluxkart.shared.Job;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Starts the program with three quick jobs, and lets it run them by itself. */
class JobScheduleTest {

  private static final AtomicInteger FAILS = new AtomicInteger();
  private static final AtomicInteger SLOW = new AtomicInteger();
  private static final AtomicInteger AT_ONCE = new AtomicInteger();
  private static final AtomicBoolean OVERLAPPED = new AtomicBoolean();
  private static volatile CountDownLatch started;
  private static volatile boolean finished;

  private ConfigurableApplicationContext shop;
  private String database;

  @BeforeEach
  void openTheShop() {
    started = new CountDownLatch(1);
    finished = false;
    database = TestDatabase.createEmpty();
    new Migrations().run(database, TestDatabase.MIGRATOR_PASSWORD);
    shop =
        new SpringApplicationBuilder(PolluxKartApplication.class, QuickJobs.class)
            .run(
                "--polluxkart.database.url=" + database,
                "--polluxkart.jobs.scheduled=true",
                "--server.port=0");
  }

  @AfterEach
  void closeTheShop() {
    shop.close();
  }

  @Test
  void runsEachJobAgainAndAgain() {
    await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(
            () -> {
              assertThat(FAILS).as("a job that fails every time").hasValueGreaterThan(5);
              assertThat(SLOW).as("a job slower than its interval").hasValueGreaterThan(2);
            });
    assertThat(OVERLAPPED).as("two runs of the slow job at once").isFalse();
  }

  /** Cut off in the middle, a job would stay locked until its time is up, after every release. */
  @Test
  void aStopWaitsForTheJobThatIsRunning() throws Exception {
    assertThat(started.await(20, TimeUnit.SECONDS)).isTrue();

    shop.close();

    assertThat(finished).isTrue();
    var locks =
        new JdbcTemplate(
            new DriverManagerDataSource(
                database, "pk_app", TestDatabase.APP_PASSWORD));
    assertThat(
            locks.queryForObject(
                "SELECT count(*) FROM platform.shedlock WHERE lock_until > now() + interval '1 minute'",
                Integer.class))
        .isZero();
  }

  static class QuickJobs {

    @Bean
    Job fails() {
      return new TestJob(
          "fails",
          Duration.ofMillis(50),
          () -> {
            throw new IllegalStateException("again " + FAILS.incrementAndGet());
          });
    }

    @Bean
    Job slow() {
      return new TestJob(
          "slow",
          Duration.ofMillis(50),
          () -> {
            if (AT_ONCE.incrementAndGet() > 1) {
              OVERLAPPED.set(true);
            }
            sleep(200);
            AT_ONCE.decrementAndGet();
            return SLOW.incrementAndGet();
          });
    }

    @Bean
    Job lasting() {
      return new TestJob(
          "long",
          Duration.ofMinutes(1),
          () -> {
            started.countDown();
            sleep(1500);
            finished = true;
            return 1;
          });
    }
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("cut off", e);
    }
  }
}
