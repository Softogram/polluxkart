package com.polluxkart.order.internal.persistence;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.OrderId;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Returns accepted with a replacement of the same item (#403): one row of orders.replacements for each order, written
 * once in the transaction of its move to REPLACEMENT_DUE, with the reservation in inventory that holds the
 * replacement's units. The database refuses to change or delete it.
 */
@Repository
public class Replacements {

  /**
   * The replacement of one order.
   *
   * @param move the order's move to REPLACEMENT_DUE
   * @param reservation the reservation that holds its units, never the one whose parcel left
   */
  public record Replacement(UUID move, ReservationId reservation) {}

  private final JdbcClient database;

  Replacements(JdbcClient database) {
    this.database = database;
  }

  /** The replacement of the order, or nothing for an order whose return was not accepted with one. */
  public Optional<Replacement> of(OrderId order) {
    return database
        .sql("SELECT move_id, reservation_id FROM orders.replacements WHERE order_id = :order")
        .param("order", order.value())
        .query(
            (row, number) ->
                new Replacement(
                    row.getObject("move_id", UUID.class),
                    new ReservationId(row.getObject("reservation_id", UUID.class))))
        .optional();
  }

  /**
   * Writes the replacement. Only in the transaction of the order's move to REPLACEMENT_DUE, after {@link #of} found
   * nothing: the order's row is held by the move until the transaction ends.
   */
  public void write(OrderId order, UUID move, ReservationId reservation) {
    database
        .sql(
            """
            INSERT INTO orders.replacements (order_id, move_id, reservation_id)
            VALUES (:order, :move, :reservation)
            """)
        .param("order", order.value())
        .param("move", move)
        .param("reservation", reservation.value())
        .update();
  }
}
