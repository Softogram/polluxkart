package com.polluxkart.order.internal.persistence;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.api.SavedOrder;
import com.polluxkart.order.internal.BoughtAgain;
import com.polluxkart.order.internal.CancelReason;
import com.polluxkart.order.internal.LateOrder;
import com.polluxkart.order.internal.ListedOrder;
import com.polluxkart.order.internal.Mover;
import com.polluxkart.order.internal.NewOrder;
import com.polluxkart.order.internal.OrderErrorCode;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PayableOrder;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.order.internal.PlacedOrder;
import com.polluxkart.order.internal.ShownOrder;
import com.polluxkart.order.internal.Supply;
import com.polluxkart.order.internal.UnitsCheck;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** Orders, their lines and their history, as they were placed. Nothing here changes an amount once it is saved. */
@Repository
public class OrderBook {

  private final JdbcClient database;
  private final JsonMapper json;

  OrderBook(JdbcClient database, JsonMapper json) {
    this.database = database;
    this.json = json;
  }

  /** The next running number of an order, which a failed save may leave unused. */
  public long nextNumber() {
    return database.sql("SELECT nextval('orders.order_numbers')").query(Long.class).single();
  }

  /**
   * Writes the order, its lines and its first status, by the shopper. Call it in a transaction: the database checks
   * at its end that the order and its lines add up.
   *
   * <p>For an order paid in cash, the database holds the shopper's row of {@code orders.cash_shoppers} until the
   * transaction ends, and counts their open cash orders under it (trigger {@code orders_within_cash_limit}).
   *
   * @param number such as PK2612-00042
   * @return false, and nothing written, when the order would take its shopper past the most of open cash orders. The
   *     transaction cannot go on then
   * @throws ServiceException {@code account_being_deleted} when the shopper deletes the account at this moment (#167)
   */
  public boolean save(NewOrder order, String number) {
    try {
      saveOrder(order, number);
    } catch (DataIntegrityViolationException refused) {
      if (String.valueOf(refused.getMostSpecificCause().getMessage()).contains("(" + CASH_LIMIT + ")")) {
        return false;
      }
      if (String.valueOf(refused.getMostSpecificCause().getMessage()).contains("(" + LEAVING_SHOPPER + ")")) {
        throw new ServiceException(
            OrderErrorCode.ACCOUNT_BEING_DELETED, "the shopper deletes the account at this moment", refused);
      }
      throw refused;
    }
    saveLines(order);
    return true;
  }

  /** The rule of the database that counts a shopper's open cash orders, as its refusal names it. */
  private static final String CASH_LIMIT = "orders_within_cash_limit";

  /** The rule of the database that lets no order begin while its shopper deletes the account (#167). */
  private static final String LEAVING_SHOPPER = "orders_not_of_a_leaving_shopper";

