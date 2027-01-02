package com.polluxkart.order.internal.persistence;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.order.internal.AdminListedOrder;
import com.polluxkart.order.internal.AdminOrder;
import com.polluxkart.order.internal.AdminOrderSummary;
import com.polluxkart.order.internal.AdminOrders;
import com.polluxkart.order.internal.CancelReason;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every order of the shop, for admins (#147), who see any shopper's. Only {@link AdminOrders} reads through it, which a
 * test of the code's shape checks: the orders of one shopper are {@link OrderBook}'s, whose every query names them.
 */
@Repository
public class OrdersForAdmins {

  private final JdbcClient database;
  private final OrderBook book;
  private final JsonMapper json;

  OrdersForAdmins(JdbcClient database, OrderBook book, JsonMapper json) {
    this.database = database;
    this.book = book;
    this.json = json;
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
                       first.name, first.brand, first.choices, first.picture
                  FROM (VALUES (1)) AS one (n)
                  LEFT JOIN shown o ON true
                  LEFT JOIN LATERAL (
                      SELECT name, brand, choices, picture FROM orders.order_items i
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

  private Listed listed(ResultSet row) throws SQLException {
    long total = row.getLong("total");
    if (row.getObject("id") == null) {
      return new Listed(total, null);
    }
    String picture = row.getString("picture");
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
            new AdminListedOrder.First(
                row.getString("name"),
                row.getString("brand"),
                row.getString("choices"),
                picture == null ? null : json.readValue(picture, CatalogPicture.class))));
  }

  /**
   * The numbers of the dashboard (#163), with one query, so that all of them come from one snapshot of the database:
   * the confirmed orders, whenever they were placed, with those of them paid in cash and what is to collect for them;
   * the packed orders, and the delivered orders in cash whose cash has not come, with what they are worth (#424); and
   * for each of two periods the orders placed in it, by where each stands now. Every condition is the one that the
   * list puts together from the same filter ({@link #listed}), so that each number is that of the list.
   *
   * @param day the first period, such as today, with {@code from} and {@code to}
   * @param week the second period, such as today and the six days before it, with {@code from} and {@code to}
   */
  public AdminOrderSummary summary(AdminOrders.Filter day, AdminOrders.Filter week) {
    Instant daySince = Objects.requireNonNull(day.since(), "the day has a first day");
    Instant dayUntil = Objects.requireNonNull(day.until(), "the day has a last day");
    Instant weekSince = Objects.requireNonNull(week.since(), "the week has a first day");
    Instant weekUntil = Objects.requireNonNull(week.until(), "the week has a last day");
    List<Counted> rows =
        database
            .sql(
                """
                SELECT status,
                       count(*) FILTER (WHERE status = 'CONFIRMED') AS to_pack,
                       count(*) FILTER (WHERE status = 'CONFIRMED' AND payment_status = 'COD_PENDING') AS in_cash,
                       coalesce(sum(total_paise)
                           FILTER (WHERE status = 'CONFIRMED' AND payment_status = 'COD_PENDING'), 0) AS cash_paise,
                       count(*) FILTER (WHERE status = 'PACKED') AS packed,
                       count(*) FILTER (WHERE status = 'DELIVERED' AND payment_status = 'COD_PENDING') AS to_come,
                       coalesce(sum(total_paise)
                           FILTER (WHERE status = 'DELIVERED' AND payment_status = 'COD_PENDING'), 0) AS to_come_paise,
                       count(*) FILTER (WHERE placed_at >= :daySince AND placed_at < :dayUntil) AS day_orders,
                       coalesce(sum(total_paise)
                           FILTER (WHERE placed_at >= :daySince AND placed_at < :dayUntil), 0) AS day_paise,
                       count(*) FILTER (WHERE placed_at >= :weekSince AND placed_at < :weekUntil) AS week_orders,
                       coalesce(sum(total_paise)
                           FILTER (WHERE placed_at >= :weekSince AND placed_at < :weekUntil), 0) AS week_paise
                  FROM orders.orders
                 WHERE status IN ('CONFIRMED', 'PACKED')
                    OR (status = 'DELIVERED' AND payment_status = 'COD_PENDING')
                    OR (placed_at >= :daySince AND placed_at < :dayUntil)
                    OR (placed_at >= :weekSince AND placed_at < :weekUntil)
                 GROUP BY status
                """)
            .param("daySince", Timestamp.from(daySince))
            .param("dayUntil", Timestamp.from(dayUntil))
            .param("weekSince", Timestamp.from(weekSince))
            .param("weekUntil", Timestamp.from(weekUntil))
            .query(
                (row, at) ->
                    new Counted(
                        OrderStatus.valueOf(row.getString("status")),
                        row.getLong("to_pack"),
                        row.getLong("in_cash"),
                        row.getLong("cash_paise"),
                        row.getLong("packed"),
                        new Count(row.getLong("to_come"), row.getLong("to_come_paise")),
                        new Count(row.getLong("day_orders"), row.getLong("day_paise")),
                        new Count(row.getLong("week_orders"), row.getLong("week_paise"))))
            .list()
            .stream()
            // The order of the lifecycle, which is that of the enum.
            .sorted(Comparator.comparing(Counted::status))
            .toList();
    long toPack = 0;
    long inCash = 0;
    Money cash = Money.ZERO;
    long packed = 0;
    long toCome = 0;
    Money toComeTotal = Money.ZERO;
    for (Counted row : rows) {
      toPack = Math.addExact(toPack, row.toPack());
      inCash = Math.addExact(inCash, row.inCash());
      cash = cash.plus(new Money(row.cashPaise()));
      packed = Math.addExact(packed, row.packed());
      toCome = Math.addExact(toCome, row.toCome().orders());
      toComeTotal = toComeTotal.plus(new Money(row.toCome().paise()));
    }
    return new AdminOrderSummary(
        new AdminOrderSummary.ToPack(toPack, inCash, cash),
        new AdminOrderSummary.Packed(packed),
        new AdminOrderSummary.CashToCome(toCome, toComeTotal),
        placed(day, rows, Counted::day),
        placed(week, rows, Counted::week));
  }

  /**
   * The orders of one status that the summary counted: those to pack, those packed, those whose cash is to come, and
   * those of each period.
   */
  private record Counted(
      OrderStatus status,
      long toPack,
      long inCash,
      long cashPaise,
      long packed,
      Count toCome,
      Count day,
      Count week) {}

  /** How many orders, and what their shoppers pay together. */
  private record Count(long orders, long paise) {}

  private static AdminOrderSummary.Placed placed(
      AdminOrders.Filter period, List<Counted> rows, Function<Counted, Count> of) {
    long orders = 0;
    Money total = Money.ZERO;
    List<AdminOrderSummary.ByStatus> byStatus = new ArrayList<>();
    for (Counted row : rows) {
      Count count = of.apply(row);
      if (count.orders() == 0) {
        continue;
      }
      orders = Math.addExact(orders, count.orders());
      total = total.plus(new Money(count.paise()));
      byStatus.add(new AdminOrderSummary.ByStatus(row.status(), count.orders(), new Money(count.paise())));
    }
    return new AdminOrderSummary.Placed(
        Objects.requireNonNull(period.from(), "from"),
        Objects.requireNonNull(period.to(), "to"),
        orders,
        total,
        byStatus);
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
                SELECT from_status, to_status, actor, actor_id, note, reason, at, delivered_on
                  FROM orders.order_status_history
                 WHERE order_id = :order ORDER BY at, id
                """)
            .param("order", order.value())
            .query(
                (row, at) -> {
                  String from = row.getString("from_status");
                  UUID actor = row.getObject("actor_id", UUID.class);
                  String reason = row.getString("reason");
                  return new AdminOrder.Step(
                      from == null ? null : OrderStatus.valueOf(from),
                      OrderStatus.valueOf(row.getString("to_status")),
                      new Mover(Mover.Kind.valueOf(row.getString("actor")), actor == null ? null : new UserId(actor)),
                      row.getString("note"),
                      reason == null ? null : CancelReason.valueOf(reason),
                      row.getTimestamp("at").toInstant(),
                      row.getObject("delivered_on", LocalDate.class));
                })
            .list();
    ShownOrder shown =
        found.order().with(book.linesOf(order), history.stream().map(AdminOrder.Step::shown).toList());
    return new AdminOrder(shown, found.coupon(), history);
  }
}
