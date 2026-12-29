package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Since #401 a return is accepted only with what an admin found of each line of the order, and an order in cash only
 * with its cash collected and then owed, which the database checks when the transaction of the move to RETURNED ends.
 * Tests that only need an order at RETURNED write those rows here, in the transaction of the move, with every unit back
 * on sale, without a credit note, stock or a refund. The tests of accepting a return use the admin's address ({@code
 * ReturnAcceptTest}).
 */
public final class ReturnedRows {

  private ReturnedRows() {}

  /**
   * Before the move: the cash of an order in cash recorded by this admin, as #150 records it. Nothing for an order paid
   * online, or one whose cash is recorded already.
   */
  public static void collect(JdbcTemplate database, OrderId order, UUID admin) {
    int recorded =
        database.update(
            """
            INSERT INTO orders.cash_collections (order_id, collection_key, collected_by, collected_at)
            SELECT id, gen_random_uuid(), ?, ? FROM orders.orders
             WHERE id = ? AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_PENDING'
            """,
            admin,
            Timestamp.from(Instant.now()),
            order.value());
    if (recorded == 1) {
      database.update("UPDATE orders.orders SET payment_status = 'COD_COLLECTED' WHERE id = ?", order.value());
    }
  }

  /**
   * After the move, in its transaction: every unit of each line of the order came back, and the cash of an order in cash
   * is owed.
   */
  public static void write(JdbcTemplate database, OrderId order) {
    database.update(
        """
        INSERT INTO orders.returned_lines (order_id, position, units_back)
        SELECT order_id, position, quantity FROM orders.order_items WHERE order_id = ?
        """,
        order.value());
    database.update(
        """
        UPDATE orders.orders SET payment_status = 'REFUND_PENDING'
         WHERE id = ? AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_COLLECTED'
        """,
        order.value());
  }

  /**
   * The move to RETURNED through {@link OrderStates#move}, with its event, the cash of an order in cash recorded before
   * it by the move's admin, and the rows of what came back and the cash owed in its transaction: what a test of the
   * moves themselves walks, and nothing else.
   */
  public static Moved accept(OrderStates states, JdbcTemplate database, TransactionTemplate transaction, Move move) {
    UUID admin = Objects.requireNonNull(move.by().user(), "an admin accepts a return").value();
    return transaction.execute(
        status -> {
          collect(database, move.order(), admin);
          Moved moved = states.move(move);
          write(database, move.order());
          return moved;
        });
  }
}
