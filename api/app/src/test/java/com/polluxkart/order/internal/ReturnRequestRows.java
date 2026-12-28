package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Since #151 a return is asked for only with its reason, which the database checks when the transaction of the move
 * to RETURN_REQUESTED ends. Tests that only need an order at RETURN_REQUESTED write that row here, in the transaction
 * of the move, with the reason DAMAGED. The tests of returns themselves use the admin's address ({@code ReturnsTest}).
 */
public final class ReturnRequestRows {

  private ReturnRequestRows() {}

  /**
   * Writes DAMAGED as the reason of each move of the order to RETURN_REQUESTED that has none yet. Only after such a
   * move, in its transaction.
   */
  public static void write(JdbcTemplate database, OrderId order) {
    database.update(
        """
        INSERT INTO orders.return_requests (move_id, order_id, reason)
        SELECT h.id, h.order_id, 'DAMAGED' FROM orders.order_status_history h
         WHERE h.order_id = ? AND h.to_status = 'RETURN_REQUESTED'
           AND NOT EXISTS (SELECT 1 FROM orders.return_requests r WHERE r.move_id = h.id)
        """,
        order.value());
  }

  /**
   * The move to RETURN_REQUESTED through {@link OrderStates#move}, with its event, and its reason in its transaction:
   * what a test of the moves themselves walks, and nothing else.
   */
  public static Moved ask(OrderStates states, JdbcTemplate database, TransactionTemplate transaction, Move move) {
    return transaction.execute(
        status -> {
          Moved moved = states.move(move);
          write(database, move.order());
          return moved;
        });
  }
}
