package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.UnitsCheck;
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

  /** What came back of each line, in the order of the lines. Empty for an order that did not come back. */
  public List<UnitsCheck.Line> of(OrderId order) {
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
                new UnitsCheck.Line(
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
  public void write(OrderId order, UnitsCheck check) {
    for (UnitsCheck.Line line : check.lines()) {
      database
          .sql("INSERT INTO orders.sent_back_lines (order_id, position, units_back) VALUES (:order, :position, :back)")
          .param("order", order.value())
          .param("position", line.position())
          .param("back", line.unitsBack())
          .update();
    }
  }
}
