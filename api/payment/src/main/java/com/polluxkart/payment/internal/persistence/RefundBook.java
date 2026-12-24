package com.polluxkart.payment.internal.persistence;

import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.shared.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The refunds of captured attempts (#145). A refund only moves on: from {@code REQUESTED} to {@code PENDING}, {@code
 * PROCESSED}, {@code FAILED} or {@code REFUSED}, and from {@code PENDING} to {@code PROCESSED} or {@code FAILED}. Each
 * change here names the statuses that it may start from, so of two at once only one is made. The database refuses
 * every other change, and refunds of more than was captured.
 */
@Repository
public class RefundBook {

  /**
   * One refund, as it is kept, with what the shop knows of its attempt.
   *
   * @param attempt the attempt's number, from 1
   * @param razorpayPaymentId the attempt's payment at Razorpay, whose money goes back
   * @param nextCheckAt when the job looks at it next; the end of time once it ended
   */
  public record Refund(
      UUID id,
      UUID paymentId,
      UUID orderId,
      UUID key,
      Money amount,
      RefundReason reason,
      RefundStatus status,
      @Nullable String razorpayRefundId,
      Instant requestedAt,
      @Nullable Instant endedAt,
      Instant nextCheckAt,
      int attempt,
      String razorpayPaymentId) {}

  /** A captured attempt, held until the transaction ends. */
  public record Captured(UUID id, UUID orderId, int attempt, Money amount, String razorpayPaymentId) {}

  private static final String COLUMNS =
      """
      SELECT r.id, r.payment_id, r.order_id, r.idempotency_key, r.amount_paise, r.reason, r.status,
             r.razorpay_refund_id, r.requested_at, r.ended_at, r.next_check_at, p.attempt, p.razorpay_payment_id
        FROM payment.refunds r JOIN payment.payments p ON p.id = r.payment_id
      """;

  private final JdbcClient database;

  RefundBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * The attempt, when it is this order's and captured, held until the transaction ends: every refund of one attempt
   * passes this lock, so two at once are taken one after the other.
   */
  public Optional<Captured> holdCaptured(UUID payment, UUID order) {
    return database
        .sql(
            """
            SELECT id, order_id, attempt, amount_paise, razorpay_payment_id FROM payment.payments
             WHERE id = :payment AND order_id = :order AND status = 'CAPTURED'
               FOR UPDATE
            """)
        .param("payment", payment)
        .param("order", order)
        .query(
            (row, number) ->
                new Captured(
                    row.getObject("id", UUID.class),
                    row.getObject("order_id", UUID.class),
                    row.getInt("attempt"),
                    new Money(row.getLong("amount_paise")),
                    row.getString("razorpay_payment_id")))
        .optional();
  }

  public Optional<Refund> byKey(UUID payment, UUID key) {
    return database
        .sql(COLUMNS + " WHERE r.payment_id = :payment AND r.idempotency_key = :key")
        .param("payment", payment)
        .param("key", key)
        .query(RefundBook::refund)
        .optional();
  }

  public Refund byId(UUID id) {
    return database.sql(COLUMNS + " WHERE r.id = :id").param("id", id).query(RefundBook::refund).single();
  }

  /** The refund that Razorpay names so. */
  public Optional<Refund> byRazorpayId(String razorpayRefundId) {
    return database
        .sql(COLUMNS + " WHERE r.razorpay_refund_id = :refund")
        .param("refund", razorpayRefundId)
        .query(RefundBook::refund)
        .optional();
  }

  /**
   * The refund whose id Razorpay keeps as this receipt, of this payment of Razorpay's: how a refund whose answer never
   * came is found.
   */
  public Optional<Refund> byReceipt(UUID receipt, String razorpayPaymentId) {
    return database
        .sql(COLUMNS + " WHERE r.id = :receipt AND p.razorpay_payment_id = :payment")
        .param("receipt", receipt)
        .param("payment", razorpayPaymentId)
        .query(RefundBook::refund)
        .optional();
  }

  /** Every refund of an attempt, the oldest first. */
  public List<Refund> ofAttempt(UUID payment) {
    return database
        .sql(COLUMNS + " WHERE r.payment_id = :payment ORDER BY r.requested_at, r.id")
        .param("payment", payment)
        .query(RefundBook::refund)
        .list();
  }

  /** Every refund of these orders' attempts, the oldest first. */
  public List<Refund> ofOrders(List<UUID> orders) {
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(COLUMNS + " WHERE r.order_id IN (:orders) ORDER BY r.requested_at, r.id")
        .param("orders", orders)
        .query(RefundBook::refund)
        .list();
  }

