package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Since #435 the replacement of an order is shipped only as its replacement ship request asked, with the request's
 * key, which the database holds too. Tests that only need an order at REPLACEMENT_SHIPPED, or later, write the request
 * as a row of its own here and make the move, without a challan, a parcel or a sale of the units. The tests of shipping
 * a replacement itself use the admin's address ({@code ReplacementShippingTest}).
 */
public final class ReplacementShipRequestRows {

  private ReplacementShipRequestRows() {}

  /**
   * Writes a replacement ship request of the order at REPLACEMENT_DUE, naming the reservation of its replacement, and
   * answers with its key, which the move to REPLACEMENT_SHIPPED carries.
   */
  public static UUID write(JdbcTemplate database, OrderId order, UserId admin) {
    return write(
        database,
        order,
        admin,
        ShipRequestRows.NO_COURIER,
        "WALKED-" + UUID.randomUUID().toString().substring(0, 8),
        TypedEwayBills.next());
  }

  /**
   * The same with this courier and tracking number, as a shipping of the replacement writes it before its first step:
   * a shipping that stopped there, which the same parcel finishes.
   */
  static UUID write(JdbcTemplate database, OrderId order, UserId admin, UUID courier, String trackingNumber) {
    return write(database, order, admin, courier, trackingNumber, null);
  }

  /** The same with the number of its e-way bill, or none (#431). */
  static UUID write(
      JdbcTemplate database,
      OrderId order,
      UserId admin,
      UUID courier,
      String trackingNumber,
      @Nullable String ewayBillNumber) {
    UUID key = UUID.randomUUID();
    database.update(
        """
        INSERT INTO orders.replacement_ship_requests
            (order_id, request_key, courier_id, tracking_number, eway_bill_number, reservation_id, asked_by, asked_at)
        SELECT order_id, ?, ?, ?, ?, reservation_id, ?, ? FROM orders.replacements WHERE order_id = ?
        """,
        key,
        courier,
        trackingNumber,
        ewayBillNumber,
        admin.value(),
        Timestamp.from(Instant.now()),
        order.value());
    return key;
  }
}
