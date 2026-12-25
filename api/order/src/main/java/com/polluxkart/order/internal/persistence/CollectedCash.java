package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.CashCollection;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The cash of orders paid in cash on delivery that the couriers paid to the shop (#150): one row for each order,
 * written once under the order's lock, which the database refuses to change or delete.
 */
@Repository
public class CollectedCash {

  private final JdbcClient database;

  CollectedCash(JdbcClient database) {
    this.database = database;
  }

  /**
   * An order as recording its cash needs it.
   *
   * @param number such as PK2612-00042, the subject of the audit entry
   */
  public record Held(OrderStatus status, PaymentMethod method, PaymentStatus payment, String number) {}

  /**
   * The order, with its row locked until the transaction ends: the same lock as every move of it, so that a move and a
   * record of its cash take turns, and each reads what the other did. Call it in a transaction. Nothing when no order
   * has this id.
   */
  public Optional<Held> hold(OrderId order) {
    return database
        .sql(
            """
            SELECT status, payment_method, payment_status, number FROM orders.orders WHERE id = :order FOR UPDATE
            """)
        .param("order", order.value())
        .query(
            (row, number) ->
                new Held(
                    OrderStatus.valueOf(row.getString("status")),
                    PaymentMethod.valueOf(row.getString("payment_method")),
                    PaymentStatus.valueOf(row.getString("payment_status")),
                    row.getString("number")))
        .optional();
  }

  /** The cash of the order, once an admin recorded it. */
  public Optional<CashCollection> of(OrderId order) {
    return database
        .sql(SELECTED + " WHERE order_id = :order")
        .param("order", order.value())
        .query((row, number) -> collection(row))
        .optional();
  }

  /** The cash that this key recorded, of whichever order. */
  public Optional<CashCollection> withKey(UUID key) {
    return database
        .sql(SELECTED + " WHERE collection_key = :key")
        .param("key", key)
        .query((row, number) -> collection(row))
        .optional();
  }

  /** Writes the record. Only under {@link #hold}, after {@link #of} found none. */
  public void write(CashCollection collected) {
    database
        .sql(
            """
            INSERT INTO orders.cash_collections (order_id, collection_key, collected_by, collected_at)
            VALUES (:order, :key, :by, :at)
            """)
        .param("order", collected.order().value())
        .param("key", collected.key())
        .param("by", collected.by().value())
        .param("at", Timestamp.from(collected.at()))
        .update();
  }

  private static final String SELECTED =
      "SELECT order_id, collection_key, collected_by, collected_at FROM orders.cash_collections";

  private static CashCollection collection(ResultSet row) throws SQLException {
    return new CashCollection(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getObject("collection_key", UUID.class),
        new UserId(row.getObject("collected_by", UUID.class)),
        row.getTimestamp("collected_at").toInstant());
  }
}
