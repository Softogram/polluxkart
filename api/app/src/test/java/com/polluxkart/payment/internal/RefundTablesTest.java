package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.IntegrationTest;
import com.polluxkart.TableOwner;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The rules that the database keeps for refunds (#145), as the running shop's role meets them: whatever a mistake in
 * the code tries, the refunds of an attempt never add up to more than it captured, a refund only moves on, what it is
 * never changes, and none is deleted. The ids are those of docs/design/test/issue-145-refunds.md.
 */
@IntegrationTest
class RefundTablesTest {

  private static final long AMOUNT = 100_000L;

  @Autowired private JdbcTemplate database;
  @Autowired private PlatformTransactionManager transactions;

  private UUID order;
  private UUID attempt;

  @BeforeEach
  void anAttemptIsCaptured() {
    order = UUID.randomUUID();
    database.update(
        "INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at) VALUES (?, ?, 'INR', now())",
        order,
        AMOUNT);
    attempt = begin(1);
    database.update(
        "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = ?, ended_at = now() WHERE id = ?",
        newId("order_"),
        attempt);
    database.update(
        "UPDATE payment.payments SET status = 'CAPTURED', razorpay_payment_id = ?, captured_at = now() WHERE id = ?",
        newId("pay_"),
        attempt);
  }

  /** T1: past what was captured, also with refunds that ended, and also two at once in two transactions. */
  @Test
  void theRefundsOfAnAttemptNeverAddUpToMoreThanItCaptured() throws Exception {
    UUID first = refund(60_000);
    assertRefused("refunds_within_the_capture", () -> refund(40_001));
    // One that failed gave nothing back, so its amount is free again.
    ended(first, "FAILED");
    UUID whole = refund(100_000);
    assertRefused("refunds_within_the_capture", () -> refund(100));
    // Pending and processed refunds count as well.
    moved(whole, "PENDING");
    assertRefused("refunds_within_the_capture", () -> refund(100));
    ended(whole, "PROCESSED");
    assertRefused("refunds_within_the_capture", () -> refund(100));

    // Each round a new attempt. Ten rounds, because two writers at once once deadlocked only now and then.
    var transaction = new TransactionTemplate(transactions);
    for (int round = 0; round < 10; round++) {
      anAttemptIsCaptured();
      var together = new CyclicBarrier(2);
      try (var threads = Executors.newFixedThreadPool(2)) {
        List<Future<Boolean>> tries =
            List.of(
                threads.submit(() -> inOwnTransaction(transaction, together, 70_000)),
                threads.submit(() -> inOwnTransaction(transaction, together, 70_000)));
        assertThat(tries.get(0).get() ^ tries.get(1).get()).as("exactly one of the two, round %d", round).isTrue();
      }
      assertThat(sumOf(attempt)).isEqualTo(70_000);
    }
  }

  /** T2: only a captured attempt has money to give back. */
  @ParameterizedTest
  @ValueSource(strings = {"CREATING", "CREATED", "AUTHORIZED"})
  void anAttemptThatIsNotCapturedHasNothingToGiveBack(String status) {
    attempt = begin(2);
    if (!status.equals("CREATING")) {
      database.update(
          "UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = ?, ended_at = now() WHERE id = ?",
          newId("order_"),
          attempt);
    }
    if (status.equals("AUTHORIZED")) {
      database.update(
          "UPDATE payment.payments SET status = 'AUTHORIZED', razorpay_payment_id = ? WHERE id = ?",
          newId("pay_"),
          attempt);
    }

    assertRefused("refunds_within_the_capture", () -> refund(100));
  }

  /** T3: a refund names its attempt's own order. */
  @Test
  void aRefundNamesItsAttemptsOrder() {
    assertRefused(
        "refunds_of_an_attempt",
        () ->
            database.update(
                """
                INSERT INTO payment.refunds
                       (payment_id, order_id, idempotency_key, amount_paise, currency, reason, status, requested_at,
                        next_check_at)
                VALUES (?, gen_random_uuid(), gen_random_uuid(), 100, 'INR', 'CANCELLED', 'REQUESTED', now(), now())
                """,
                attempt));
  }

  private static final Set<String> MOVES =
      Set.of(
          "REQUESTED PENDING",
          "REQUESTED PROCESSED",
          "REQUESTED FAILED",
          "REQUESTED REFUSED",
          "PENDING PROCESSED",
          "PENDING FAILED");

  /** What each status holds, so that only the move itself can be refused. */
  private static final Map<String, String> HOLDS =
      Map.of(
          // A move back also writes what the status needs, so that only refunds_only_move_on can refuse it.
          "REQUESTED", "razorpay_refund_id = NULL, ended_at = NULL, next_check_at = now()",
          "PENDING", "razorpay_refund_id = coalesce(razorpay_refund_id, '%1$s'), ended_at = NULL, next_check_at = now()",
          "PROCESSED",
              "razorpay_refund_id = coalesce(razorpay_refund_id, '%1$s'), ended_at = now(), next_check_at = 'infinity'",
          "FAILED",
              "razorpay_refund_id = coalesce(razorpay_refund_id, '%1$s'), ended_at = now(), next_check_at = 'infinity'",
          "REFUSED", "ended_at = now(), next_check_at = 'infinity'");

  /** T4: of the 20 moves between two statuses, exactly the six of the design. */
  @Test
  void aRefundMovesOnlyAlongItsWays() {
    List<String> statuses = List.of("REQUESTED", "PENDING", "PROCESSED", "FAILED", "REFUSED");
    for (String from : statuses) {
      for (String to : statuses) {
        if (from.equals(to)) {
          continue;
        }
        UUID refund = refund(100);
        if (!from.equals("REQUESTED")) {
          moved(refund, from);
        }
        String move = "UPDATE payment.refunds SET status = '" + to + "', " + HOLDS.get(to).formatted(newId("rfnd_"));
        if (MOVES.contains(from + " " + to)) {
          database.update(move + " WHERE id = ?", refund);
          assertThat(statusOf(refund)).as(from + " to " + to).isEqualTo(to);
        } else {
          assertThatThrownBy(() -> database.update(move + " WHERE id = ?", refund))
              .as(from + " to " + to)
              .isInstanceOf(DataAccessException.class)
              .hasMessageContaining("refunds_only_move_on");
          assertThat(statusOf(refund)).isEqualTo(from);
        }
      }
    }
  }

  /** T5: what a refund is never changes, and Razorpay's id stays once it is known. */
  @Test
  void whatARefundIsNeverChanges() {
    UUID refund = refund(100);
    moved(refund, "PENDING");
    String where = " WHERE id = '" + refund + "'";

    assertThat(TableOwner.tries("UPDATE payment.refunds SET next_check_at = now()" + where)).isEmpty();
    for (String change :
        List.of(
            "amount_paise = 200",
            "idempotency_key = gen_random_uuid()",
            "reason = 'RETURNED'",
            "payment_id = gen_random_uuid()",
            "requested_at = now() - interval '1 day'",
            "razorpay_refund_id = '" + newId("rfnd_") + "'")) {
      assertThat(TableOwner.tries("UPDATE payment.refunds SET " + change + where)).as(change).contains("refunds_only_move_on");
    }
    for (String column : List.of("amount_paise", "idempotency_key", "reason", "payment_id", "requested_at")) {
      assertRefused(
          "permission denied", () -> database.update("UPDATE payment.refunds SET " + column + " = " + column + where));
    }
  }

  /** T6: the shop's role forgets no refund. */
  @Test
  void theShopsRoleDeletesNoRefund() {
    UUID refund = refund(100);

    assertRefused("permission denied", () -> database.update("DELETE FROM payment.refunds WHERE id = ?", refund));
  }

  /** T7: at least ₹1, in rupees, once per key of an attempt, with Razorpay's id of its form and once. */
  @Test
  void aRefundIsOfItsForm() {
    assertRefused("refunds_amount_range", () -> refund(99));
    assertRefused(
        "refunds_currency_inr",
        () ->
            database.update(
                """
                INSERT INTO payment.refunds
                       (payment_id, order_id, idempotency_key, amount_paise, currency, reason, status, requested_at,
                        next_check_at)
                VALUES (?, ?, gen_random_uuid(), 100, 'USD', 'CANCELLED', 'REQUESTED', now(), now())
                """,
                attempt,
                order));
    UUID key = UUID.randomUUID();
    refundWithKey(100, key);
    assertRefused("refunds_key_once", () -> refundWithKey(100, key));
    UUID refund = refund(100);
    assertRefused(
        "refunds_razorpay_form",
        () ->
            database.update(
                "UPDATE payment.refunds SET status = 'PENDING', razorpay_refund_id = 'rfnd_short' WHERE id = ?",
                refund));
    String taken = newId("rfnd_");
    database.update("UPDATE payment.refunds SET status = 'PENDING', razorpay_refund_id = ? WHERE id = ?", taken, refund);
    UUID another = refund(100);
    assertRefused(
        "refunds_razorpay_once",
        () ->
            database.update(
                "UPDATE payment.refunds SET status = 'PENDING', razorpay_refund_id = ? WHERE id = ?", taken, another));
  }

  // ------------------------------------------------------------------------------------------------ helpers

  private boolean inOwnTransaction(TransactionTemplate transaction, CyclicBarrier together, long paise) {
    try {
      transaction.executeWithoutResult(
          status -> {
            try {
              together.await();
            } catch (Exception interrupted) {
              throw new IllegalStateException(interrupted);
            }
            refund(paise);
          });
      return true;
    } catch (DataAccessException refused) {
      assertThat(refused).hasMessageContaining("refunds_within_the_capture");
      return false;
    }
  }

  private UUID refund(long paise) {
    return refundWithKey(paise, UUID.randomUUID());
  }

  private UUID refundWithKey(long paise, UUID key) {
    return database.queryForObject(
        """
        INSERT INTO payment.refunds
               (payment_id, order_id, idempotency_key, amount_paise, currency, reason, status, requested_at,
                next_check_at)
        VALUES (?, ?, ?, ?, 'INR', 'CANCELLED', 'REQUESTED', now(), now())
        RETURNING id
        """,
        UUID.class,
        attempt,
        order,
        key,
        paise);
  }

  private void moved(UUID refund, String to) {
    if (!to.equals("PENDING") && !to.equals("REFUSED")) {
      moved(refund, "PENDING");
    }
    database.update(
        "UPDATE payment.refunds SET status = '" + to + "', " + HOLDS.get(to).formatted(newId("rfnd_")) + " WHERE id = ?",
        refund);
  }

  private void ended(UUID refund, String status) {
    if (statusOf(refund).equals("REQUESTED")) {
      moved(refund, "PENDING");
    }
    database.update(
        "UPDATE payment.refunds SET status = ?, ended_at = now(), next_check_at = 'infinity' WHERE id = ?",
        status,
        refund);
  }

  private String statusOf(UUID refund) {
    return database.queryForObject("SELECT status FROM payment.refunds WHERE id = ?", String.class, refund);
  }

  private long sumOf(UUID payment) {
    return database.queryForObject(
        "SELECT coalesce(sum(amount_paise), 0) FROM payment.refunds WHERE payment_id = ?", Long.class, payment);
  }

  /** An id as Razorpay writes them, new each time: the tests of this class share one database. */
  private static String newId(String prefix) {
    return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 14);
  }

  private UUID begin(int number) {
    return database.queryForObject(
        """
        INSERT INTO payment.payments (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
        VALUES (?, ?, gen_random_uuid(), ?, 'INR', 'CREATING', ?) RETURNING id
        """,
        UUID.class,
        order,
        number,
        AMOUNT,
        Timestamp.from(Instant.now()));
  }

  private static void assertRefused(String rule, Runnable change) {
    assertThatThrownBy(change::run).isInstanceOf(DataAccessException.class).hasMessageContaining(rule);
  }
}
