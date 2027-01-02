package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.ReturnAsked;
import com.polluxkart.order.internal.ReturnReason;
import com.polluxkart.shared.OrderId;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Returns asked for (#151): the reason of each move to RETURN_REQUESTED, one row of orders.return_requests written in
 * the move's transaction, which the database refuses to change or delete; and what the return window and the emails
 * read of an order's history. The design: docs/design/low-level/issue-151-returns.md.
 */
@Repository
public class ReturnRequests {

  private final JdbcClient database;

  ReturnRequests(JdbcClient database) {
    this.database = database;
  }

  /**
   * The day on which the order was delivered: the day of India that the admin gave with its move from SHIPPED to
   * DELIVERED (#455), not the moment of that move, which may come days later. A declined return moves it to DELIVERED
   * again, and that move is not its delivery. Nothing for an order that was never delivered. The row never changes
   * once written, so this takes no lock.
   */
  public Optional<LocalDate> deliveredOn(OrderId order) {
    return database
        .sql(
            """
            SELECT delivered_on FROM orders.order_status_history
             WHERE order_id = :order AND from_status = 'SHIPPED' AND to_status = 'DELIVERED'
            """)
        .param("order", order.value())
        .query((row, number) -> row.getObject("delivered_on", LocalDate.class))
        .optional();
  }

  /** Whether a move of this order came with this key already, so that a repeat is answered as the first was. */
  public boolean keyUsed(OrderId order, UUID key) {
    return database
        .sql("SELECT 1 FROM orders.order_status_history WHERE order_id = :order AND move_key = :key")
        .param("order", order.value())
        .param("key", key)
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  /**
   * The reason of this move to RETURN_REQUESTED. Only in the transaction of the move, after {@link #reasonOf} found
   * nothing: the order's row is held by the move until the transaction ends.
   */
  public void write(UUID move, OrderId order, ReturnReason reason) {
    database
        .sql("INSERT INTO orders.return_requests (move_id, order_id, reason) VALUES (:move, :order, :reason)")
        .param("move", move)
        .param("order", order.value())
        .param("reason", reason.name())
        .update();
  }

  /** The reason of this move, or nothing before it is written. */
  public Optional<ReturnReason> reasonOf(UUID move) {
    return database
        .sql("SELECT reason FROM orders.return_requests WHERE move_id = :move")
        .param("move", move)
        .query(String.class)
        .optional()
        .map(ReturnReason::valueOf);
  }

  /**
   * The return asked for that the order waits for: its newest move to RETURN_REQUESTED, while the order is still
   * there. Nothing for an order at any other status.
   */
  public Optional<ReturnAsked> waitingOf(OrderId order) {
    return database
        .sql(
            """
            SELECT r.move_id, r.reason, h.at
              FROM orders.orders o
              JOIN orders.order_status_history h ON h.order_id = o.id AND h.to_status = 'RETURN_REQUESTED'
              JOIN orders.return_requests r ON r.move_id = h.id
             WHERE o.id = :order AND o.status = 'RETURN_REQUESTED'
             ORDER BY h.at DESC, h.id DESC
             LIMIT 1
            """)
        .param("order", order.value())
        .query(
            (row, number) ->
                new ReturnAsked(
                    row.getObject("move_id", UUID.class),
                    ReturnReason.valueOf(row.getString("reason")),
                    row.getTimestamp("at").toInstant()))
        .optional();
  }

  /** The note of a move of the history, which a declined return's shopper reads. Null for a move without one. */
  public @Nullable String noteOf(UUID move) {
    return database
        .sql("SELECT note FROM orders.order_status_history WHERE id = :move")
        .param("move", move)
        .query((row, number) -> row.getString("note"))
        .list()
        .stream()
        .filter(Objects::nonNull)
        .findFirst()
        .orElse(null);
  }
}
