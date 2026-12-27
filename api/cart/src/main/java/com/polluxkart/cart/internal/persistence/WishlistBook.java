package com.polluxkart.cart.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The wishlists of accounts. Every query names the account, so no query can reach another account's wishes. A change
 * holds the account's row of {@code cart.wishlists} first, so two changes of one wishlist wait for each other.
 */
@Repository
public class WishlistBook {

  /** One product in a wishlist. */
  public record Wish(UUID product, Instant addedAt) {}

  private final JdbcClient database;

  WishlistBook(JdbcClient database) {
    this.database = database;
  }

  /** The newest first, with one query. Empty when the account has no wishlist. */
  public List<Wish> of(UUID user) {
    return database
        .sql(
            """
            SELECT product_id AS product, added_at FROM cart.wishlist_items
             WHERE user_id = :user
             ORDER BY added_at DESC, product_id
            """)
        .param("user", user)
        .query(Wish.class)
        .list();
  }

  /**
   * Holds the account's wishlist until the transaction ends, and makes it first when there is none. Two requests that
   * make it at the same moment meet at the one row: the second waits, and then holds it too.
   */
  public void holdOrMake(UUID user, Instant now) {
    database
        .sql(
            """
            INSERT INTO cart.wishlists (user_id, created_at) VALUES (:user, :now)
            ON CONFLICT (user_id) DO NOTHING
            """)
        .param("user", user)
        .param("now", Timestamp.from(now))
        .update();
    hold(user);
  }

  /** Holds the account's wishlist until the transaction ends. Returns whether it has one. */
  public boolean hold(UUID user) {
    return database
        .sql("SELECT user_id FROM cart.wishlists WHERE user_id = :user FOR UPDATE")
        .param("user", user)
        .query(UUID.class)
        .optional()
        .isPresent();
  }

  /** Run it while the wishlist is held, so nobody adds meanwhile. */
  public int count(UUID user) {
    return database
        .sql("SELECT count(*) FROM cart.wishlist_items WHERE user_id = :user")
        .param("user", user)
        .query(Integer.class)
        .single();
  }

  /** Whether the product is in the account's wishlist. */
  public boolean has(UUID user, UUID product) {
    return database
        .sql("SELECT EXISTS (SELECT FROM cart.wishlist_items WHERE user_id = :user AND product_id = :product)")
        .param("user", user)
        .param("product", product)
        .query(Boolean.class)
        .single();
  }

  /** A product that is there already keeps its place. Run it while the wishlist is held. */
  public void add(UUID user, UUID product, Instant now) {
    database
        .sql(
            """
            INSERT INTO cart.wishlist_items (user_id, product_id, added_at) VALUES (:user, :product, :now)
            ON CONFLICT (user_id, product_id) DO NOTHING
            """)
        .param("user", user)
        .param("product", product)
        .param("now", Timestamp.from(now))
        .update();
  }

  /** Returns whether it was there. */
  public boolean remove(UUID user, UUID product) {
    return database
            .sql("DELETE FROM cart.wishlist_items WHERE user_id = :user AND product_id = :product")
            .param("user", user)
            .param("product", product)
            .update()
        == 1;
  }

  /** With every wish in it. Waits for a change of the wishlist that is under way. */
  public void deleteOf(UUID user) {
    database.sql("DELETE FROM cart.wishlists WHERE user_id = :user").param("user", user).update();
  }
}
