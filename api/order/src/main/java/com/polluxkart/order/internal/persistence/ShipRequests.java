package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.Charge;
import com.polluxkart.order.internal.OrderErrorCode;
import com.polluxkart.order.internal.GstRate;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.ShipRequest;
import com.polluxkart.order.internal.ShippingInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The ship requests of orders (#149), and what shipping reads of an order. A request is written once, under the lock of
 * its order, and the database refuses to change or delete it.
 */
@Repository
public class ShipRequests {

  private final JdbcClient database;

  ShipRequests(JdbcClient database) {
    this.database = database;
  }

  /** The ship request of the order, once an admin began shipping it. */
  public Optional<ShipRequest> of(OrderId order) {
    return database
        .sql(
            """
            SELECT order_id, request_key, courier_id, tracking_number, eway_bill_number, asked_by, asked_at
              FROM orders.ship_requests
             WHERE order_id = :order
            """)
        .param("order", order.value())
        .query((row, number) -> request(row))
        .optional();
  }

  /** The ship requests of these orders, with one query. */
  public Map<OrderId, ShipRequest> of(List<OrderId> orders) {
    var found = new HashMap<OrderId, ShipRequest>();
    if (orders.isEmpty()) {
      return found;
    }
    database
        .sql(
            """
            SELECT order_id, request_key, courier_id, tracking_number, eway_bill_number, asked_by, asked_at
              FROM orders.ship_requests
             WHERE order_id IN (:orders)
            """)
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query((row, number) -> request(row))
        .list()
        .forEach(request -> found.put(request.order(), request));
    return found;
  }

  /**
   * Writes the request. Call it in a transaction that holds the order with {@link StatusHistory#hold}, after reading
   * that it is packed and has no request; the database refuses it otherwise.
   *
   * @throws ServiceException {@code eway_bill_number_used} when another parcel names its e-way bill number. The
   *     transaction cannot go on then
   */
  public void write(ShipRequest request) {
    try {
      database
          .sql(
              """
              INSERT INTO orders.ship_requests
                  (order_id, request_key, courier_id, tracking_number, eway_bill_number, asked_by, asked_at)
              VALUES (:order, :key, :courier, :number, :ewayBill, :by, :at)
              """)
          .param("order", request.order().value())
          .param("key", request.key())
          .param("courier", request.courier().value())
          .param("number", request.trackingNumber())
          .param("ewayBill", request.ewayBillNumber())
          .param("by", request.askedBy().value())
          .param("at", Timestamp.from(request.askedAt()))
          .update();
    } catch (DuplicateKeyException refused) {
      throw usedNumber(refused);
    }
  }

  /**
   * The refusal of a request whose e-way bill number another parcel names, in either table of requests: the key of
   * {@code orders.eway_bill_numbers} keeps one number for one parcel (#431). Any other refusal stays as it was.
   */
  static RuntimeException usedNumber(DuplicateKeyException refused) {
    if (String.valueOf(refused.getMostSpecificCause().getMessage()).contains(ONE_NUMBER_ONE_PARCEL)) {
      return new ServiceException(
          OrderErrorCode.EWAY_BILL_NUMBER_USED, "another parcel names this e-way bill number", refused);
    }
    return refused;
  }

  /** The rule of the database that keeps one e-way bill number for one parcel, as its refusal names it. */
  private static final String ONE_NUMBER_ONE_PARCEL = "eway_bill_numbers_pkey";

  /** The order as it was placed, for its invoice; nothing for an order that does not exist. */
  public Optional<ShippingInvoice.Stored> forInvoice(OrderId order) {
    List<ShippingInvoice.Line> lines =
        database
            .sql(
                """
                SELECT name, brand, choices, hsn_code, gst_rate_bps, unit_price_paise, quantity, amount_paise,
                       discount_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise
                  FROM orders.order_items WHERE order_id = :order ORDER BY position
                """)
            .param("order", order.value())
            .query(
                (row, number) ->
                    new ShippingInvoice.Line(
                        row.getString("name"),
                        row.getString("brand"),
                        row.getString("choices"),
                        row.getString("hsn_code"),
                        new GstRate(row.getInt("gst_rate_bps")),
                        money(row, "unit_price_paise"),
                        row.getInt("quantity"),
                        money(row, "amount_paise"),
                        money(row, "discount_paise"),
                        money(row, "taxable_paise"),
                        money(row, "cgst_paise"),
                        money(row, "sgst_paise"),
                        money(row, "igst_paise")))
            .list();
    return database
        .sql(
            """
            SELECT number, placed_at, payment_method, deliver_to, line1, line2, city, state, pincode, shop_state,
                   place_of_supply,
                   discount_paise, total_paise, taxable_paise, cgst_paise, sgst_paise, igst_paise,
                   delivery_fee_paise, delivery_taxable_paise, delivery_cgst_paise, delivery_sgst_paise,
                   delivery_igst_paise, cash_fee_paise, cash_fee_taxable_paise, cash_fee_cgst_paise,
                   cash_fee_sgst_paise, cash_fee_igst_paise
              FROM orders.orders WHERE id = :order
            """)
        .param("order", order.value())
        .query(
            (row, number) ->
                new ShippingInvoice.Stored(
                    row.getString("number"),
                    row.getTimestamp("placed_at").toInstant(),
                    PaymentMethod.valueOf(row.getString("payment_method")),
                    row.getString("deliver_to"),
                    row.getString("line1"),
                    row.getString("line2"),
                    row.getString("city"),
                    IndianState.valueOf(row.getString("state")),
                    row.getString("pincode"),
                    IndianState.valueOf(row.getString("shop_state")),
                    IndianState.valueOf(row.getString("place_of_supply")),
                    lines,
                    money(row, "discount_paise"),
                    money(row, "total_paise"),
                    money(row, "taxable_paise"),
                    money(row, "cgst_paise"),
                    money(row, "sgst_paise"),
                    money(row, "igst_paise"),
                    charge(row, "delivery_fee_paise", "delivery_"),
                    charge(row, "cash_fee_paise", "cash_fee_")))
        .optional();
  }

  /** The number and the status of each of these orders, with one query. */
  public Map<OrderId, Numbered> statusesOf(List<OrderId> orders) {
    var found = new HashMap<OrderId, Numbered>();
    if (orders.isEmpty()) {
      return found;
    }
    database
        .sql("SELECT id, number, status FROM orders.orders WHERE id IN (:orders)")
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query(
            (row, number) ->
                Map.entry(
                    new OrderId(row.getObject("id", UUID.class)),
                    new Numbered(row.getString("number"), OrderStatus.valueOf(row.getString("status")))))
        .list()
        .forEach(entry -> found.put(entry.getKey(), entry.getValue()));
    return found;
  }

  /** An order's number and where it stands. */
  public record Numbered(String number, OrderStatus status) {}

  private static ShipRequest request(ResultSet row) throws SQLException {
    return new ShipRequest(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getObject("request_key", UUID.class),
        new CourierId(row.getObject("courier_id", UUID.class)),
        row.getString("tracking_number"),
        row.getString("eway_bill_number"),
        new UserId(row.getObject("asked_by", UUID.class)),
        row.getTimestamp("asked_at").toInstant());
  }

  private static Money money(ResultSet row, String column) throws SQLException {
    return new Money(row.getLong(column));
  }

  private static Charge charge(ResultSet row, String amount, String prefix) throws SQLException {
    return new Charge(
        money(row, amount),
        money(row, prefix + "taxable_paise"),
        money(row, prefix + "cgst_paise"),
        money(row, prefix + "sgst_paise"),
        money(row, prefix + "igst_paise"));
  }
}