  private void saveOrder(NewOrder order, String number) {
    var address = order.address();
    var fee = order.deliveryFee();
    var cash = order.cashFee();
    database
        .sql(
            """
            INSERT INTO orders.orders (
                id, number, user_id, status, payment_method, payment_status, reservation_id, units,
                goods_paise, discount_paise, delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise,
                delivery_sgst_paise, delivery_igst_paise, cash_fee_paise, cash_fee_taxable_paise, cash_fee_cgst_paise,
                cash_fee_sgst_paise, cash_fee_igst_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise,
                supply, place_of_supply, shop_state, deliver_to, phone, line1, line2, landmark, city, state, pincode,
                district, fewest_days, most_days, placed_at, coupon_code)
            VALUES (
                :id, :number, :user, :status, :paymentMethod, :paymentStatus, :reservation, :units,
                :goods, :discount, :fee, :feeTaxable, :feeCgst, :feeSgst, :feeIgst, :cash, :cashTaxable, :cashCgst,
                :cashSgst, :cashIgst, :total, :taxable, :cgst, :sgst, :igst,
                :supply, :placeOfSupply, :shop, :deliverTo, :phone, :line1, :line2, :landmark, :city, :state, :pincode,
                :district, :fewestDays, :mostDays, :placedAt, :coupon)
            """)
        .param("id", order.id().value())
        .param("number", number)
        .param("user", order.shopper().value())
        .param("status", order.status().name())
        .param("paymentMethod", order.paymentMethod().name())
        .param("paymentStatus", order.paymentStatus().name())
        .param("reservation", order.reservation().value())
        .param("units", order.units())
        .param("goods", order.goods().paise())
        .param("discount", order.discount().paise())
        .param("coupon", order.coupon())
        .param("fee", fee.amount().paise())
        .param("feeTaxable", fee.taxable().paise())
        .param("feeCgst", fee.cgst().paise())
        .param("feeSgst", fee.sgst().paise())
        .param("feeIgst", fee.igst().paise())
        .param("cash", cash.amount().paise())
        .param("cashTaxable", cash.taxable().paise())
        .param("cashCgst", cash.cgst().paise())
        .param("cashSgst", cash.sgst().paise())
        .param("cashIgst", cash.igst().paise())
        .param("total", order.total().paise())
        .param("taxable", order.taxable().paise())
        .param("cgst", order.cgst().paise())
        .param("sgst", order.sgst().paise())
        .param("igst", order.igst().paise())
        .param("supply", order.supply().name())
        .param("placeOfSupply", order.placeOfSupply().name())
        .param("shop", order.shop().name())
        .param("deliverTo", address.name())
        .param("phone", address.phone())
        .param("line1", address.line1())
        .param("line2", address.line2())
        .param("landmark", address.landmark())
        .param("city", address.city())
        .param("state", address.state().name())
        .param("pincode", address.pincode())
        .param("district", order.district())
        .param("fewestDays", order.fewestDays())
        .param("mostDays", order.mostDays())
        .param("placedAt", Timestamp.from(order.placedAt()))
        .update();
  }

  private void saveLines(NewOrder order) {
    for (NewOrder.Line line : order.lines()) {
      var taxed = line.taxed();
      database
          .sql(
              """
              INSERT INTO orders.order_items (
                  order_id, position, sku_id, slug, name, brand, choices, picture, hsn_code, gst_rate_bps, mrp_paise,
                  unit_price_paise, quantity, amount_paise, discount_paise, taxable_paise, cgst_paise, sgst_paise,
                  igst_paise)
              VALUES (
                  :order, :position, :sku, :slug, :name, :brand, :choices, CAST(:picture AS jsonb), :hsn, :rate, :mrp,
                  :price, :quantity, :amount, :discount, :taxable, :cgst, :sgst, :igst)
              """)
          .param("order", order.id().value())
          .param("position", line.position())
          .param("sku", line.sku().value())
          .param("slug", line.slug())
          .param("name", line.name())
          .param("brand", line.brand())
          .param("choices", line.choices())
          .param("picture", line.picture() == null ? null : json.writeValueAsString(line.picture()))
          .param("hsn", line.hsnCode())
          .param("rate", line.rate().basisPoints())
          .param("mrp", line.mrp().paise())
          .param("price", line.unitPrice().paise())
          .param("quantity", line.quantity())
          .param("amount", taxed.amount().paise())
          .param("discount", taxed.discount().paise())
          .param("taxable", taxed.taxable().paise())
          .param("cgst", taxed.cgst().paise())
          .param("sgst", taxed.sgst().paise())
          .param("igst", taxed.igst().paise())
          .update();
    }
    database
        .sql(
            """
            INSERT INTO orders.order_status_history (order_id, from_status, to_status, actor, actor_id, at)
            VALUES (:order, NULL, :status, 'SHOPPER', :user, :at)
            """)
        .param("order", order.id().value())
        .param("status", order.status().name())
        .param("user", order.shopper().value())
        .param("at", Timestamp.from(order.placedAt()))
        .update();
  }

  /** The id of the order with this number, of any shopper, for an admin's action (#153). Nothing for no such order. */
  public Optional<OrderId> idOf(String number) {
    return database
        .sql("SELECT id FROM orders.orders WHERE number = :number")
        .param("number", number)
        .query((row, at) -> new OrderId(row.getObject("id", UUID.class)))
        .optional();
  }

