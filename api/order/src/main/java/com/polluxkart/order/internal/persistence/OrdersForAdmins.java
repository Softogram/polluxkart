package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.AdminListedOrder;
import com.polluxkart.order.internal.AdminOrder;
import com.polluxkart.order.internal.AdminOrders;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.order.internal.ShownOrder;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Every order of the shop, for admins (#147), who see any shopper's. Only {@link AdminOrders} reads through it, which a
 * test of the code's shape checks: the orders of one shopper are {@link OrderBook}'s, whose every query names them.
 */
@Repository
public class OrdersForAdmins {

  private final JdbcClient database;
  private final OrderBook book;

  OrdersForAdmins(JdbcClient database, OrderBook book) {
    this.database = database;
    this.book = book;
  }

  /**
   * One page of the orders that match, with one query whatever the filter. The one statement counts them and takes the
   * page, so both come from one snapshot of the database and always agree, and it gives one row also for a page
   * without orders, which carries only the count. Each condition is put together from a filter that was given, with
   * its value bound, never written into the statement.
   *
   * @param newestFirst the newest first, or else the oldest first, and between two of one moment by the id alike
   * @param skipped how many orders come before the page
   */
  public AdminListedOrder.Page listed(AdminOrders.Filter filter, boolean newestFirst, int size, long skipped) {
    List<String> conditions = new ArrayList<>();
    Map<String, Object> values = new HashMap<>();
    if (filter.number() != null) {
      // A part of the number in any letters, where % and _ mean themselves.
      conditions.add("strpos(upper(number), upper(:number)) > 0");
      values.put("number", filter.number());
    }
    if (filter.status() != null) {
      conditions.add("status = :status");
      values.put("status", filter.status().name());
    }
    if (filter.paymentMethod() != null) {
      conditions.add("payment_method = :paymentMethod");
      values.put("paymentMethod", filter.paymentMethod().name());
    }
    if (filter.paymentStatus() != null) {
      conditions.add("payment_status = :paymentStatus");
      values.put("paymentStatus", filter.paymentStatus().name());
    }
    if (filter.shopper() != null) {
      conditions.add("user_id = :shopper");
      values.put("shopper", filter.shopper().value());
    }
    Instant since = filter.since();
    if (since != null) {
      conditions.add("placed_at >= :since");
      values.put("since", Timestamp.from(since));
    }
    Instant until = filter.until();
    if (until != null) {
      conditions.add("placed_at < :until");
      values.put("until", Timestamp.from(until));
    }
    String where = conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
    String direction = newestFirst ? "DESC" : "ASC";
    List<Listed> rows =
        database
            .sql(
                """
                WITH found AS (
                    SELECT id, number, placed_at, status, payment_method, payment_status, units, total_paise
                      FROM orders.orders %s
                ), shown AS (
                    SELECT * FROM found ORDER BY placed_at %s, id %s LIMIT :size OFFSET :skipped
                )
                SELECT (SELECT count(*) FROM found) AS total, o.id, o.number, o.placed_at, o.status, o.payment_method,
                       o.payment_status, o.units, o.total_paise,
                       (SELECT count(*) FROM orders.order_items i WHERE i.order_id = o.id) AS lines,
                       first.name, first.brand, first.choices
                  FROM (VALUES (1)) AS one (n)
                  LEFT JOIN shown o ON true
                  LEFT JOIN LATERAL (
                      SELECT name, brand, choices FROM orders.order_items i
                       WHERE i.order_id = o.id ORDER BY position LIMIT 1
                  ) AS first ON true
                 ORDER BY o.placed_at %s, o.id %s
                """
                    .formatted(where, direction, direction, direction, direction))
            .params(values)
            .param("size", size)
            .param("skipped", skipped)
            .query((row, at) -> listed(row))
            .list();
    return new AdminListedOrder.Page(
        rows.stream().map(Listed::order).filter(Objects::nonNull).toList(), rows.getFirst().total());
  }

  /** One row of a page: the count of all that match, and an order, or none on a page without one. */
  private record Listed(long total, @Nullable AdminListedOrder order) {}

  private static Listed listed(ResultSet row) throws SQLException {
    long total = row.getLong("total");
    if (row.getObject("id") == null) {
      return new Listed(total, null);
    }
    return new Listed(
        total,
        new AdminListedOrder(
            row.getString("number"),
            row.getTimestamp("placed_at").toInstant(),
            OrderStatus.valueOf(row.getString("status")),
            PaymentMethod.valueOf(row.getString("payment_method")),
            PaymentStatus.valueOf(row.getString("payment_status")),
            row.getInt("units"),
            new Money(row.getLong("total_paise")),
            row.getInt("lines"),
            new AdminListedOrder.First(row.getString("name"), row.getString("brand"), row.getString("choices"))));
  }

  /**
   * One order of any shopper, by its number, with three queries: the order, its lines and its history with who made
   * each move. Nothing when no order has this number.
   */
  public Optional<AdminOrder> one(String number) {
    return database
        .sql(OrderBook.SHOWN + "WHERE number = :number")
        .param("number", number)
        .query((row, at) -> new Found(OrderBook.shown(row), row.getString("coupon_code")))
        .optional()
        .map(this::withLinesAndHistory);
  }

  private record Found(ShownOrder order, @Nullable String coupon) {}

  private AdminOrder withLinesAndHistory(Found found) {
    OrderId order = found.order().id();
    List<AdminOrder.Step> history =
        database
            .sql(
                """
                SELECT from_status, to_status, actor, actor_id, note, at FROM orders.order_status_history
                 WHERE order_id = :order ORDER BY at, id
                """)
            .param("order", order.value())
            .query(
                (row, at) -> {
                  String from = row.getString("from_status");
                  UUID actor = row.getObject("actor_id", UUID.class);
                  return new AdminOrder.Step(
                      from == null ? null : OrderStatus.valueOf(from),
                      OrderStatus.valueOf(row.getString("to_status")),
                      new Mover(Mover.Kind.valueOf(row.getString("actor")), actor == null ? null : new UserId(actor)),
                      row.getString("note"),
                      row.getTimestamp("at").toInstant());
                })
            .list();
    ShownOrder shown =
        found.order().with(book.linesOf(order), history.stream().map(AdminOrder.Step::shown).toList());
    return new AdminOrder(shown, found.coupon(), history, List.of());
  }
}
