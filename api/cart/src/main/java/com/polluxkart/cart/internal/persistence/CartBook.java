package com.polluxkart.cart.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The carts and their lines. A cart is found by the hash of its token, and only while it is younger than the
 * moment given, so a cart that is too old is gone for the shopper also before the job deletes it.
 */
@Repository
public class CartBook {

  /** One version in a cart. */
  public record Line(UUID sku, int quantity) {}

  private final JdbcClient database;

  CartBook(JdbcClient database) {
    this.database = database;
  }

  /** The newest line first, with one query. */
  public List<Line> linesOf(byte[] tokenHash, Instant changedAfter) {
    return database
        .sql(
            """
            SELECT item.sku_id AS sku, item.quantity
              FROM cart.carts cart JOIN cart.cart_items item ON item.cart_id = cart.id
             WHERE cart.token_hash = :hash AND cart.changed_at > :after
             ORDER BY item.added_at DESC, item.sku_id
            """)
        .param("hash", tokenHash)
        .param("after", Timestamp.from(changedAfter))
        .query(Line.class)
        .list();
  }

  /**
   * Holds the cart until the transaction ends, so that every change of one cart waits for the one before it. Run
   * it before reading anything else of the cart.
   */
  public Optional<UUID> hold(byte[] tokenHash, Instant changedAfter) {
    return database
        .sql(
            """
            SELECT id FROM cart.carts
             WHERE token_hash = :hash AND changed_at > :after
               FOR UPDATE
            """)
        .param("hash", tokenHash)
        .param("after", Timestamp.from(changedAfter))
        .query(UUID.class)
        .optional();
  }

  /** A new cart of a guest, held until the transaction ends. */
  public UUID create(byte[] tokenHash, Instant now) {
    return database
        .sql(
            """
            INSERT INTO cart.carts (token_hash, created_at, changed_at)
            VALUES (:hash, :now, :now)
            RETURNING id
            """)
        .param("hash", tokenHash)
        .param("now", Timestamp.from(now))
        .query(UUID.class)
        .single();
  }

  /** How many of this version the cart holds, or nothing. */
  public Optional<Integer> quantityOf(UUID cart, UUID sku) {
    return database
        .sql("SELECT quantity FROM cart.cart_items WHERE cart_id = :cart AND sku_id = :sku")
        .param("cart", cart)
        .param("sku", sku)
        .query(Integer.class)
        .optional();
  }

  public int lineCount(UUID cart) {
    return database
        .sql("SELECT count(*) FROM cart.cart_items WHERE cart_id = :cart")
        .param("cart", cart)
        .query(Integer.class)
        .single();
  }

  public void addLine(UUID cart, UUID sku, int quantity, Instant now) {
    database
        .sql(
            """
            INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at)
            VALUES (:cart, :sku, :quantity, :now)
            """)
        .param("cart", cart)
        .param("sku", sku)
        .param("quantity", quantity)
        .param("now", Timestamp.from(now))
        .update();
  }

  /** Returns false when the cart has no such line. */
  public boolean setQuantity(UUID cart, UUID sku, int quantity) {
    return database
            .sql(
                """
                UPDATE cart.cart_items SET quantity = :quantity
                 WHERE cart_id = :cart AND sku_id = :sku
                """)
            .param("cart", cart)
            .param("sku", sku)
            .param("quantity", quantity)
            .update()
        == 1;
  }

  /** Returns false when the cart had no such line. */
  public boolean removeLine(UUID cart, UUID sku) {
    return database
            .sql("DELETE FROM cart.cart_items WHERE cart_id = :cart AND sku_id = :sku")
            .param("cart", cart)
            .param("sku", sku)
            .update()
        == 1;
  }

  public void touch(UUID cart, Instant now) {
    database
        .sql("UPDATE cart.carts SET changed_at = :now WHERE id = :cart")
        .param("cart", cart)
        .param("now", Timestamp.from(now))
        .update();
  }

  /**
   * Guest carts that nobody changed since this moment, with their lines, at most {@code most} at once. Returns how
   * many.
   */
  public int deleteGuestCartsUnchangedSince(Instant moment, int most) {
    return database
        .sql(
            """
            DELETE FROM cart.carts WHERE id IN (
              SELECT id FROM cart.carts
               WHERE user_id IS NULL AND changed_at <= :moment
               LIMIT :most)
            """)
        .param("moment", Timestamp.from(moment))
        .param("most", most)
        .update();
  }
}