  /** Why an admin cancelled, as the move wrote it (#153). Nothing for another move, and for no such move. */
  public Optional<CancelReason> reasonOf(UUID move) {
    return database
        .sql("SELECT reason FROM orders.order_status_history WHERE id = :move AND reason IS NOT NULL")
        .param("move", move)
        .query((row, at) -> CancelReason.valueOf(row.getString("reason")))
        .optional();
  }

  /** The order as the shopper is told of it, or nothing when no order has this id. */
  public Optional<PlacedOrder> placed(UUID order) {
    return database
        .sql(
            """
            SELECT id, number, status, payment_method, total_paise, placed_at FROM orders.orders WHERE id = :order
            """)
        .param("order", order)
        .query(
            (row, number) ->
                new PlacedOrder(
                    new OrderId(row.getObject("id", UUID.class)),
                    row.getString("number"),
                    OrderStatus.valueOf(row.getString("status")),
                    PaymentMethod.valueOf(row.getString("payment_method")),
                    new Money(row.getLong("total_paise")),
                    row.getTimestamp("placed_at").toInstant()))
        .optional();
  }

  /**
   * One order of a shopper, by its number, with three queries: the order, its lines and its history. The shopper is in
   * the query, so another shopper's order is nothing, exactly as a number that no order has.
   */
  public Optional<ShownOrder> shownTo(UserId shopper, String number) {
    return database
        .sql(SHOWN + "WHERE number = :number AND user_id = :user")
        .param("number", number)
        .param("user", shopper.value())
        .query((row, at) -> shown(row))
        .optional()
        .map(this::withLinesAndHistory);
  }

  /**
   * Which order of this shopper has this number. The shopper is in the query, so another shopper's order is nothing,
   * exactly as a number that no order has.
   */
  public Optional<OrderId> own(UserId shopper, String number) {
    return database
        .sql("SELECT id FROM orders.orders WHERE number = :number AND user_id = :user")
        .param("number", number)
        .param("user", shopper.value())
        .query((row, at) -> new OrderId(row.getObject("id", UUID.class)))
        .optional();
  }

  /** One order by its id, as its emails tell of it, with three queries. Nothing when no order has this id. */
  public Optional<ShownOrder> shown(OrderId order) {
    return database
        .sql(SHOWN + "WHERE id = :order")
        .param("order", order.value())
        .query((row, at) -> shown(row))
        .optional()
        .map(this::withLinesAndHistory);
  }

  /** The columns of an order as it is shown, also to admins (#147), who see its coupon too. */
  static final String SHOWN =
      """
      SELECT id, number, user_id, placed_at, status, payment_method, payment_status, units, goods_paise, discount_paise,
             delivery_fee_paise, cash_fee_paise, total_paise, supply, cgst_paise, sgst_paise, igst_paise, deliver_to,
             phone, line1, line2, landmark, city, state, pincode, district, fewest_days, most_days, coupon_code
        FROM orders.orders
      """;

  /** One row of {@link #SHOWN}, without its lines and history. */
  static ShownOrder shown(ResultSet row) throws SQLException {
    return new ShownOrder(
        new OrderId(row.getObject("id", UUID.class)),
        row.getString("number"),
        new UserId(row.getObject("user_id", UUID.class)),
        row.getTimestamp("placed_at").toInstant(),
        OrderStatus.valueOf(row.getString("status")),
        PaymentMethod.valueOf(row.getString("payment_method")),
        PaymentStatus.valueOf(row.getString("payment_status")),
        List.of(),
        row.getInt("units"),
        new Money(row.getLong("goods_paise")),
        new Money(row.getLong("discount_paise")),
        new Money(row.getLong("delivery_fee_paise")),
        new Money(row.getLong("cash_fee_paise")),
        new Money(row.getLong("total_paise")),
        Supply.valueOf(row.getString("supply")),
        new Money(row.getLong("cgst_paise")),
        new Money(row.getLong("sgst_paise")),
        new Money(row.getLong("igst_paise")),
        new ShownOrder.Address(
            row.getString("deliver_to"),
            row.getString("phone"),
            row.getString("line1"),
            row.getString("line2"),
            row.getString("landmark"),
            row.getString("city"),
            IndianState.valueOf(row.getString("state")),
            row.getString("pincode"),
            row.getString("district")),
        row.getInt("fewest_days"),
        row.getInt("most_days"),
        List.of());
  }

