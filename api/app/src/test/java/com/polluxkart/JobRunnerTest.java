package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.JsonNode;

/** Runs made-up jobs against a real database, where the lock is. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class JobRunnerTest {

  @Autowired private JdbcTemplate database;
  private JobRunner runner;

  @BeforeEach
  void startAServer() {
    database.update("DELETE FROM platform.shedlock");
    runner = anotherServer(database);
  }

  @Test
  void aRunThatWorkedLeavesOneLine(CapturedOutput output) {
    runner.run(
        new TestJob(
            "expiry",
            () -> {
              LoggerFactory.getLogger("shop").info("looking");
              return 3;
            }));

    assertThat(Logs.ofJob(output, "expiry"))
        .as("what the job itself writes can be found by its name too")
        .extracting(line -> line.path("message").asString())
        .containsExactly("looking", "job succeeded");
    JsonNode line = Logs.ofJob(output, "expiry").getLast();
    assertThat(line.path("level").asString()).isEqualTo("INFO");
    assertThat(line.path("event").asString()).isEqualTo("job_succeeded");
    assertThat(line.path("count").asInt()).isEqualTo(3);
    assertThat(line.path("durationMs").isIntegralNumber()).isTrue();
  }

  @Test
  void aFailureLeavesOneErrorAndTheNextRunTriesAgain(CapturedOutput output) {
    var runs = new AtomicInteger();
    var job =
        new TestJob(
            "expiry",
            () -> {
              if (runs.incrementAndGet() == 1) {
                throw new IllegalStateException("stock row is gone");
              }
              return 1;
            });

    runner.run(job);
    assertThat(Logs.ofJob(output, "expiry"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("level").asString()).isEqualTo("ERROR");
              assertThat(line.path("event").asString()).isEqualTo("job_failed");
              assertThat(line.path("stack_trace").asString()).contains("stock row is gone");
            });

    runner.run(job);
    assertThat(runs).hasValue(2);
    assertThat(Logs.ofJob(output, "expiry").getLast().path("event").asString())
        .isEqualTo("job_succeeded");
  }

  @Test
  void twoServersNeverRunOneJobAtTheSameTime() throws Exception {
    var servers = List.of(anotherServer(database), anotherServer(database));
    var running = new AtomicInteger();
    var runs = new AtomicInteger();
    var together = new AtomicInteger();
    for (int round = 0; round < 20; round++) {
      var start = new CyclicBarrier(2);
      var otherGaveUp = new CountDownLatch(1);
      var job =
          new TestJob(
              "expiry",
              () -> {
                runs.incrementAndGet();
                if (running.incrementAndGet() > 1) {
                  together.incrementAndGet();
                }
                // Goes on until the other server has tried as well.
                await(otherGaveUp);
                running.decrementAndGet();
                return 0;
              });
      try (var both = Executors.newFixedThreadPool(2)) {
        for (JobRunner server : servers) {
          both.submit(
              () -> {
                start.await();
                server.run(job);
                otherGaveUp.countDown();
                return null;
              });
        }
      }
    }

    assertThat(together).hasValue(0);
    assertThat(runs).as("once in each round").hasValue(20);
  }

  @Test
  void twoDifferentJobsDoNotWaitForEachOther() {
    var runs = new AtomicInteger();

    runner.run(
        new TestJob(
            "expiry",
            () -> {
              runner.run(new TestJob("emails", runs::incrementAndGet));
              return runs.incrementAndGet();
            }));

    assertThat(runs).hasValue(2);
  }

  /** A server that loses its power never gives the job back. */
  @ParameterizedTest
  @CsvSource({"-1 day, 1", "+1 day, 0"})
  void aDeadServerBlocksAJobOnlyForATime(String until, int runs, CapturedOutput output) {
    database.update(
        "INSERT INTO platform.shedlock VALUES ('expiry', now() + ?::interval, now(), 'dead server')",
        until);
    var ran = new AtomicInteger();

    runner.run(new TestJob("expiry", ran::incrementAndGet));

    assertThat(ran).hasValue(runs);
    assertThat(Logs.ofJob(output, "expiry")).hasSize(runs);
  }

  @Test
  void aDatabaseThatIsDownIsAFailureLikeAnyOther(CapturedOutput output) {
    var nowhere =
        new JdbcTemplate(new DriverManagerDataSource("jdbc:postgresql://127.0.0.1:1/polluxkart"));
    var ran = new AtomicInteger();

    anotherServer(nowhere).run(new TestJob("expiry", ran::incrementAndGet));

    assertThat(ran).as("without the lock it is not safe to start").hasValue(0);
    assertThat(Logs.ofJob(output, "expiry"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("event").asString()).isEqualTo("job_failed");
              assertThat(line.path("stack_trace").asString()).contains("Connection to 127.0.0.1:1");
            });
  }

  @Test
  void refusesAJobThatCannotWork() {
    var expiry = new TestJob("expiry", () -> 0);

    assertRefused(List.of(expiry, expiry), "two jobs are called expiry");
    assertRefused(List.of(new TestJob("Expiry-Job", () -> 0)), "small_letters_with_underscores");
    assertRefused(List.of(new TestJob("expiry", Duration.ZERO, () -> 0)), "every");
  }

  private void assertRefused(List<Job> jobs, String reason) {
    assertThatThrownBy(() -> new JobRunner(jobs, database, Clock.systemUTC()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(reason);
  }

  private static JobRunner anotherServer(JdbcTemplate database) {
    return new JobRunner(List.of(), database, Clock.systemUTC());
  }

  private static void await(CountDownLatch latch) {
    try {
      assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
