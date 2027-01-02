package com.polluxkart.order.internal.persistence;

import com.polluxkart.order.internal.OrderParcel;
import com.polluxkart.order.internal.TrackingCorrection;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The corrections of the tracking numbers of orders' parcels (#453): written under the order's lock, and never changed
 * or deleted. The database refuses one of a parcel that is not on its way, and one that does not start from the
 * number now.
 */
@Repository
public class TrackingCorrections {

  private static final String SELECTED =
      """
      SELECT id, correction_key, order_id, parcel, position, from_number, to_number, corrected_by, corrected_at
        FROM orders.tracking_corrections
      """;

  private final JdbcClient database;

  TrackingCorrections(JdbcClient database) {
    this.database = database;
  }

  /** Writes the correction. Call it in the transaction that holds the order's lock. */
  public void write(TrackingCorrection made) {
    database
        .sql(
            """
            INSERT INTO orders.tracking_corrections
                   (id, correction_key, order_id, parcel, position, from_number, to_number, corrected_by, corrected_at)
            VALUES (:id, :key, :order, :parcel, :position, :from, :to, :by, :at)
            """)
        .param("id", made.id())
        .param("key", made.key())
        .param("order", made.order().value())
        .param("parcel", made.parcel().name())
        .param("position", made.position())
        .param("from", made.from())
        .param("to", made.to())
        .param("by", made.by().value())
        .param("at", Timestamp.from(made.at()))
        .update();
  }

  /** The correction that this key made, of whichever order. */
  public Optional<TrackingCorrection> withKey(UUID key) {
    return database
        .sql(SELECTED + " WHERE correction_key = :key")
        .param("key", key)
        .query(TrackingCorrections::read)
        .optional();
  }

  public Optional<TrackingCorrection> withId(UUID id) {
    return database.sql(SELECTED + " WHERE id = :id").param("id", id).query(TrackingCorrections::read).optional();
  }

  /** Every correction of the order, of both parcels, the oldest first. */
  public List<TrackingCorrection> of(OrderId order) {
    return database
        .sql(SELECTED + " WHERE order_id = :order ORDER BY corrected_at, parcel, position")
        .param("order", order.value())
        .query(TrackingCorrections::read)
        .list();
  }

  /** Every correction of one parcel of the order, in the order that they were made. */
  public List<TrackingCorrection> of(OrderId order, OrderParcel parcel) {
    return database
        .sql(SELECTED + " WHERE order_id = :order AND parcel = :parcel ORDER BY position")
        .param("order", order.value())
        .param("parcel", parcel.name())
        .query(TrackingCorrections::read)
        .list();
  }

  private static TrackingCorrection read(ResultSet row, int number) throws SQLException {
    return new TrackingCorrection(
        row.getObject("id", UUID.class),
        row.getObject("correction_key", UUID.class),
        new OrderId(row.getObject("order_id", UUID.class)),
        OrderParcel.valueOf(row.getString("parcel")),
        row.getInt("position"),
        row.getString("from_number"),
        row.getString("to_number"),
        new UserId(row.getObject("corrected_by", UUID.class)),
        row.getTimestamp("corrected_at").toInstant());
  }
}
