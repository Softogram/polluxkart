package com.polluxkart.order.internal.persistence;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.order.internal.ReplacementShipRequest;
import com.polluxkart.order.internal.ShipRequest;
import com.polluxkart.shared.OrderId;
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
 * The ship requests of replacements (#435), one for each order at most. A request is written once, under the lock of
 * its order, and the database refuses to change or delete it.
 */
@Repository
public class ReplacementShipRequests {

  private static final String COLUMNS =
      "order_id, request_key, courier_id, tracking_number, eway_bill_number, reservation_id, asked_by, asked_at";

  private final JdbcClient database;

  ReplacementShipRequests(JdbcClient database) {
    this.database = database;
  }

  /** The request of the order's replacement, once an admin began shipping it. */
  public Optional<ReplacementShipRequest> of(OrderId order) {
    return database
        .sql("SELECT " + COLUMNS + " FROM orders.replacement_ship_requests WHERE order_id = :order")
        .param("order", order.value())
        .query((row, number) -> request(row))
        .optional();
  }

  /** The requests of these orders' replacements, with one query. */
  public Map<OrderId, ReplacementShipRequest> of(List<OrderId> orders) {
    var found = new HashMap<OrderId, ReplacementShipRequest>();
    if (orders.isEmpty()) {
      return found;
    }
    database
        .sql("SELECT " + COLUMNS + " FROM orders.replacement_ship_requests WHERE order_id IN (:orders)")
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query((row, number) -> request(row))
        .list()
        .forEach(request -> found.put(request.request().order(), request));
    return found;
  }

  /**
   * Writes the request. Call it in a transaction that holds the order with {@link StatusHistory#hold}, after reading
   * that its replacement is due and has no request; the database refuses it otherwise.
   *
   * @throws com.polluxkart.shared.ServiceException {@code eway_bill_number_used} when another parcel names its e-way
   *     bill number. The transaction cannot go on then
   */
  public void write(ReplacementShipRequest written) {
    ShipRequest request = written.request();
    try {
      database
          .sql(
              """
              INSERT INTO orders.replacement_ship_requests
                  (order_id, request_key, courier_id, tracking_number, eway_bill_number, reservation_id, asked_by,
                   asked_at)
              VALUES (:order, :key, :courier, :number, :ewayBill, :reservation, :by, :at)
              """)
          .param("order", request.order().value())
          .param("key", request.key())
          .param("courier", request.courier().value())
          .param("number", request.trackingNumber())
          .param("ewayBill", request.ewayBillNumber())
          .param("reservation", written.reservation().value())
          .param("by", request.askedBy().value())
          .param("at", Timestamp.from(request.askedAt()))
          .update();
    } catch (DuplicateKeyException refused) {
      throw ShipRequests.usedNumber(refused);
    }
  }

  private static ReplacementShipRequest request(ResultSet row) throws SQLException {
    return new ReplacementShipRequest(
        new ShipRequest(
            new OrderId(row.getObject("order_id", UUID.class)),
            row.getObject("request_key", UUID.class),
            new CourierId(row.getObject("courier_id", UUID.class)),
            row.getString("tracking_number"),
            row.getString("eway_bill_number"),
            new UserId(row.getObject("asked_by", UUID.class)),
            row.getTimestamp("asked_at").toInstant()),
        new ReservationId(row.getObject("reservation_id", UUID.class)));
  }
}
