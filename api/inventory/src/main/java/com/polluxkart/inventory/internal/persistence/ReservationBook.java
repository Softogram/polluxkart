package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.api.ReservationStatus;
import com.polluxkart.inventory.api.ReserveStock;
import com.polluxkart.inventory.internal.StoredReservation;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reservations and their lines. The stock numbers that they hold change only by movements, which {@code
 * StockMovements} writes in the same transaction.
 */
@Repository
public class ReservationBook {

  private static final String ONE_PER_ORDER = "stock_reservations_one_per_order";

  private final JdbcClient database;

  ReservationBook(JdbcClient database) {
    this.database = database;
  }

  /** A unit of one version of a reservation. */
  public record Line(UUID skuId, int quantity) {}

  /** Where a reservation stands, read while this transaction holds its row. */
  public record Held(ReservationStatus status, UUID orderId, Instant heldUntil) {}

  public Optional<StoredReservation> findByKey(UUID idempotencyKey) {
    return database
        .sql("SELECT * FROM inventory.stock_reservations WHERE idempotency_key = :key")
        .param("key", idempotencyKey)
        .query(ReservationBook::reservation)
        .optional()
        .map(found -> found.withLines(linesOf(found.id())));
  }

  /**
   * A new active reservation, without its lines.
   *
   * @throws DuplicateKeyException when the key, or a live reservation of the order, exists already. A request
   *     with the same key at the same moment waits here until the first one is saved or undone
   */
  public UUID add(
      UUID idempotencyKey, UUID orderId, int holdMinutes, Instant createdAt, Instant heldUntil) {
    return database
        .sql(
            """
            INSERT INTO inventory.stock_reservations
                   (idempotency_key, order_id, status, hold_minutes, created_at, held_until)
            VALUES (:key, :order, 'ACTIVE', :hold, :created, :until)
            RETURNING id
            """)
        .param("key", idempotencyKey)
        .param("order", orderId)
        .param("hold", holdMinutes)
        .param("created", Timestamp.from(createdAt))
        .param("until", Timestamp.from(heldUntil))
        .query(UUID.class)
        .single();
  }

  /** All lines in one statement. */
  public void addLines(UUID reservation, List<ReserveStock.Line> lines) {
    database
        .sql(
            """
            INSERT INTO inventory.stock_reservation_lines (reservation_id, sku_id, quantity)
            SELECT :reservation, sku, quantity FROM unnest(:skus, :quantities) AS line (sku, quantity)
            """)
        .param("reservation", reservation)
        .param("skus", lines.stream().map(line -> line.sku().value()).toArray(UUID[]::new))
        .param("quantities", lines.stream().map(ReserveStock.Line::quantity).toArray(Integer[]::new))
        .update();
  }

  /** Whether the refusal came from the rule that an order holds stock with one reservation at a time. */
  public static boolean isASecondForTheOrder(DuplicateKeyException refused) {
    return refused.getMessage() != null && refused.getMessage().contains(ONE_PER_ORDER);
  }

  /**
   * Takes the lock of the reservation's row, which a second move of it waits for until this transaction
   * ends, and says where it stands. Nothing for a reservation that does not exist.
   */
  public Optional<Held> hold(UUID reservation) {
    return database
        .sql(
            """
            SELECT status, order_id, held_until FROM inventory.stock_reservations
             WHERE id = :id FOR UPDATE
            """)
        .param("id", reservation)
        .query(
            (row, number) ->
                new Held(
                    ReservationStatus.valueOf(row.getString("status")),
                    row.getObject("order_id", UUID.class),
                    row.getTimestamp("held_until").toInstant()))
        .optional();
  }

  /**
   * Moves a reservation whose row this transaction holds, after {@link #hold}. The trigger {@code
   * stock_reservations_one_way} refuses a move that the rules do not allow.
   */
  public void move(UUID reservation, ReservationStatus to) {
    database
        .sql("UPDATE inventory.stock_reservations SET status = :to WHERE id = :id")
        .param("to", to.name())
        .param("id", reservation)
        .update();
  }

  /**
   * Active reservations whose hold ended before {@code before}, the oldest first. It takes no lock: each is
   * looked at again under its own lock before anything changes.
   */
  public List<UUID> activeHeldUntilBefore(Instant before, int most) {
    return database
        .sql(
            """
            SELECT id FROM inventory.stock_reservations
             WHERE status = 'ACTIVE' AND held_until < :before
             ORDER BY held_until, id
             LIMIT :most
            """)
        .param("before", Timestamp.from(before))
        .param("most", most)
        .query(UUID.class)
        .list();
  }

  /** In the order of their versions, as PostgreSQL sorts them, which is the order of the locks. */
  public List<Line> linesOf(UUID reservation) {
    return database
        .sql(
            """
            SELECT sku_id, quantity FROM inventory.stock_reservation_lines
             WHERE reservation_id = :id ORDER BY sku_id
            """)
        .param("id", reservation)
        .query(Line.class)
        .list();
  }

  /** A reservation without its lines yet. */
  private record Row(
      UUID id,
      UUID idempotencyKey,
      UUID orderId,
      ReservationStatus status,
      int holdMinutes,
      Instant heldUntil) {

    StoredReservation withLines(List<Line> lines) {
      Map<UUID, Integer> units = new LinkedHashMap<>();
      lines.forEach(line -> units.put(line.skuId(), line.quantity()));
      return new StoredReservation(
          id, idempotencyKey, orderId, status, holdMinutes, heldUntil, units);
    }
  }

  private static Row reservation(ResultSet row, int number) throws SQLException {
    return new Row(
        row.getObject("id", UUID.class),
        row.getObject("idempotency_key", UUID.class),
        row.getObject("order_id", UUID.class),
        ReservationStatus.valueOf(row.getString("status")),
        row.getInt("hold_minutes"),
        row.getTimestamp("held_until").toInstant());
  }
}
