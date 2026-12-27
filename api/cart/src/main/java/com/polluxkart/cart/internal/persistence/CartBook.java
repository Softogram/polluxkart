package com.polluxkart.cart.internal.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The carts and their lines. A guest cart is found by the hash of its token, and only while it is younger than the
 * moment given, so a cart that is too old is gone for the shopper also before the job deletes it. The cart of an
 * account is found by the account, however old it is.
 */
@Repository
public class CartBook {

  /**
   * One version in a cart.
   *
   * @param mergedQuantity how many both carts held of it together at a merge, until the shopper changes the line
   * @param priceSeenPaise the price of one that the shopper last chose it at, only to say when it changed. Empty for
   *     a line from before #127
   */
  public record Line(UUID sku, int quantity, @Nullable Integer mergedQuantity, @Nullable Long priceSeenPaise) {}

  /**
   * What a cart holds.
   *
   * @param lines the newest first
   * @param leftOut how many versions did not fit at the last merge, until the next change of the cart
   */
  public record Contents(List<Line> lines, int leftOut) {

    public static final Contents NONE = new Contents(List.of(), 0);
  }

  /** A line, and what its cart says about the last merge, which every row repeats. */
  private record Row(
      UUID sku,
      int quantity,
      @Nullable Integer mergedQuantity,
      @Nullable Long priceSeenPaise,
      @Nullable Integer leftOut) {}

  private final JdbcClient database;

  CartBook(JdbcClient database) {
    this.database = database;
  }

  /** The newest line first, with one query. */
  public Contents ofGuest(byte[] tokenHash, Instant changedAfter) {
    return contents(
        database
            .sql(
                """
                SELECT item.sku_id AS sku, item.quantity, item.merged_quantity, item.price_seen_paise, cart.left_out
                  FROM cart.carts cart JOIN cart.cart_items item ON item.cart_id = cart.id
                 WHERE cart.token_hash = :hash AND cart.changed_at > :after
                 ORDER BY item.added_at DESC, item.sku_id
                """)
            .param("hash", tokenHash)
            .param("after", Timestamp.from(changedAfter))
            .query(Row.class)
            .list());
  }

  /** The newest line first, with one query. */
  public Contents ofAccount(UUID user) {
    return contents(
        database
            .sql(
                """
                SELECT item.sku_id AS sku, item.quantity, item.merged_quantity, item.price_seen_paise, cart.left_out
                  FROM cart.carts cart JOIN cart.cart_items item ON item.cart_id = cart.id
                 WHERE cart.user_id = :user
                 ORDER BY item.added_at DESC, item.sku_id
                """)
            .param("user", user)
            .query(Row.class)
            .list());
  }

  private static Contents contents(List<Row> rows) {
    if (rows.isEmpty()) {
      return Contents.NONE;
    }
    Integer leftOut = rows.getFirst().leftOut();
    return new Contents(
        rows.stream()
            .map(row -> new Line(row.sku(), row.quantity(), row.mergedQuantity(), row.priceSeenPaise()))
            .toList(),
        leftOut == null ? 0 : leftOut);
  }

  /** Whether this token has a guest cart, without holding it. */
  public Optional<UUID> findGuest(byte[] tokenHash, Instant changedAfter) {
    return database
        .sql("SELECT id FROM cart.carts WHERE token_hash = :hash AND changed_at > :after")
        .param("hash", tokenHash)
        .param("after", Timestamp.from(changedAfter))
        .query(UUID.class)
        .optional();
  }

  /**
   * Holds the guest cart until the transaction ends, so that every change of one cart waits for the one before it.
   * Run it before reading anything else of the cart, and after holding the cart of an account, never before.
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

  /** Holds the cart of an account until the transaction ends, if it has one. */
  public Optional<UUID> holdOfAccount(UUID user) {
    return database
        .sql("SELECT id FROM cart.carts WHERE user_id = :user FOR UPDATE")
        .param("user", user)
        .query(UUID.class)
        .optional();
  }

