package com.polluxkart.review.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** What each account received, as order said when it marked an order delivered. A row never changes. */
@Repository
public class PurchaseBook {

  /** One line of a delivered order. */
  public record Purchase(
      UUID order, UUID sku, UUID user, UUID product, String version, Instant deliveredAt) {}

  private final JdbcClient database;

  PurchaseBook(JdbcClient database) {
    this.database = database;
  }

  /** A line that is here already stays as it is, so the same delivery told twice is written once. */
  public void add(Purchase purchase) {
    database
        .sql(
            """
            INSERT INTO review.purchases (order_id, sku_id, user_id, product_id, version, delivered_at)
            VALUES (:order, :sku, :user, :product, :version, :at)
            ON CONFLICT (order_id, sku_id) DO NOTHING
            """)
        .param("order", purchase.order())
        .param("sku", purchase.sku())
        .param("user", purchase.user())
        .param("product", purchase.product())
        .param("version", purchase.version())
        .param("at", Timestamp.from(purchase.deliveredAt()))
        .update();
  }

  /** The newest delivery of the product to the account, which a new review points at. */
  public Optional<Purchase> newest(UUID user, UUID product) {
    return database
        .sql(
            """
            SELECT order_id AS "order", sku_id AS sku, user_id AS "user", product_id AS product, version,
                   delivered_at
              FROM review.purchases
             WHERE user_id = :user AND product_id = :product
             ORDER BY delivered_at DESC, order_id DESC, sku_id DESC
             LIMIT 1
            """)
        .param("user", user)
        .param("product", product)
        .query(Purchase.class)
        .optional();
  }

  /** With every review that points at them, by the database's foreign key. Returns how many there were. */
  public int deleteOf(UUID user) {
    return database.sql("DELETE FROM review.purchases WHERE user_id = :user").param("user", user).update();
  }
}
