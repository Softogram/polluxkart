package com.polluxkart.inventory.internal.persistence;

import com.polluxkart.inventory.internal.Cause;
import com.polluxkart.inventory.internal.Movement;
import com.polluxkart.inventory.internal.Reason;
import com.polluxkart.inventory.internal.Stock;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The stock numbers and their history. A number changes only by a movement: the database applies each
 * movement to its stock row as it saves it (see the migration that creates the tables), and the shop has
 * no right to change a stock row itself.
 */
@Repository
public class StockBook {

  /** The rules of inventory.stock. A movement that would break one is refused with its change. */
  private static final Set<String> STOCK_RULES =
      Set.of(
          "stock_on_hand_not_negative", "stock_reserved_not_negative", "stock_reserved_within_on_hand");

  private static final String HISTORY =
      "SELECT * FROM inventory.stock_movements WHERE sku_id = :sku ORDER BY id DESC LIMIT :limit";

  private static final String HISTORY_BEFORE =
      """
      SELECT * FROM inventory.stock_movements WHERE sku_id = :sku AND id < :before
       ORDER BY id DESC LIMIT :limit
      """;

  private final JdbcClient database;

  StockBook(JdbcClient database) {
    this.database = database;
  }

  /** Only those that have had a movement. */
  public List<Stock> stockOf(Collection<UUID> skus) {
    return database
        .sql("SELECT sku_id, on_hand, reserved FROM inventory.stock WHERE sku_id = ANY (:skus)")
        .param("skus", skus.toArray(UUID[]::new))
        .query(Stock.class)
        .list();
  }

  public Optional<Movement> findByKey(UUID idempotencyKey) {
    return database
        .sql("SELECT * FROM inventory.stock_movements WHERE idempotency_key = :key")
        .param("key", idempotencyKey)
        .query(StockBook::movement)
        .optional();
  }

  /**
   * Saves the change, and with it the new numbers. Returns nothing when a number would fall below zero
   * or below what is held for orders. PostgreSQL then accepts nothing more in this transaction.
   *
   * @throws DuplicateKeyException when a movement with this key came at the same moment
   */
  public Optional<Movement> write(Movement.Change change) {
    try {
      return Optional.of(
          database
              .sql(
                  """
                  INSERT INTO inventory.stock_movements
                         (sku_id, reason, cause, delta_on_hand, delta_reserved, actor_id, order_id, note,
                          idempotency_key)
                  VALUES (:sku, :reason, :cause, :delta, :held, :actor, :order, :note, :key)
                  RETURNING *
                  """)
              .param("sku", change.skuId())
              .param("reason", change.reason().name())
              .param("cause", change.cause() == null ? null : change.cause().name())
              .param("delta", change.deltaOnHand())
              .param("held", change.deltaReserved())
              .param("actor", change.actorId())
              .param("order", change.orderId())
              .param("note", change.note())
              .param("key", change.idempotencyKey())
              .query(StockBook::movement)
              .single());
    } catch (DuplicateKeyException sameMoment) {
      throw sameMoment;
    } catch (DataIntegrityViolationException refused) {
      if (breaksAStockRule(refused)) {
        return Optional.empty();
      }
      throw refused;
    }
  }

  /** Newest first. */
  public List<Movement> history(UUID sku, @Nullable UUID before, int limit) {
    var query =
        before == null
            ? database.sql(HISTORY)
            : database.sql(HISTORY_BEFORE).param("before", before);
    return query.param("sku", sku).param("limit", limit).query(StockBook::movement).list();
  }

  private static boolean breaksAStockRule(DataIntegrityViolationException refused) {
    String message = String.valueOf(refused.getMostSpecificCause().getMessage());
    return STOCK_RULES.stream().anyMatch(rule -> message.contains("\"" + rule + "\""));
  }

  private static Movement movement(ResultSet row, int number) throws SQLException {
    String cause = row.getString("cause");
    return new Movement(
        row.getObject("id", UUID.class),
        row.getTimestamp("created_at").toInstant(),
        row.getObject("sku_id", UUID.class),
        Reason.valueOf(row.getString("reason")),
        cause == null ? null : Cause.valueOf(cause),
        row.getInt("delta_on_hand"),
        row.getInt("delta_reserved"),
        row.getInt("on_hand_after"),
        row.getInt("reserved_after"),
        row.getObject("actor_id", UUID.class),
        row.getObject("order_id", UUID.class),
        row.getString("note"),
        row.getObject("idempotency_key", UUID.class));
  }
}
