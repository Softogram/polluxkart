package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Since #403 a return is accepted with a replacement only with what an admin found of each line of the order, and with
 * the replacement and the reservation that holds its units, which the database checks when the transaction of the
 * move to REPLACEMENT_DUE ends; an order in cash only with its cash collected. Tests that only need an order at
 * REPLACEMENT_DUE write those rows here, in the transaction of the move, with every unit back and a made-up
 * reservation, without stock or an email. The tests of a replacement itself use the admin's address ({@code
 * ReplacementTest}).
 */
public final class ReplacedRows {

  private ReplacedRows() {}

  /**
   * After the move, in its transaction: every unit of each line of the order came back, and its replacement names the
   * move and a reservation that no other order has.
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
        INSERT INTO orders.replacements (order_id, move_id, reservation_id)
        SELECT order_id, id, gen_random_uuid() FROM orders.order_status_history
         WHERE order_id = ? AND to_status = 'REPLACEMENT_DUE'
        """,
        order.value());
  }

  /**
   * The move to REPLACEMENT_DUE through {@link OrderStates#move}, with its event, the cash of an order in cash recorded
   * before it by the move's admin, and the rows of what came back and the replacement in its transaction: what a test
   * of the moves themselves walks, and nothing else.
   */
  public static Moved replace(OrderStates states, JdbcTemplate database, TransactionTemplate transaction, Move move) {
    UUID admin = Objects.requireNonNull(move.by().user(), "an admin accepts a return").value();
    return transaction.execute(
        status -> {
          ReturnedRows.collect(database, move.order(), admin);
          Moved moved = states.move(move);
          write(database, move.order());
          return moved;
        });
  }
}
