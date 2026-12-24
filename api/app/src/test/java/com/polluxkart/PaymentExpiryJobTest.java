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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * The job of payments that run out (#142) in the running shop, with the shop's own clock, run the way the schedule
 * runs it. The order is written straight into the database, placed two hours ago, because that clock cannot be moved.
 * The ids are those of docs/design/test/issue-142-payment-expiry-job.md.
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class PaymentExpiryJobTest {

  @Autowired private List<Job> jobs;
  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  /** J1: its name, which alarms look for, and its times. */
  @Test
  void theShopLooksEveryMinute() {
    Job expiry = expiry();

    assertThat(expiry.every()).isEqualTo(Duration.ofMinutes(1));
    assertThat(expiry.atMost()).isEqualTo(Duration.ofMinutes(5));
  }

  /** J2: a run cancels an old unpaid order, and says how many, without naming anybody. */
  @Test
  void aRunCancelsAnOldUnpaidOrderAndSaysHowManyWithoutNamingAnyone(CapturedOutput output) {
    UUID shopper = UUID.randomUUID();
    UUID order = placedTwoHoursAgo(shopper);

    new JobRunner(List.of(), database, Clock.systemUTC()).run(expiry());

    assertThat(
            database.queryForObject(
                "SELECT status || ' ' || payment_status FROM orders.orders WHERE id = ?", String.class, order))
        .isEqualTo("CANCELLED FAILED");
    List<JsonNode> lines = Logs.ofJob(output, "payment_expiry");
    JsonNode expired =
        lines.stream()
            .filter(line -> line.path("event").asString("").equals("payments_expired"))
            .findFirst()
            .orElseThrow();
    assertThat(expired.path("level").asString()).isEqualTo("INFO");
    // Earlier tests may have left old orders that wait, which this run cancels as well.
    assertThat(expired.path("cancelled").asInt()).isPositive();
    JsonNode succeeded = lines.getLast();
    assertThat(succeeded.path("event").asString()).isEqualTo("job_succeeded");
    assertThat(succeeded.path("count").asInt())
        .isEqualTo(expired.path("cancelled").asInt() + expired.path("confirmed").asInt());
    Logs.assertNeverMention(output.getAll(), shopper.toString(), "Priya Sharma", "9876543210", "Lotus Apartments");
  }

  /** J3: a run that finds nothing says only that it ran. */
  @Test
  void aRunThatFindsNothingSaysNothingButThatItRan(CapturedOutput output) {
    var runner = new JobRunner(List.of(), database, Clock.systemUTC());
    runner.run(expiry());
    int before = Logs.ofJob(output, "payment_expiry").size();

    runner.run(expiry());

    List<JsonNode> all = Logs.ofJob(output, "payment_expiry");
    assertThat(all.subList(before, all.size()))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.path("event").asString()).isEqualTo("job_succeeded");
              assertThat(line.path("count").asInt()).isZero();
            });
  }

  private Job expiry() {
    return jobs.stream().filter(job -> job.name().equals("payment_expiry")).findFirst().orElseThrow();
  }

  /**
   * An online order of one phone that waits for its payment, as placing writes it in one transaction, with a
   * reservation that inventory does not know.
   */
  private UUID placedTwoHoursAgo(UUID shopper) {
    UUID order = UUID.randomUUID();
    new TransactionTemplate(transactions).executeWithoutResult(open -> write(order, shopper));
    return order;
  }

  private void write(UUID order, UUID shopper) {
    database.update(
        """
        INSERT INTO orders.orders (
            id, number, user_id, status, payment_method, payment_status, reservation_id, units,
            goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
            delivery_sgst_paise, delivery_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise,
            igst_paise, supply, place_of_supply, shop_state, deliver_to, phone, line1, city, state,
            pincode, district, fewest_days, most_days, placed_at)
        VALUES (?, 'PK2612-' || lpad(nextval('orders.order_numbers')::text, 5, '0'), ?, 'PENDING_PAYMENT', 'ONLINE',
                'AWAITING', gen_random_uuid(), 1, 2999900, 0, 0, 0, 0, 0, 0, 2999900, 2542288, 228806, 228806, 0,
                'WITHIN_STATE', 'UTTAR_PRADESH', 'UTTAR_PRADESH', 'Priya Sharma', '9876543210',
                'Flat 4B, Lotus Apartments', 'Lucknow', 'UTTAR_PRADESH', '226001', 'Lucknow', 2, 4,
                now() - interval '2 hours')
        """,
        order,
        shopper);
    database.update(
        """
        INSERT INTO orders.order_items (
            order_id, position, sku_id, slug, name, brand, choices, hsn_code, gst_rate_bps, mrp_paise,
            unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
            igst_paise)
        VALUES (?, 1, gen_random_uuid(), 'galaxy-a56', 'Galaxy A56', 'Samsung', 'Black', '8517', 1800,
                3499900, 2999900, 1, 2999900, 0, 2542288, 228806, 228806, 0)
        """,
        order);
    database.update(
        """
        INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
        VALUES (?, NULL, 'PENDING_PAYMENT', 'SHOPPER', ?, now() - interval '2 hours')
        """,
        order,
        shopper);
  }
}
