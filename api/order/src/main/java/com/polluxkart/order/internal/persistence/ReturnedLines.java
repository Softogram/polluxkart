package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.UnitsCheck;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * What came back of each line of an order whose return the shop accepted (#401): one row for each line, written once
 * in the transaction of the move to RETURNED, which the database refuses to change or delete. The lines as they were
 * sold are {@link OrderBook#soldOf}.
 */
@Repository
public class ReturnedLines {

  private final JdbcClient database;

  ReturnedLines(JdbcClient database) {
    this.database = database;
  }

  /** What came back of each line, in the order of the lines. Empty for an order whose return was not accepted. */
  public List<UnitsCheck.Line> of(OrderId order) {
    return database
        .sql(
            """
            SELECT i.position, i.sku_id, i.quantity, r.units_back
              FROM orders.returned_lines r
              JOIN orders.order_items i ON i.order_id = r.order_id AND i.position = r.position
             WHERE r.order_id = :order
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
   * Writes what came back of each line. Only in the transaction of the order's move to RETURNED, after {@link #of}
   * found nothing: the order's row is held by the move until the transaction ends.
   */
  public void write(OrderId order, UnitsCheck check) {
    for (UnitsCheck.Line line : check.lines()) {
      database
          .sql("INSERT INTO orders.returned_lines (order_id, position, units_back) VALUES (:order, :position, :back)")
          .param("order", order.value())
          .param("position", line.position())
          .param("back", line.unitsBack())
          .update();
    }
  }
}
