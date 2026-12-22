package com.polluxkart.cart.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** An account's cart as the rows have it, for its owner's copy of their data. It changes nothing. */
@Repository
public class CartRecords {

  /** @param lines the newest first */
  public record Kept(Instant createdAt, Instant changedAt, List<Line> lines) {}

  public record Line(UUID sku, int quantity, Instant addedAt) {}

  private record Row(
      Timestamp createdAt, Timestamp changedAt, UUID sku, Integer quantity, Timestamp addedAt) {}

  private final JdbcClient database;

  CartRecords(JdbcClient database) {
    this.database = database;
  }

  /** One query, so the cart and its lines are of the same moment. */
  public Optional<Kept> ofAccount(UUID user) {
    List<Row> rows =
        database
            .sql(
                """
                SELECT cart.created_at, cart.changed_at, item.sku_id AS sku, item.quantity, item.added_at
                  FROM cart.carts cart LEFT JOIN cart.cart_items item ON item.cart_id = cart.id
                 WHERE cart.user_id = :user
                 ORDER BY item.added_at DESC, item.sku_id
                """)
            .param("user", user)
            .query(Row.class)
            .list();
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Row first = rows.getFirst();
    return Optional.of(
        new Kept(
            first.createdAt().toInstant(),
            first.changedAt().toInstant(),
            rows.stream()
                .filter(row -> row.sku() != null)
                .map(row -> new Line(row.sku(), row.quantity(), row.addedAt().toInstant()))
                .toList()));
  }
}
