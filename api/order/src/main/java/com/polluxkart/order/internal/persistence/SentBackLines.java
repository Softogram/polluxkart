package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.SentBackCheck;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What came back of each line of an order whose parcel came back undelivered (#152): one row for each line, written
 * once in the transaction of the move to RTO, which the database refuses to change or delete.
 */
@Repository
public class SentBackLines {

  private final JdbcClient database;

  SentBackLines(JdbcClient database) {
    this.database = database;
  }

  /** Every line of the order as it was sold, in the order of the lines. Its lines never change, so it takes no lock. */
  public List<SentBackCheck.Sold> soldOf(OrderId order) {
    return database
        .sql("SELECT position, sku_id, quantity FROM orders.order_items WHERE order_id = :order ORDER BY position")
        .param("order", order.value())
        .query(
            (row, number) ->
                new SentBackCheck.Sold(
                    row.getInt("position"), new SkuId(row.getObject("sku_id", UUID.class)), row.getInt("quantity")))
        .list();
  }

  /** What came back of each line, in the order of the lines. Empty for an order that did not come back. */
  public List<SentBackCheck.Line> of(OrderId order) {
    return database
        .sql(
            """
            SELECT i.position, i.sku_id, i.quantity, b.units_back
              FROM orders.sent_back_lines b
              JOIN orders.order_items i ON i.order_id = b.order_id AND i.position = b.position
             WHERE b.order_id = :order
             ORDER BY i.position
            """)
        .param("order", order.value())
        .query(
            (row, number) ->
                new SentBackCheck.Line(
                    row.getInt("position"),
                    new SkuId(row.getObject("sku_id", UUID.class)),
                    row.getInt("quantity"),
                    row.getInt("units_back")))
        .list();
  }

  /**
   * Writes what came back of each line. Only in the transaction of the order's move to RTO, after {@link #of} found
   * nothing: the order's row is held by the move until the transaction ends.
   */
  public void write(OrderId order, SentBackCheck check) {
    for (SentBackCheck.Line line : check.lines()) {
      database
          .sql("INSERT INTO orders.sent_back_lines (order_id, position, units_back) VALUES (:order, :position, :back)")
          .param("order", order.value())
          .param("position", line.position())
          .param("back", line.unitsBack())
          .update();
    }
  }
}