  private ShownOrder withLinesAndHistory(ShownOrder order) {
    List<ShownOrder.Line> lines = linesOf(order.id());
    List<ShownOrder.Step> history =
        database
            .sql(
                """
                SELECT from_status, to_status, at, delivered_on FROM orders.order_status_history
                 WHERE order_id = :order ORDER BY at, id
                """)
            .param("order", order.id().value())
            .query(
                (row, at) -> {
                  String from = row.getString("from_status");
                  return new ShownOrder.Step(
                      from == null ? null : OrderStatus.valueOf(from),
                      OrderStatus.valueOf(row.getString("to_status")),
                      row.getTimestamp("at").toInstant(),
                      row.getObject("delivered_on", LocalDate.class));
                })
            .list();
    return order.with(lines, history);
  }

  /** The lines of an order as they were sold, in the order of the cart, with one query. */
  List<ShownOrder.Line> linesOf(OrderId order) {
    return database
        .sql(
            """
            SELECT name, brand, choices, picture, quantity, unit_price_paise, amount_paise
              FROM orders.order_items WHERE order_id = :order ORDER BY position
            """)
        .param("order", order.value())
        .query(
            (row, at) -> {
              String picture = row.getString("picture");
              return new ShownOrder.Line(
                  row.getString("name"),
                  row.getString("brand"),
                  row.getString("choices"),
                  picture == null ? null : json.readValue(picture, CatalogPicture.class),
                  row.getInt("quantity"),
                  new Money(row.getLong("unit_price_paise")),
                  new Money(row.getLong("amount_paise")));
            })
        .list();
  }

  /**
   * One page of a shopper's orders, the newest first and the larger id first between two of one moment, with one
   * query however many orders the shopper has. The one statement counts the shopper's orders and takes the page, so
   * both come from one snapshot of the database and always agree. It gives one row also for a page without orders, which
   * carries only the count.
   *
   * @param skipped how many orders come before the page
   */
  public ListedOrder.Page listedFor(UserId shopper, int size, long skipped) {
    List<Listed> rows =
        database
            .sql(
                """
                WITH mine AS (
                    SELECT id, number, placed_at, status, units, total_paise
                      FROM orders.orders WHERE user_id = :user
                ), shown AS (
                    SELECT * FROM mine ORDER BY placed_at DESC, id DESC LIMIT :size OFFSET :skipped
                )
                SELECT (SELECT count(*) FROM mine) AS total, o.id, o.number, o.placed_at, o.status, o.units,
                       o.total_paise,
                       (SELECT count(*) FROM orders.order_items i WHERE i.order_id = o.id) AS lines,
                       first.name, first.brand, first.choices, first.picture
                  FROM (VALUES (1)) AS one (n)
                  LEFT JOIN shown o ON true
                  LEFT JOIN LATERAL (
                      SELECT name, brand, choices, picture FROM orders.order_items i
                       WHERE i.order_id = o.id ORDER BY position LIMIT 1
                  ) AS first ON true
                 ORDER BY o.placed_at DESC, o.id DESC
                """)
            .param("user", shopper.value())
            .param("size", size)
            .param("skipped", skipped)
            .query((row, at) -> listed(row))
            .list();
    return new ListedOrder.Page(
        rows.stream().map(Listed::order).filter(Objects::nonNull).toList(), rows.getFirst().total());
  }

  /** One row of a page: the count of all the shopper's orders, and an order, or none on a page without one. */
  private record Listed(long total, @Nullable ListedOrder order) {}

  private Listed listed(ResultSet row) throws SQLException {
    long total = row.getLong("total");
    if (row.getObject("id") == null) {
      return new Listed(total, null);
    }
    String picture = row.getString("picture");
    return new Listed(
        total,
        new ListedOrder(
            row.getString("number"),
            row.getTimestamp("placed_at").toInstant(),
            OrderStatus.valueOf(row.getString("status")),
            row.getInt("units"),
            new Money(row.getLong("total_paise")),
            row.getInt("lines"),
            new ListedOrder.First(
                row.getString("name"),
                row.getString("brand"),
                row.getString("choices"),
                picture == null ? null : json.readValue(picture, CatalogPicture.class))));
  }

