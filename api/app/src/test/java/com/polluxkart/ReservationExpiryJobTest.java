package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The sweeper of the running shop, with its own clock, run the way the schedule runs it. The reservation is
 * written straight into the database with a hold that ended 90 minutes ago, because the shop's clock cannot
 * be moved.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class ReservationExpiryJobTest {

  @Autowired private List<Job> jobs;
  @Autowired private JdbcTemplate database;

  @Test
  void theShopLooksEveryMinute() {
    Job sweeper = sweeper();

    assertThat(sweeper.every()).isEqualTo(Duration.ofMinutes(1));
    assertThat(sweeper.atMost()).isEqualTo(Duration.ofMinutes(5));
  }

  @Test
  void theSweeperLooksOnlyAtAnIndexOfActiveReservations() {
    assertThat(
            database.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = 'inventory' AND indexname = ?",
                String.class,
                "stock_reservations_active_until"))
        .contains("(held_until)")
        .contains("WHERE (status = 'ACTIVE'::text)");
  }

  @Test
  void aRunGivesBackAnOldReservationAndSaysHowManyWithoutNamingAnyone(CapturedOutput output) {
    UUID sku = UUID.randomUUID();
    UUID order = UUID.randomUUID();
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, actor_id, idempotency_key)
        VALUES (?, 'RECEIPT', 4, gen_random_uuid(), gen_random_uuid())
        """,
        sku);
    UUID reservation =
        database.queryForObject(
            """
            INSERT INTO inventory.stock_reservations
                   (idempotency_key, order_id, status, hold_minutes, created_at, held_until)
            VALUES (gen_random_uuid(), ?, 'ACTIVE', 30, now() - interval '2 hours', now() - interval '90 minutes')
            RETURNING id
            """,
            UUID.class,
            order);
    database.update("INSERT INTO inventory.stock_reservation_lines VALUES (?, ?, 3)", reservation, sku);
    database.update(
        """
        INSERT INTO inventory.stock_movements (sku_id, reason, delta_on_hand, delta_reserved, order_id)
        VALUES (?, 'RESERVE', 0, 3, ?)
        """,
        sku,
        order);

    new JobRunner(List.of(), database, Clock.systemUTC()).run(sweeper());

    assertThat(
            database.queryForObject(
                "SELECT status FROM inventory.stock_reservations WHERE id = ?", String.class, reservation))
        .isEqualTo("RELEASED");
    assertThat(
            database.queryForObject(
                "SELECT on_hand || ' ' || reserved FROM inventory.stock WHERE sku_id = ?",
                String.class,
                sku))
        .isEqualTo("4 0");
    List<JsonNode> lines = Logs.ofJob(output, "reservation_expiry");
    JsonNode expired =
        lines.stream()
            .filter(line -> line.path("event").asString("").equals("reservations_expired"))
            .findFirst()
            .orElseThrow();
    assertThat(expired.path("level").asString()).isEqualTo("WARN");
    // Earlier tests may have left old active reservations too, which this run gives back as well.
    assertThat(expired.path("count").asInt()).isPositive();
    JsonNode succeeded = lines.getLast();
    assertThat(succeeded.path("event").asString()).isEqualTo("job_succeeded");
    assertThat(succeeded.path("count").asInt()).isEqualTo(expired.path("count").asInt());
    Logs.assertNeverMention(output.getAll(), reservation.toString(), order.toString());
  }

  @Test
  void aRunThatFindsNothingSaysNothingButThatItRan(CapturedOutput output) {
    var runner = new JobRunner(List.of(), database, Clock.systemUTC());
    runner.run(sweeper());
    int before = Logs.ofJob(output, "reservation_expiry").size();

    runner.run(sweeper());

    List<JsonNode> all = Logs.ofJob(output, "reservation_expiry");
    assertThat(all.subList(before, all.size()))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("event").asString()).isEqualTo("job_succeeded");
              assertThat(line.path("count").asInt()).isZero();
            });
  }

  private Job sweeper() {
    return jobs.stream().filter(job -> job.name().equals("reservation_expiry")).findFirst().orElseThrow();
  }
}
