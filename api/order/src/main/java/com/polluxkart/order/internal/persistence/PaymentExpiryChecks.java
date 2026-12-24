package com.polluxkart.order.internal.persistence;

import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * When the job {@code payment_expiry} looks at each online order whose time to pay is over (#142). Each method is one
 * statement, which commits by itself: no lock outlives it, so the job asks Razorpay with nothing held.
 *
 * <p>An order is due while it waits for its payment, with its payment {@code AWAITING}, and was placed before the end
 * of its stock hold. Only an order paid online can be {@code AWAITING}.
 */
@Repository
public class PaymentExpiryChecks {

  private static final String DUE =
      """
      o.status = 'PENDING_PAYMENT' AND o.payment_status = 'AWAITING' AND o.placed_at < :placedBefore
      """;

  private final JdbcClient database;

  PaymentExpiryChecks(JdbcClient database) {
    this.database = database;
  }

  /**
   * Gives every due order that has none a row, to be looked at first. Two runs at once write each row once.
   *
   * @return how many orders became due since the last run
   */
  public int addDue(Instant placedBefore) {
    return database
        .sql(
            """
            INSERT INTO orders.payment_expiry_checks (order_id, next_check_at)
            SELECT o.id, '-infinity' FROM orders.orders o
             WHERE %s
            ON CONFLICT (order_id) DO NOTHING
            """
                .formatted(DUE))
        .param("placedBefore", Timestamp.from(placedBefore))
        .update();
  }

  /** An order that a run took, and when it was placed (#143). */
  public record Claimed(OrderId order, Instant placedAt) {}

  /**
   * Takes one due order that nobody has taken and that no look of this run has left, until its lease ends: the one
   * never looked at first, then the one looked at longest ago, then the oldest. A row that another run is taking at
   * this moment is passed over, and one that it took meanwhile is read again and left.
   *
   * @param runStarted a look of this run leaves an order with a later moment, so no run takes an order twice
   * @return nothing when no order is left for this run
   */
  public Optional<Claimed> claim(Instant placedBefore, Instant runStarted, Instant leaseEnds) {
    return database
        .sql(
            """
            UPDATE orders.payment_expiry_checks taken SET next_check_at = :leaseEnds
              FROM orders.orders placed
             WHERE placed.id = taken.order_id
               AND taken.order_id = (
                   SELECT c.order_id FROM orders.payment_expiry_checks c JOIN orders.orders o ON o.id = c.order_id
                    WHERE %s AND c.next_check_at <= :runStarted
                    ORDER BY c.next_check_at, o.placed_at, o.id
                    LIMIT 1
                      FOR UPDATE OF c SKIP LOCKED)
            RETURNING taken.order_id, placed.placed_at
            """
                .formatted(DUE))
        .param("placedBefore", Timestamp.from(placedBefore))
        .param("runStarted", Timestamp.from(runStarted))
        .param("leaseEnds", Timestamp.from(leaseEnds))
        .query(
            (row, number) ->
                new Claimed(
                    new OrderId(row.getObject("order_id", UUID.class)), row.getTimestamp("placed_at").toInstant()))
        .optional();
  }

  /** The order is looked at again by the first run that begins at this moment or later. */
  public void checkAgainAt(OrderId order, Instant at) {
    database
        .sql("UPDATE orders.payment_expiry_checks SET next_check_at = :at WHERE order_id = :order")
        .param("order", order.value())
        .param("at", Timestamp.from(at))
        .update();
  }

  /** The order is never looked at again: its money was taken, and it cannot be confirmed (#144). */
  public void neverAgain(OrderId order) {
    database
        .sql("UPDATE orders.payment_expiry_checks SET next_check_at = 'infinity' WHERE order_id = :order")
        .param("order", order.value())
        .update();
  }
}
