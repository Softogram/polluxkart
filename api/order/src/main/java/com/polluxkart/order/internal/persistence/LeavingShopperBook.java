package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.shared.UserId;
import java.time.Duration;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The promise that no order of a shopper begins while they delete their account (#167). */
@Repository
public class LeavingShopperBook {

  /** @param refundRuns whether a refund of the order was heard of and is not processed */
  public record Standing(String number, OrderStatus status, PaymentStatus payment, boolean refundRuns) {}

  private final JdbcClient database;

  LeavingShopperBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * Holds the shopper's row until the transaction ends, after every order of theirs that is being saved. The time is
   * the database's own, because its trigger compares with that.
   */
  public void close(UserId shopper, Duration atLeast) {
    database
        .sql(
            """
            INSERT INTO orders.leaving_shoppers AS known (user_id, closed_until)
            VALUES (:user, clock_timestamp() + make_interval(secs => :seconds))
            ON CONFLICT (user_id) DO UPDATE SET closed_until = greatest(known.closed_until, excluded.closed_until)
            """)
        .param("user", shopper.value())
        .param("seconds", atLeast.toSeconds())
        .update();
  }

  /** Every order of the shopper, the newest first. */
  public List<Standing> ordersOf(UserId shopper) {
    return database
        .sql(
            """
            SELECT o.number, o.status, o.payment_status,
                   EXISTS (SELECT 1 FROM orders.refunds_heard r
                            WHERE r.order_id = o.id AND r.processed_at IS NULL) AS refund_runs
              FROM orders.orders o
             WHERE o.user_id = :user
             ORDER BY o.placed_at DESC, o.id DESC
            """)
        .param("user", shopper.value())
        .query(
            (row, number) ->
                new Standing(
                    row.getString("number"),
                    OrderStatus.valueOf(row.getString("status")),
                    PaymentStatus.valueOf(row.getString("payment_status")),
                    row.getBoolean("refund_runs")))
        .list();
  }
}
