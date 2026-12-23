package com.polluxkart.payment.internal.persistence;

import com.polluxkart.payment.api.AttemptStatus;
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
 * The attempts to pay orders, and the one amount of each order. An attempt starts {@code CREATING} and ends once, as
 * {@code CREATED} or {@code NOT_CREATED}: the database refuses every other change.
 */
@Repository
public class PaymentAttempts {

  /** One order's amount, and how many attempts it has. */
  public record Payable(UUID orderId, Money amount, int attempts) {}

  /** One attempt, as it is kept. */
  public record Attempt(
      UUID id,
      UUID orderId,
      int attempt,
      Money amount,
      String currency,
      AttemptStatus status,
      @Nullable String razorpayOrderId,
      @Nullable String failure,
      Instant startedAt) {}

  private static final String COLUMNS =
      "id, order_id, attempt, amount_paise, currency, status, razorpay_order_id, failure, started_at";

  private final JdbcClient database;

  PaymentAttempts(JdbcClient database) {
    this.database = database;
  }

  /**
   * The order's row, written the first time with this amount, and held until the transaction ends: so two attempts of
   * one order never take one number. An order that was asked about before keeps the amount it was first asked for.
   * Each unique rule of the table names the order, so any conflict means that its row is there: two first requests at
   * the same moment meet at either of them.
   */
  public Payable hold(UUID order, Money amount, Instant now) {
    database
        .sql(
            """
            INSERT INTO payment.payables (order_id, amount_paise, currency, first_asked_at)
            VALUES (:order, :amount, 'INR', :now)
            ON CONFLICT DO NOTHING
            """)
        .param("order", order)
        .param("amount", amount.paise())
        .param("now", Timestamp.from(now))
        .update();
    return database
        .sql("SELECT order_id, amount_paise, attempts FROM payment.payables WHERE order_id = :order FOR UPDATE")
        .param("order", order)
        .query(
            (row, number) ->
                new Payable(
                    row.getObject("order_id", UUID.class),
                    new Money(row.getLong("amount_paise")),
                    row.getInt("attempts")))
        .single();
  }

  public Optional<Attempt> byKey(UUID order, UUID key) {
    return database
        .sql("SELECT " + COLUMNS + " FROM payment.payments WHERE order_id = :order AND idempotency_key = :key")
        .param("order", order)
        .param("key", key)
        .query(PaymentAttempts::attempt)
        .optional();
  }

  public Attempt byId(UUID id) {
    return database
        .sql("SELECT " + COLUMNS + " FROM payment.payments WHERE id = :id")
        .param("id", id)
        .query(PaymentAttempts::attempt)
        .single();
  }

  /**
   * The order's next attempt, numbered after the ones it has. Only under the hold of {@link #hold}, which gives the
   * count.
   *
   * @return its id, which Razorpay keeps as the receipt
   */
  public UUID begin(Payable payable, UUID key, Instant now) {
    database
        .sql("UPDATE payment.payables SET attempts = attempts + 1 WHERE order_id = :order")
        .param("order", payable.orderId())
        .update();
    return database
        .sql(
            """
            INSERT INTO payment.payments
                   (order_id, attempt, idempotency_key, amount_paise, currency, status, started_at)
            VALUES (:order, :attempt, :key, :amount, 'INR', 'CREATING', :now)
            RETURNING id
            """)
        .param("order", payable.orderId())
        .param("attempt", payable.attempts() + 1)
        .param("key", key)
        .param("amount", payable.amount().paise())
        .param("now", Timestamp.from(now))
        .query(UUID.class)
        .single();
  }

  /** Razorpay created its order. Only while the attempt is still {@code CREATING}: false when a repeat closed it. */
  public boolean created(UUID id, String razorpayOrderId, Instant now) {
    return database
            .sql(
                """
                UPDATE payment.payments SET status = 'CREATED', razorpay_order_id = :razorpay, ended_at = :now
                 WHERE id = :id AND status = 'CREATING'
                """)
            .param("id", id)
            .param("razorpay", razorpayOrderId)
            .param("now", Timestamp.from(now))
            .update()
        == 1;
  }

  /** Razorpay did not create it. Only while the attempt is still {@code CREATING}. */
  public boolean notCreated(UUID id, String failure, Instant now) {
    return database
            .sql(
                """
                UPDATE payment.payments SET status = 'NOT_CREATED', failure = :failure, ended_at = :now
                 WHERE id = :id AND status = 'CREATING'
                """)
            .param("id", id)
            .param("failure", failure)
            .param("now", Timestamp.from(now))
            .update()
        == 1;
  }

  /** Every attempt of these orders, the oldest first. */
  public List<Attempt> of(List<UUID> orders) {
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql("SELECT " + COLUMNS + " FROM payment.payments WHERE order_id IN (:orders) ORDER BY started_at, id")
        .param("orders", orders)
        .query(PaymentAttempts::attempt)
        .list();
  }

  private static Attempt attempt(ResultSet row, int number) throws SQLException {
    return new Attempt(
        row.getObject("id", UUID.class),
        row.getObject("order_id", UUID.class),
        row.getInt("attempt"),
        new Money(row.getLong("amount_paise")),
        row.getString("currency"),
        AttemptStatus.valueOf(row.getString("status")),
        row.getString("razorpay_order_id"),
        row.getString("failure"),
        row.getTimestamp("started_at").toInstant());
  }
}
