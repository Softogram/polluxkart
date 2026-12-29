package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.CashPayback;
import com.polluxkart.order.internal.OrderStatus;
import com.polluxkart.order.internal.PaybackWay;
import com.polluxkart.order.internal.PaymentMethod;
import com.polluxkart.order.internal.PaymentStatus;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The cash of returned orders paid in cash that the shop paid back (#402): one row for each order, written once under
 * the order's lock, which the database refuses to change but for forgetting where the money went, and to delete.
 */
@Repository
public class CashPaybackBook {

  private final JdbcClient database;

  CashPaybackBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * An order as recording its payback needs it.
   *
   * @param number such as PK2612-00042, the subject of the audit entry
   * @param total what its shopper paid, the cash that is owed
   */
  public record Held(OrderStatus status, PaymentMethod method, PaymentStatus payment, String number, Money total) {}

  /**
   * The order, with its row locked until the transaction ends: the same lock as every move of it and the record of
   * its cash, so that they take turns, and each reads what the other did. Call it in a transaction. Nothing when no
   * order has this id.
   */
  public Optional<Held> hold(OrderId order) {
    return database
        .sql(
            """
            SELECT status, payment_method, payment_status, number, total_paise FROM orders.orders
             WHERE id = :order FOR UPDATE
            """)
        .param("order", order.value())
        .query(
            (row, number) ->
                new Held(
                    OrderStatus.valueOf(row.getString("status")),
                    PaymentMethod.valueOf(row.getString("payment_method")),
                    PaymentStatus.valueOf(row.getString("payment_status")),
                    row.getString("number"),
                    new Money(row.getLong("total_paise"))))
        .optional();
  }

  /** The payback of the order, once an admin recorded it. */
  public Optional<CashPayback> of(OrderId order) {
    return database
        .sql(SELECTED + " WHERE order_id = :order")
        .param("order", order.value())
        .query((row, number) -> payback(row))
        .optional();
  }

  /** The payback that this key recorded, of whichever order. */
  public Optional<CashPayback> withKey(UUID key) {
    return database
        .sql(SELECTED + " WHERE payback_key = :key")
        .param("key", key)
        .query((row, number) -> payback(row))
        .optional();
  }

  /**
   * Every payback of the orders of an account, with the number of its order, the newest first, for the shopper's
   * copy of their data (#166).
   */
  public List<Numbered> ofShopper(UserId shopper) {
    return database
        .sql(
            """
            SELECT o.number, p.order_id, p.payback_key, p.amount_paise, p.way, p.upi_id, p.account_number, p.ifsc,
                   p.reference, p.paid_back_by, p.paid_back_at, p.forgotten_at
              FROM orders.cash_paybacks p JOIN orders.orders o ON o.id = p.order_id
             WHERE o.user_id = :shopper
             ORDER BY p.paid_back_at DESC, p.order_id
            """)
        .param("shopper", shopper.value())
        .query((row, number) -> new Numbered(row.getString("number"), payback(row)))
        .list();
  }

  /** A payback with the number of its order. */
  public record Numbered(String number, CashPayback payback) {}

  /** Writes the record. Only under {@link #hold}, after {@link #of} found none. */
  public void write(CashPayback payback) {
    CashPayback.Sent sent = payback.sent();
    database
        .sql(
            """
            INSERT INTO orders.cash_paybacks (order_id, payback_key, amount_paise, way, upi_id, account_number, ifsc,
                                              reference, paid_back_by, paid_back_at)
            VALUES (:order, :key, :amount, :way, :upi, :account, :ifsc, :reference, :by, :at)
            """)
        .param("order", payback.order().value())
        .param("key", payback.key())
        .param("amount", sent.amount().paise())
        .param("way", sent.way().name())
        .param("upi", sent.upiId())
        .param("account", sent.accountNumber())
        .param("ifsc", sent.ifsc())
        .param("reference", sent.reference())
        .param("by", payback.by().value())
        .param("at", Timestamp.from(payback.at()))
        .update();
  }

  /**
   * Forgets where the money of every payback of the account's orders went (#167), at that moment: the UPI ID, the
   * account number and the IFSC. What was sent, how, the bank's reference, the admin and the moment stay. A second
   * call finds nothing more to forget. Answers how many were forgotten.
   */
  public int forgetOf(UserId shopper, Instant at) {
    return database
        .sql(
            """
            UPDATE orders.cash_paybacks p SET upi_id = NULL, account_number = NULL, ifsc = NULL, forgotten_at = :at
              FROM orders.orders o
             WHERE o.id = p.order_id AND o.user_id = :shopper AND p.forgotten_at IS NULL
            """)
        .param("shopper", shopper.value())
        .param("at", Timestamp.from(at))
        .update();
  }

  private static final String SELECTED =
      """
      SELECT order_id, payback_key, amount_paise, way, upi_id, account_number, ifsc, reference, paid_back_by,
             paid_back_at, forgotten_at
        FROM orders.cash_paybacks
      """;

  private static CashPayback payback(ResultSet row) throws SQLException {
    Timestamp forgotten = row.getTimestamp("forgotten_at");
    return new CashPayback(
        new OrderId(row.getObject("order_id", UUID.class)),
        row.getObject("payback_key", UUID.class),
        new CashPayback.Sent(
            new Money(row.getLong("amount_paise")),
            PaybackWay.valueOf(row.getString("way")),
            row.getString("upi_id"),
            row.getString("account_number"),
            row.getString("ifsc"),
            row.getString("reference")),
        new UserId(row.getObject("paid_back_by", UUID.class)),
        row.getTimestamp("paid_back_at").toInstant(),
        forgotten == null ? null : forgotten.toInstant());
  }
}