  /**
   * Writes a new refund as {@code REQUESTED}, leased to the request that writes it until this moment. Only under the
   * hold of {@link #holdCaptured}.
   */
  public Refund add(
      Captured attempt, UUID key, Money amount, RefundReason reason, Instant now, Instant leaseEnds) {
    UUID id =
        database
            .sql(
                """
                INSERT INTO payment.refunds
                       (payment_id, order_id, idempotency_key, amount_paise, currency, reason, status, requested_at,
                        next_check_at)
                VALUES (:payment, :order, :key, :amount, 'INR', :reason, 'REQUESTED', :now, :lease)
                RETURNING id
                """)
            .param("payment", attempt.id())
            .param("order", attempt.orderId())
            .param("key", key)
            .param("amount", amount.paise())
            .param("reason", reason.name())
            .param("now", Timestamp.from(now))
            .param("lease", Timestamp.from(leaseEnds))
            .query(UUID.class)
            .single();
    return byId(id);
  }

  /**
   * Takes the refund that is due soonest, that nobody has taken and that no look of this run has left, until its lease
   * ends. A row that another run is taking at this moment is passed over.
   *
   * @param runStarted a look of this run leaves a refund with a later moment, so no run takes one twice
   * @return nothing when no refund is left for this run
   */
  public Optional<UUID> claim(Instant runStarted, Instant leaseEnds) {
    return database
        .sql(
            """
            UPDATE payment.refunds SET next_check_at = :leaseEnds
             WHERE id = (
                   SELECT id FROM payment.refunds
                    WHERE status IN ('REQUESTED', 'PENDING') AND next_check_at <= :runStarted
                    ORDER BY next_check_at, id
                    LIMIT 1
                      FOR UPDATE SKIP LOCKED)
            RETURNING id
            """)
        .param("runStarted", Timestamp.from(runStarted))
        .param("leaseEnds", Timestamp.from(leaseEnds))
        .query(UUID.class)
        .optional();
  }

  /**
   * Razorpay made it, and is sending the money. When the job looks next is its look's to say ({@link #lookAgainAt}).
   * False when it had moved on already.
   */
  public boolean pending(UUID id, String razorpayRefundId) {
    return database
            .sql(
                """
                UPDATE payment.refunds SET status = 'PENDING', razorpay_refund_id = :refund
                 WHERE id = :id AND status = 'REQUESTED'
                """)
            .param("id", id)
            .param("refund", razorpayRefundId)
            .update()
        == 1;
  }

  /** Razorpay sent the money. False when it was written before. */
  public boolean processed(UUID id, String razorpayRefundId, Instant at) {
    return ended(id, "PROCESSED", razorpayRefundId, at);
  }

  /** Razorpay says that it failed. False when it was written before. */
  public boolean failed(UUID id, String razorpayRefundId, Instant at) {
    return ended(id, "FAILED", razorpayRefundId, at);
  }

  private boolean ended(UUID id, String status, String razorpayRefundId, Instant at) {
    return database
            .sql(
                """
                UPDATE payment.refunds
                   SET status = :status, razorpay_refund_id = :refund, ended_at = :at, next_check_at = 'infinity'
                 WHERE id = :id AND status IN ('REQUESTED', 'PENDING')
                   AND (razorpay_refund_id IS NULL OR razorpay_refund_id = :refund)
                """)
            .param("id", id)
            .param("status", status)
            .param("refund", razorpayRefundId)
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }

  /** Razorpay refused to make it. False when it had moved on already. */
  public boolean refused(UUID id, Instant at) {
    return database
            .sql(
                """
                UPDATE payment.refunds SET status = 'REFUSED', ended_at = :at, next_check_at = 'infinity'
                 WHERE id = :id AND status = 'REQUESTED'
                """)
            .param("id", id)
            .param("at", Timestamp.from(at))
            .update()
        == 1;
  }

  /** When the job looks at an open refund next. */
  public void lookAgainAt(UUID id, Instant next) {
    database
        .sql(
            """
            UPDATE payment.refunds SET next_check_at = :next WHERE id = :id AND status IN ('REQUESTED', 'PENDING')
            """)
        .param("id", id)
        .param("next", Timestamp.from(next))
        .update();
  }

  /** The refunds that Razorpay has not processed although they were asked before this moment. */
  public int waitingSince(Instant before) {
    return database
        .sql(
            """
            SELECT count(*) FROM payment.refunds
             WHERE status IN ('REQUESTED', 'PENDING') AND requested_at < :before
            """)
        .param("before", Timestamp.from(before))
        .query(Integer.class)
        .single();
  }

  private static Refund refund(ResultSet row, int number) throws SQLException {
    Timestamp ended = row.getTimestamp("ended_at");
    return new Refund(
        row.getObject("id", UUID.class),
        row.getObject("payment_id", UUID.class),
        row.getObject("order_id", UUID.class),
        row.getObject("idempotency_key", UUID.class),
        new Money(row.getLong("amount_paise")),
        RefundReason.valueOf(row.getString("reason")),
        RefundStatus.valueOf(row.getString("status")),
        row.getString("razorpay_refund_id"),
        row.getTimestamp("requested_at").toInstant(),
        ended == null ? null : ended.toInstant(),
        // The end of time comes from PostgreSQL's driver as a moment millions of years ahead.
        row.getTimestamp("next_check_at").toInstant(),
        row.getInt("attempt"),
        row.getString("razorpay_payment_id"));
  }
}