  /** The reservation of an order that is paid in cash, which must stay held. Nothing for an order paid online. */
  public Optional<ReservationId> reservationOfCashOrder(OrderId order) {
    return database
        .sql(
            """
            SELECT reservation_id FROM orders.orders WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY'
            """)
        .param("order", order.value())
        .query((row, number) -> new ReservationId(row.getObject("reservation_id", UUID.class)))
        .optional();
  }

  /**
   * The lines of a shopper's order as they were sold, in the order of the cart, to buy them again (#356), with one
   * query. The shopper is in the query, so another shopper's order gives no line, exactly as a number that no order
   * has.
   */
  public List<BoughtAgain.Sold> toBuyAgain(UserId shopper, String number) {
    return database
        .sql(
            """
            SELECT item.sku_id, item.quantity, item.unit_price_paise, item.name, item.brand, item.choices
              FROM orders.orders o JOIN orders.order_items item ON item.order_id = o.id
             WHERE o.number = :number AND o.user_id = :user
             ORDER BY item.position
            """)
        .param("number", number)
        .param("user", shopper.value())
        .query(
            (row, at) ->
                new BoughtAgain.Sold(
                    new SkuId(row.getObject("sku_id", UUID.class)),
                    row.getInt("quantity"),
                    new Money(row.getLong("unit_price_paise")),
                    row.getString("name"),
                    row.getString("brand"),
                    row.getString("choices")))
        .list();
  }

  /** What a payment of this order needs to know of it. Nothing when no order has this id. */
  public Optional<PayableOrder> payable(OrderId order) {
    return database
        .sql("SELECT status, total_paise, reservation_id FROM orders.orders WHERE id = :order")
        .param("order", order.value())
        .query(
            (row, number) ->
                new PayableOrder(
                    OrderStatus.valueOf(row.getString("status")),
                    new Money(row.getLong("total_paise")),
                    new ReservationId(row.getObject("reservation_id", UUID.class))))
        .optional();
  }

  /**
   * Writes that the money of an order paid online is taken, and holds the order until the transaction ends. Only
   * together with the move that confirms it. An order whose payment is known already stays as it is.
   */
  public void markCaptured(OrderId order) {
    database
        .sql(
            """
            UPDATE orders.orders SET payment_status = 'CAPTURED' WHERE id = :order AND payment_status = 'AWAITING'
            """)
        .param("order", order.value())
        .update();
  }

  /**
   * Writes the new units of an order that a late payment keeps (#144), and that its money is taken, while it waited
   * for its payment or was cancelled. Only together with the move that confirms it, after the decision that names
   * these units: the database refuses any other units (trigger {@code orders_reservation_follows_a_late_payment}).
   *
   * @return false, and nothing written, when the order does not stand so any more
   */
  public boolean revive(OrderId order, ReservationId reservation) {
    return database
            .sql(
                """
                UPDATE orders.orders SET payment_status = 'CAPTURED', reservation_id = :reservation
                 WHERE id = :order AND payment_method = 'ONLINE' AND status IN ('PENDING_PAYMENT', 'CANCELLED')
                   AND payment_status IN ('AWAITING', 'FAILED')
                """)
            .param("order", order.value())
            .param("reservation", reservation.value())
            .update()
        == 1;
  }

  /** What a late payment of an order needs to know of it (#144). Nothing when no order has this id. */
  public Optional<LateOrder> late(OrderId order) {
    return database.sql(LATE + "WHERE o.id = :order").param("order", order.value()).query(OrderBook::late).optional();
  }

  /**
   * The same, with the order's row held until the transaction ends, so that a move of it, or another late payment of
   * it, waits for this one and then reads what it did.
   */
  public Optional<LateOrder> holdLate(OrderId order) {
    return database
        .sql(LATE + "WHERE o.id = :order FOR UPDATE OF o")
        .param("order", order.value())
        .query(OrderBook::late)
        .optional();
  }

