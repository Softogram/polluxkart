package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Since #149 a packed order is shipped only as its ship request asked, with the request's key, which the database
 * holds too. Tests that only need an order at SHIPPED, or later, write the request as a row of its own here and make
 * the move, without an invoice, a parcel or a sale of the units. The tests of shipping itself use the admin's address.
 */
public final class ShipRequestRows {

  /** A courier that nobody added: the order's table does not reach the shipping service's couriers. */
  static final UUID NO_COURIER = UUID.fromString("00000000-0000-4000-8000-000000000149");

  private ShipRequestRows() {}

  /** Writes a ship request of the packed order, and answers with its key, which the move to SHIPPED carries. */
  public static UUID write(JdbcTemplate database, OrderId order, UserId admin) {
    return write(database, order, admin, NO_COURIER, "WALKED-" + UUID.randomUUID().toString().substring(0, 8));
  }

  /**
   * The same with this courier and tracking number, as a shipping writes it before its first step: a shipping that
   * stopped there, which the same parcel finishes.
   */
  static UUID write(JdbcTemplate database, OrderId order, UserId admin, UUID courier, String trackingNumber) {
    UUID key = UUID.randomUUID();
    database.update(
        """
        INSERT INTO orders.ship_requests (order_id, request_key, courier_id, tracking_number, asked_by, asked_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        order.value(),
        key,
        courier,
        trackingNumber,
        admin.value(),
        Timestamp.from(Instant.now()));
    return key;
  }

  /** An admin's move of the packed order to SHIPPED, after its ship request: what a test walks, and nothing else. */
  public static Moved ship(OrderStates states, JdbcTemplate database, OrderId order, UserId admin) {
    UUID key = write(database, order, admin);
    return states.move(new Move(order, OrderStatus.PACKED, OrderStatus.SHIPPED, Mover.admin(admin), null, key));
  }
}