  /**
   * Holds the cart of an account until the transaction ends, and makes it first when there is none. Two requests that
   * make it at the same moment meet at the one row: the second waits, and then holds it too.
   */
  public UUID holdOrMakeOfAccount(UUID user, Instant now) {
    database
        .sql(
            """
            INSERT INTO cart.carts (user_id, created_at, changed_at) VALUES (:user, :now, :now)
            ON CONFLICT (user_id) DO NOTHING
            """)
        .param("user", user)
        .param("now", Timestamp.from(now))
        .update();
    return holdOfAccount(user).orElseThrow();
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

  /**
   * Moves every line of one cart into another, with one statement. A version that both hold gets both quantities, at
   * most {@code mostOfOne}, the newer time, the sum before the limit as its note, and the lower of the two prices that
   * the shopper chose it at, so that a rise above either shows. {@code least} leaves an empty one out. Both carts must
   * be held.
   *
   * @return how many lines moved
   */
  public int moveLines(UUID from, UUID into, int mostOfOne) {
    return database
        .sql(
            """
            INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at, price_seen_paise)
            SELECT :into, sku_id, quantity, added_at, price_seen_paise FROM cart.cart_items WHERE cart_id = :from
            ON CONFLICT ON CONSTRAINT cart_items_pk DO UPDATE
               SET quantity = least(:most, cart_items.quantity + excluded.quantity),
                   merged_quantity = cart_items.quantity + excluded.quantity,
                   added_at = greatest(cart_items.added_at, excluded.added_at),
                   price_seen_paise = least(cart_items.price_seen_paise, excluded.price_seen_paise)
            """)
        .param("from", from)
        .param("into", into)
        .param("most", mostOfOne)
        .update();
  }

  /**
   * Takes out every line but the {@code most} newest, in the order that the page shows them.
   *
   * @return how many went
   */
  public int keepNewest(UUID cart, int most) {
    return database
        .sql(
            """
            DELETE FROM cart.cart_items WHERE cart_id = :cart AND sku_id IN (
              SELECT sku_id FROM cart.cart_items WHERE cart_id = :cart
               ORDER BY added_at DESC, sku_id
              OFFSET :most)
            """)
        .param("cart", cart)
        .param("most", most)
        .update();
  }

  /** Deletes a cart with its lines. */
  public void delete(UUID cart) {
    database.sql("DELETE FROM cart.carts WHERE id = :cart").param("cart", cart).update();
  }

  /** With all its lines. Waits for a change of the cart that is under way. */
  public void deleteOfAccount(UUID user) {
    database.sql("DELETE FROM cart.carts WHERE user_id = :user").param("user", user).update();
  }

  /** What the cart says about its last merge, until the next change. */
  public void noteLeftOut(UUID cart, int leftOut) {
    database
        .sql("UPDATE cart.carts SET left_out = nullif(:leftOut, 0) WHERE id = :cart")
        .param("cart", cart)
        .param("leftOut", leftOut)
        .update();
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

  /** @param priceSeenPaise the price of one that the shopper chose it at */
  public void addLine(UUID cart, UUID sku, int quantity, long priceSeenPaise, Instant now) {
    database
        .sql(
            """
            INSERT INTO cart.cart_items (cart_id, sku_id, quantity, added_at, price_seen_paise)
            VALUES (:cart, :sku, :quantity, :now, :seen)
            """)
        .param("cart", cart)
        .param("sku", sku)
        .param("quantity", quantity)
        .param("now", Timestamp.from(now))
        .param("seen", priceSeenPaise)
        .update();
  }

  /**
   * The price of one that the shopper has now chosen this line at. It changes nothing else of the line. Returns false
   * when the cart has no such line.
   */
  public boolean seePrice(UUID cart, UUID sku, long priceSeenPaise) {
    return database
            .sql(
                """
                UPDATE cart.cart_items SET price_seen_paise = :seen
                 WHERE cart_id = :cart AND sku_id = :sku
                """)
            .param("cart", cart)
            .param("sku", sku)
            .param("seen", priceSeenPaise)
            .update()
        == 1;
  }

  /**
   * The shopper has chosen how many, so the note of a merge on this line is over. Returns false when the cart has no
   * such line.
   */
  public boolean setQuantity(UUID cart, UUID sku, int quantity) {
    return database
            .sql(
                """
                UPDATE cart.cart_items SET quantity = :quantity, merged_quantity = NULL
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

  /** After a change of the cart, which also ends the note of its last merge. */
  public void touch(UUID cart, Instant now) {
    database
        .sql("UPDATE cart.carts SET changed_at = :now, left_out = NULL WHERE id = :cart")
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
