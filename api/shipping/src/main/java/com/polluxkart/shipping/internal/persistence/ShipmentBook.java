package com.polluxkart.shipping.internal.persistence;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.internal.Courier;
import com.polluxkart.shipping.internal.CourierStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The parcels that left. The shop may add one and read them, and the database refuses it a change or a delete. */
@Repository
public class ShipmentBook {

  private final JdbcClient database;

  ShipmentBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * A parcel as it was recorded, with its courier as it is now.
   *
   * @param trackingNumber the number that it left with, which never changes
   * @param shownNumber the number of its last correction (#453), or the number that it left with
   */
  public record Saved(
      UUID id,
      UUID orderId,
      UUID shippingKey,
      Courier courier,
      String trackingNumber,
      String shownNumber,
      Instant recordedAt,
      @Nullable Instant deliveredAt,
      @Nullable Instant sentBackAt) {}

  private static final String SAVED =
      """
      SELECT s.id, s.order_id, s.shipping_key, s.tracking_number, s.recorded_at, s.delivered_at, s.sent_back_at,
             coalesce((SELECT t.to_number FROM shipping.tracking_corrections t
                        WHERE t.shipment_id = s.id ORDER BY t.position DESC LIMIT 1),
                      s.tracking_number) AS shown_number,
             c.id AS courier_id, c.version, c.name, c.tracking_page, c.status
        FROM shipping.shipments s JOIN shipping.couriers c ON c.id = s.courier_id
      """;

  private static final RowMapper<Saved> ROW =
      (row, number) ->
          new Saved(
              row.getObject("id", UUID.class),
              row.getObject("order_id", UUID.class),
              row.getObject("shipping_key", UUID.class),
              new Courier(
                  row.getObject("courier_id", UUID.class),
                  row.getLong("version"),
                  row.getString("name"),
                  row.getString("tracking_page"),
                  CourierStatus.valueOf(row.getString("status"))),
              row.getString("tracking_number"),
              row.getString("shown_number"),
              row.getTimestamp("recorded_at").toInstant(),
              Optional.ofNullable(row.getTimestamp("delivered_at")).map(Timestamp::toInstant).orElse(null),
              Optional.ofNullable(row.getTimestamp("sent_back_at")).map(Timestamp::toInstant).orElse(null));

  /**
   * Adds the parcel, or nothing when its key, or a parcel of its order that is on its way, is there already. A repeat
   * at the same moment waits for the first and then adds nothing.
   */
  public void add(UUID order, UUID key, UUID courier, String trackingNumber, Instant at) {
    database
        .sql(
            """
            INSERT INTO shipping.shipments (order_id, shipping_key, courier_id, tracking_number, recorded_at)
            VALUES (:order, :key, :courier, :number, :at)
            ON CONFLICT DO NOTHING
            """)
        .param("order", order)
        .param("key", key)
        .param("courier", courier)
        .param("number", trackingNumber)
        .param("at", Timestamp.from(at))
        .update();
  }

  /**
   * Marks the order's parcel of this key delivered at this moment, while it is on its way. Nothing changes otherwise.
   * The database allows one change of a parcel, once: delivered, or come back.
   */
  public void markDelivered(UUID order, UUID key, Instant at) {
    database
        .sql(
            """
            UPDATE shipping.shipments SET status = 'DELIVERED', delivered_at = :at
             WHERE order_id = :order AND shipping_key = :key AND status = 'IN_TRANSIT'
            """)
        .param("order", order)
        .param("key", key)
        .param("at", Timestamp.from(at))
        .update();
  }

  /**
   * Marks the order's parcel on its way as come back undelivered at this moment (#152). Nothing changes for an order
   * that has no parcel on its way.
   */
  public void markSentBack(UUID order, Instant at) {
    database
        .sql(
            """
            UPDATE shipping.shipments SET status = 'SENT_BACK', sent_back_at = :at
             WHERE order_id = :order AND status = 'IN_TRANSIT'
            """)
        .param("order", order)
        .param("at", Timestamp.from(at))
        .update();
  }

  /** A correction of a parcel's tracking number (#453), as it was recorded. */
  public record Correction(UUID key, UUID shipment, int position, String from, String to) {}

  /**
   * Adds the correction, or nothing when its key, or its position of the parcel, is there already. The database
   * refuses one that does not start from the parcel's number now.
   */
  public void addCorrection(Correction correction, Instant at) {
    database
        .sql(
            """
            INSERT INTO shipping.tracking_corrections
                   (correction_key, shipment_id, position, from_number, to_number, corrected_at)
            VALUES (:key, :shipment, :position, :from, :to, :at)
            ON CONFLICT DO NOTHING
            """)
        .param("key", correction.key())
        .param("shipment", correction.shipment())
        .param("position", correction.position())
        .param("from", correction.from())
        .param("to", correction.to())
        .param("at", Timestamp.from(at))
        .update();
  }

  public Optional<Correction> correctionWithKey(UUID key) {
    return database
        .sql(
            """
            SELECT correction_key, shipment_id, position, from_number, to_number FROM shipping.tracking_corrections
             WHERE correction_key = :key
            """)
        .param("key", key)
        .query(
            (row, number) ->
                new Correction(
                    row.getObject("correction_key", UUID.class),
                    row.getObject("shipment_id", UUID.class),
                    row.getInt("position"),
                    row.getString("from_number"),
                    row.getString("to_number")))
        .optional();
  }

  public Optional<Saved> withKey(UUID key) {
    return database.sql(SAVED + " WHERE s.shipping_key = :key").param("key", key).query(ROW).optional();
  }

  /** The parcels of these orders, the oldest first, with one query. */
  public List<Saved> of(List<OrderId> orders) {
    if (orders.isEmpty()) {
      return List.of();
    }
    return database
        .sql(SAVED + " WHERE s.order_id IN (:orders) ORDER BY s.recorded_at, s.id")
        .param("orders", orders.stream().map(OrderId::value).toList())
        .query(ROW)
        .list();
  }
}