  private static final String LATE =
      """
      SELECT o.status, o.payment_method, o.payment_status, o.total_paise, o.reservation_id, o.coupon_code,
             (SELECT step.actor FROM orders.order_status_history step
               WHERE step.order_id = o.id AND step.to_status = 'CANCELLED'
               ORDER BY step.at DESC, step.id DESC LIMIT 1) AS cancelled_by
        FROM orders.orders o
      """;

  private static LateOrder late(ResultSet row, int number) throws SQLException {
    String cancelledBy = row.getString("cancelled_by");
    return new LateOrder(
        OrderStatus.valueOf(row.getString("status")),
        PaymentMethod.valueOf(row.getString("payment_method")),
        PaymentStatus.valueOf(row.getString("payment_status")),
        new Money(row.getLong("total_paise")),
        new ReservationId(row.getObject("reservation_id", UUID.class)),
        row.getString("coupon_code") != null,
        cancelledBy == null ? null : Mover.Kind.valueOf(cancelledBy));
  }

  /**
   * Every line of the order as it was sold, in the order of the lines, for the check of units that came back (#152,
   * #401). Its lines never change, so it takes no lock.
   */
  public List<UnitsCheck.Sold> soldOf(OrderId order) {
    return database
        .sql("SELECT position, sku_id, quantity FROM orders.order_items WHERE order_id = :order ORDER BY position")
        .param("order", order.value())
        .query(
            (row, number) ->
                new UnitsCheck.Sold(
                    row.getInt("position"), new SkuId(row.getObject("sku_id", UUID.class)), row.getInt("quantity")))
        .list();
  }

  /** One line of an order to hold in stock. */
  public record Units(SkuId sku, int quantity) {}

  /** Every line of an order, as stock holds it. */
  public List<Units> unitsOf(OrderId order) {
    return database
        .sql("SELECT sku_id, quantity FROM orders.order_items WHERE order_id = :order ORDER BY position")
        .param("order", order.value())
        .query((row, number) -> new Units(new SkuId(row.getObject("sku_id", UUID.class)), row.getInt("quantity")))
        .list();
  }

  /**
   * Writes that the time to pay an order ran out without its money (#142), and holds the order until the transaction
   * ends. Only together with the move that cancels it.
   *
   * @return false, and nothing written, when the order does not wait for its payment any more
   */
  public boolean markFailed(OrderId order) {
    return database
            .sql(
                """
                UPDATE orders.orders SET payment_status = 'FAILED'
                 WHERE id = :order AND status = 'PENDING_PAYMENT' AND payment_status = 'AWAITING'
                """)
            .param("order", order.value())
            .update()
        == 1;
  }

  /**
   * Holds the order's row until the transaction ends, so that what is heard of its refunds and the payment status
   * worked out from it are written one listener after the other (#145).
   */
  public void holdForRefunds(OrderId order) {
    database
        .sql("SELECT id FROM orders.orders WHERE id = :order FOR UPDATE")
        .param("order", order.value())
        .query(UUID.class)
        .single();
  }

  /** That payment wrote a refund of the order's money. A repeat changes nothing. */
  public void heardRefund(OrderId order, UUID refund, Money amount) {
    database
        .sql(
            """
            INSERT INTO orders.refunds_heard (refund_id, order_id, amount_paise) VALUES (:refund, :order, :amount)
            ON CONFLICT (refund_id) DO NOTHING
            """)
        .param("refund", refund)
        .param("order", order.value())
        .param("amount", amount.paise())
        .update();
  }

  /** That Razorpay sent a refund's money back, also when its request was not heard yet. A repeat changes nothing. */
  public void heardRefundProcessed(OrderId order, UUID refund, Money amount, Instant at) {
    heardRefund(order, refund, amount);
    database
        .sql("UPDATE orders.refunds_heard SET processed_at = :at WHERE refund_id = :refund AND processed_at IS NULL")
        .param("refund", refund)
        .param("at", Timestamp.from(at))
        .update();
  }

