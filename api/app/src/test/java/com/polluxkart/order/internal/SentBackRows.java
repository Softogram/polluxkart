package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Since #152 an order comes back only with what an admin found of each of its lines, which the database checks when
 * the transaction of the move to RTO ends. Tests that only need an order at RTO write those rows here, in the
 * transaction of the move, with every unit back on sale, without a parcel, a credit note, stock or a refund. The tests
 * of the parcel that comes back use the admin's address ({@code SentBackTest}).
 */
public final class SentBackRows {

  private SentBackRows() {}

  /** Writes that every unit of each line of the order came back. Only after its move to RTO, in its transaction. */
  public static void write(JdbcTemplate database, OrderId order) {
    database.update(
        """
        INSERT INTO orders.sent_back_lines (order_id, position, units_back)
        SELECT order_id, position, quantity FROM orders.order_items WHERE order_id = ?
        """,
        order.value());
  }

  /**
   * The move to RTO through {@link OrderStates#move}, with its event, and the rows of what came back in its
   * transaction: what a test of the moves themselves walks, and nothing else.
   */
  public static Moved sendBack(OrderStates states, JdbcTemplate database, TransactionTemplate transaction, Move move) {
    return transaction.execute(
        status -> {
          Moved moved = states.move(move);
          write(database, move.order());
          return moved;
        });
  }
}
