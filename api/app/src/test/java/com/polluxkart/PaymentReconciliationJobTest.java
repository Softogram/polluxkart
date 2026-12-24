package com.polluxkart;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.payment.RazorpayStandIn;
import com.polluxkart.shared.Job;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The job of payments that hang (#143) in the running shop, with the shop's own clock, run the way the schedule runs
 * it. The attempt is written straight into the database, begun two hours ago, because that clock cannot be moved. The
 * ids are those of docs/design/test/issue-143-payment-reconciliation.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentReconciliationJobTest {

  private static final long AMOUNT = 2_999_900L;

  @Autowired private List<Job> jobs;
  @Autowired private JdbcTemplate database;

  /** J1: its name, which the alarm looks for, and its times. */
  @Test
  void theShopLooksEveryFiveMinutes() {
    Job reconciliation = reconciliation();

    assertThat(reconciliation.every()).isEqualTo(Duration.ofMinutes(5));
    assertThat(reconciliation.atMost()).isEqualTo(Duration.ofMinutes(5));
  }

  /** J2, J3: a run finds money that Razorpay holds and has not taken, and counts it; a second run asks nobody. */
  @Test
  void aRunCountsWhatIsStuckWithoutNamingAnyoneAndTheNextAsksNobody(CapturedOutput output) {
    UUID order = UUID.randomUUID();
    String razorpayOrder = RazorpayStandIn.order(AMOUNT).required("id").asString();
    RazorpayStandIn.pay(razorpayOrder, Map.of("outcome", "authorized"));
    UUID attempt = begunTwoHoursAgo(order, razorpayOrder);
    var runner = new JobRunner(List.of(), database, Clock.systemUTC());

    runner.run(reconciliation());

    assertThat(database.queryForObject("SELECT status FROM payment.payments WHERE id = ?", String.class, attempt))
        .isEqualTo("AUTHORIZED");
    List<JsonNode> lines = Logs.ofJob(output, "payment_reconciliation");
    JsonNode reconciled = only(lines, "payments_reconciled");
    assertThat(reconciled.path("level").asString()).isEqualTo("INFO");
    // Earlier tests may have left old attempts, which this run looks at as well.
    assertThat(reconciled.path("stuck").asInt()).isPositive();
    JsonNode stuck = only(lines, "payments_stuck");
    assertThat(stuck.path("level").asString()).isEqualTo("WARN");
    assertThat(stuck.path("count").asInt()).isPositive();
    JsonNode succeeded = lines.getLast();
    assertThat(succeeded.path("event").asString()).isEqualTo("job_succeeded");
    assertThat(succeeded.path("count").asInt())
        .isEqualTo(
            reconciled.path("captured").asInt() + reconciled.path("done").asInt() + reconciled.path("givenUp").asInt());
    Logs.assertNeverMention(output.getAll(), razorpayOrder, "Priya Sharma", "9876543210", "Lotus Apartments");
    int before = lines.size();

    runner.run(reconciliation());

    List<JsonNode> all = Logs.ofJob(output, "payment_reconciliation");
    assertThat(all.subList(before, all.size()))
        .extracting(line -> line.path("event").asString())
        .doesNotContain("payments_reconciled")
        .endsWith("job_succeeded");
  }

  private Job reconciliation() {
    return jobs.stream().filter(job -> job.name().equals("payment_reconciliation")).findFirst().orElseThrow();
  }

  private static JsonNode only(List<JsonNode> lines, String event) {
    List<JsonNode> found = lines.stream().filter(line -> line.path("event").asString("").equals(event)).toList();
    assertThat(found).as(event).hasSize(1);
    return found.getFirst();
  }

  /** The first attempt of an order, created at Razorpay as the shop writes it, begun two hours ago. */
  private UUID begunTwoHoursAgo(UUID order, String razorpayOrder) {
    database.update(
        """
        INSERT INTO payment.payables (order_id, amount_paise, currency, attempts, first_asked_at)
        VALUES (?, ?, 'INR', 1, now() - interval '2 hours')
        """,
        order,
        AMOUNT);
    return database.queryForObject(
        """
        INSERT INTO payment.payments (order_id, attempt, idempotency_key, amount_paise, currency, status,
                                      razorpay_order_id, started_at, ended_at)
        VALUES (?, 1, gen_random_uuid(), ?, 'INR', 'CREATED', ?, now() - interval '2 hours',
                now() - interval '2 hours')
        RETURNING id
        """,
        UUID.class,
        order,
        AMOUNT,
        razorpayOrder);
  }
}