  /**
   * Writes that money of an order paid online and since cancelled, sent back or returned is on its way back (#145),
   * while a refund of it that was heard is not processed. Only under {@link #holdForRefunds}. An order that goes on
   * keeps its payment status: a refund of a second payment of it leaves the order paid.
   */
  public void markRefundPending(OrderId order) {
    database
        .sql(
            """
            UPDATE orders.orders SET payment_status = 'REFUND_PENDING'
             WHERE id = :order AND payment_method = 'ONLINE' AND status IN ('CANCELLED', 'RTO', 'RETURNED')
               AND payment_status IN ('CAPTURED', 'FAILED', 'REFUNDED')
               AND EXISTS (SELECT 1 FROM orders.refunds_heard WHERE order_id = :order AND processed_at IS NULL)
            """)
        .param("order", order.value())
        .update();
  }

  /**
   * Writes that the money of such an order is back with the shopper (#145): each refund of it that was heard is
   * processed. Only under {@link #holdForRefunds}.
   */
  public void markRefunded(OrderId order) {
    database
        .sql(
            """
            UPDATE orders.orders SET payment_status = 'REFUNDED'
             WHERE id = :order AND payment_method = 'ONLINE' AND status IN ('CANCELLED', 'RTO', 'RETURNED')
               AND payment_status IN ('CAPTURED', 'FAILED', 'REFUND_PENDING')
               AND EXISTS (SELECT 1 FROM orders.refunds_heard WHERE order_id = :order)
               AND NOT EXISTS (SELECT 1 FROM orders.refunds_heard WHERE order_id = :order AND processed_at IS NULL)
            """)
        .param("order", order.value())
        .update();
  }

  /**
   * Writes that the courier paid the shop the cash of an order paid in cash that reached its shopper (#150). Only under
   * the order's lock, with its record of the cash written first ({@code orders_cash_collected_as_recorded}). Answers
   * whether it was written.
   */
  public boolean markCashCollected(OrderId order) {
    return database
            .sql(
                """
                UPDATE orders.orders SET payment_status = 'COD_COLLECTED'
                 WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_PENDING'
                   AND status IN ('DELIVERED', 'RETURN_REQUESTED', 'RETURNED')
                """)
            .param("order", order.value())
            .update()
        == 1;
  }

  /**
   * How an order is paid, and where its payment stands now (#401). Read under the order's lock, in the transaction of a
   * move that holds it, it is the order's own until the transaction ends. Nothing when no order has this id.
   */
  public Optional<Paid> paymentOf(OrderId order) {
    return database
        .sql("SELECT payment_method, payment_status FROM orders.orders WHERE id = :order")
        .param("order", order.value())
        .query(
            (row, number) ->
                new Paid(
                    PaymentMethod.valueOf(row.getString("payment_method")),
                    PaymentStatus.valueOf(row.getString("payment_status"))))
        .optional();
  }

  /** How an order is paid, and where its payment stands. */
  public record Paid(PaymentMethod method, PaymentStatus status) {}

  /**
   * Writes that the shop owes back the cash of an order paid in cash whose return it accepted (#401): its collected
   * cash becomes REFUND_PENDING, which #402 pays. Only in the transaction of the move to RETURNED, under its lock: the
   * database refuses a returned cash order that owes nothing, and a cash order that owes without being returned
   * ({@code orders_cash_owed_when_returned}), so a call that writes nothing fails when the transaction ends.
   */
  public void markCashOwed(OrderId order) {
    database
            .sql(
                """
                UPDATE orders.orders SET payment_status = 'REFUND_PENDING'
                 WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'COD_COLLECTED'
                   AND status = 'RETURNED'
                """)
            .param("order", order.value())
            .update();
  }

  /**
   * Writes that the shop paid back the cash that a returned order in cash owed (#402). Only under the order's lock,
   * with its payback written first ({@code orders_cash_paid_back_as_recorded}). Answers whether it was written.
   */
  public boolean markCashPaidBack(OrderId order) {
    return database
            .sql(
                """
                UPDATE orders.orders SET payment_status = 'REFUNDED'
                 WHERE id = :order AND payment_method = 'CASH_ON_DELIVERY' AND payment_status = 'REFUND_PENDING'
                   AND status = 'RETURNED'
                """)
            .param("order", order.value())
            .update()
        == 1;
  }

  /** The versions of an order, each once. */
  public List<SkuId> versionsOf(OrderId order) {
    return database
        .sql("SELECT sku_id FROM orders.order_items WHERE order_id = :order ORDER BY position")
        .param("order", order.value())
        .query((row, number) -> new SkuId(row.getObject("sku_id", UUID.class)))
        .list();
  }

