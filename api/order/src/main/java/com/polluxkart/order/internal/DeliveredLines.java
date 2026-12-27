package com.polluxkart.order.internal;

import com.polluxkart.order.api.DeliveredLine;
import com.polluxkart.order.api.DeliveredLinesApi;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * The lines of a delivered order (#160). The history of the order says whether it was delivered: a move to
 * {@code DELIVERED} stays in it, also after a return.
 */
@Service
class DeliveredLines implements DeliveredLinesApi {

  private final JdbcClient database;

  DeliveredLines(JdbcClient database) {
    this.database = database;
  }

  @Override
  public List<DeliveredLine> linesOf(OrderId order) {
    return database
        .sql(
            """
            SELECT o.user_id, i.sku_id, i.choices, d.at
              FROM orders.orders o
              JOIN orders.order_items i ON i.order_id = o.id
              JOIN LATERAL (SELECT min(h.at) AS at FROM orders.order_status_history h
                             WHERE h.order_id = o.id AND h.to_status = 'DELIVERED') d ON d.at IS NOT NULL
             WHERE o.id = :order
             ORDER BY i.position
            """)
        .param("order", order.value())
        .query(DeliveredLines::lineOf)
        .list();
  }

  private static DeliveredLine lineOf(ResultSet row, int number) throws SQLException {
    return new DeliveredLine(
        new UserId(row.getObject("user_id", UUID.class)),
        new SkuId(row.getObject("sku_id", UUID.class)),
        row.getString("choices"),
        row.getTimestamp("at").toInstant());
  }
}