  /** Every order of a shopper with its lines and its history, the newest first, with three queries. */
  public List<SavedOrder> ofShopper(UUID user) {
    List<Found> orders =
        database
            .sql(
                """
                SELECT id, number, placed_at, status, payment_method, total_paise, coupon_code, discount_paise,
                       deliver_to, phone, line1, line2, landmark, city, state, pincode
                  FROM orders.orders WHERE user_id = :user ORDER BY placed_at DESC, number DESC
                """)
            .param("user", user)
            .query((ResultSet row, int number) -> found(row))
            .list();
    if (orders.isEmpty()) {
      return List.of();
    }
    Map<UUID, List<SavedOrder.Line>> lines =
        database
            .sql(
                """
                SELECT item.order_id, item.name, item.brand, item.choices, item.quantity, item.unit_price_paise
                  FROM orders.order_items item JOIN orders.orders o ON o.id = item.order_id
                 WHERE o.user_id = :user ORDER BY item.order_id, item.position
                """)
            .param("user", user)
            .query(
                (row, number) ->
                    new FoundLine(
                        row.getObject("order_id", UUID.class),
                        new SavedOrder.Line(
                            row.getString("name"),
                            row.getString("brand"),
                            row.getString("choices"),
                            row.getInt("quantity"),
                            new Money(row.getLong("unit_price_paise")))))
            .list()
            .stream()
            .collect(
                Collectors.groupingBy(
                    FoundLine::order, Collectors.mapping(FoundLine::line, Collectors.toList())));
    Map<UUID, List<SavedOrder.Step>> history =
        database
            .sql(
                """
                SELECT step.order_id, step.to_status, step.at, step.actor, step.note,
                       coalesce(step.reason, asked.reason) AS reason, step.delivered_on
                  FROM orders.order_status_history step JOIN orders.orders o ON o.id = step.order_id
                  LEFT JOIN orders.return_requests asked ON asked.move_id = step.id
                 WHERE o.user_id = :user ORDER BY step.order_id, step.at, step.id
                """)
            .param("user", user)
            .query(
                (row, number) ->
                    new FoundStep(
                        row.getObject("order_id", UUID.class),
                        new SavedOrder.Step(
                            row.getString("to_status"),
                            row.getTimestamp("at").toInstant(),
                            row.getString("actor"),
                            row.getString("note"),
                            row.getString("reason"),
                            row.getObject("delivered_on", LocalDate.class))))
            .list()
            .stream()
            .collect(
                Collectors.groupingBy(
                    FoundStep::order, Collectors.mapping(FoundStep::step, Collectors.toList())));
    return orders.stream()
        .map(
            found -> {
              SavedOrder order = found.order();
              return new SavedOrder(
                  order.id(),
                  order.number(),
                  order.placedAt(),
                  order.status(),
                  order.paymentMethod(),
                  order.total(),
                  order.coupon(),
                  order.discount(),
                  order.deliverTo(),
                  lines.getOrDefault(found.id(), List.of()),
                  history.getOrDefault(found.id(), List.of()));
            })
        .toList();
  }

  private record Found(UUID id, SavedOrder order) {}

  private record FoundLine(UUID order, SavedOrder.Line line) {}

  private record FoundStep(UUID order, SavedOrder.Step step) {}

  private static Found found(ResultSet row) throws SQLException {
    return new Found(
        row.getObject("id", UUID.class),
        new SavedOrder(
            new OrderId(row.getObject("id", UUID.class)),
            row.getString("number"),
            row.getTimestamp("placed_at").toInstant(),
            row.getString("status"),
            row.getString("payment_method"),
            new Money(row.getLong("total_paise")),
            row.getString("coupon_code"),
            new Money(row.getLong("discount_paise")),
            new SavedOrder.Address(
                row.getString("deliver_to"),
                row.getString("phone"),
                row.getString("line1"),
                row.getString("line2"),
                row.getString("landmark"),
                row.getString("city"),
                row.getString("state"),
                row.getString("pincode")),
            List.of(),
            List.of()));
  }
}
