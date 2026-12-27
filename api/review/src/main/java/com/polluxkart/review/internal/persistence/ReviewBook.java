package com.polluxkart.review.internal.persistence;

import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.internal.Review;
import com.polluxkart.review.internal.ReviewContent;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The reviews. A shopper's own review is found by the account and the product only, so no query of a shopper can
 * reach another's.
 */
@Repository
public class ReviewBook {

  /** What a review said in the moment before a change. */
  public record Before(ReviewStatus status, ReviewContent content) {}

  /** The sums over the published reviews of a product. */
  public record Sums(long count, long total, List<Long> perStar) {}

  /** What happened to a new review. */
  public enum Written {
    WRITTEN,
    /** The account has a review of the product already. */
    TWICE,
    /** Its purchase was deleted meanwhile, with the account. */
    NO_PURCHASE
  }

  private static final String REVIEW_WITH_VERSION =
      """
      SELECT r.id, r.product_id, r.rating, r.title, r.body, r.shown_as, p.version, r.status, r.written_at,
             r.changed_at, r.published_at
        FROM review.reviews r
        JOIN review.purchases p USING (order_id, sku_id)
      """;

  private final JdbcClient database;

  ReviewBook(JdbcClient database) {
    this.database = database;
  }

  /**
   * Writes a review that waits, pointing at the purchase. The transaction cannot go on after anything but {@code
   * WRITTEN}.
   */
  public Written add(PurchaseBook.Purchase purchase, ReviewContent content, Instant now) {
    try {
      database
          .sql(
              """
              INSERT INTO review.reviews (user_id, product_id, order_id, sku_id, rating, title, body, shown_as,
                                          written_at, changed_at)
              VALUES (:user, :product, :order, :sku, :rating, :title, :body, :shownAs, :now, :now)
              """)
          .param("user", purchase.user())
          .param("product", purchase.product())
          .param("order", purchase.order())
          .param("sku", purchase.sku())
          .param("rating", content.rating())
          .param("title", content.title())
          .param("body", content.text())
          .param("shownAs", content.shownAs())
          .param("now", Timestamp.from(now))
          .update();
      return Written.WRITTEN;
    } catch (DataIntegrityViolationException refused) {
      String reason = String.valueOf(refused.getMostSpecificCause().getMessage());
      if (reason.contains("\"reviews_user_product_uq\"")) {
        return Written.TWICE;
      }
      if (reason.contains("\"reviews_purchase_fk\"")) {
        return Written.NO_PURCHASE;
      }
      throw refused;
    }
  }

  /** The account's review of the product. */
  public Optional<Review> of(UUID user, UUID product) {
    return database
        .sql(REVIEW_WITH_VERSION + " WHERE r.user_id = :user AND r.product_id = :product")
        .param("user", user)
        .param("product", product)
        .query((row, number) -> reviewOf(row))
        .optional();
  }

  /** The account's reviews, the newest first. */
  public List<Review> allOf(UUID user) {
    return database
        .sql(REVIEW_WITH_VERSION + " WHERE r.user_id = :user ORDER BY r.written_at DESC, r.id DESC")
        .param("user", user)
        .query((row, number) -> reviewOf(row))
        .list();
  }

  /** Holds the account's review of the product until the transaction ends, so two changes take turns. */
  public Optional<Before> hold(UUID user, UUID product) {
    return database
        .sql(
            """
            SELECT status, rating, title, body, shown_as FROM review.reviews
             WHERE user_id = :user AND product_id = :product
               FOR UPDATE
            """)
        .param("user", user)
        .param("product", product)
        .query(
            (row, number) ->
                new Before(
                    ReviewStatus.valueOf(row.getString("status")),
                    new ReviewContent(
                        row.getInt("rating"),
                        row.getString("title"),
                        row.getString("body"),
                        row.getString("shown_as"))))
        .optional();
  }

  /** Takes the review back to waiting, whatever it was. Run it while the review is held. */
  public void change(UUID user, UUID product, ReviewContent content, Instant now) {
    database
        .sql(
            """
            UPDATE review.reviews
               SET rating = :rating, title = :title, body = :body, shown_as = :shownAs, status = 'PENDING',
                   published_at = NULL, changed_at = :now
             WHERE user_id = :user AND product_id = :product
            """)
        .param("rating", content.rating())
        .param("title", content.title())
        .param("body", content.text())
        .param("shownAs", content.shownAs())
        .param("now", Timestamp.from(now))
        .param("user", user)
        .param("product", product)
        .update();
  }

  /** Returns the status that it had, or nothing when there was none. */
  public Optional<ReviewStatus> delete(UUID user, UUID product) {
    return database
        .sql("DELETE FROM review.reviews WHERE user_id = :user AND product_id = :product RETURNING status")
        .param("user", user)
        .param("product", product)
        .query((row, number) -> ReviewStatus.valueOf(row.getString("status")))
        .optional();
  }

  /** The products of which the account has a published review. */
  public List<UUID> publishedProductsOf(UUID user) {
    return database
        .sql("SELECT product_id FROM review.reviews WHERE user_id = :user AND status = 'PUBLISHED' ORDER BY 1")
        .param("user", user)
        .query(UUID.class)
        .list();
  }

  /** Over the published reviews only, with one query. */
  public Sums sumsOf(UUID product) {
    return database
        .sql(
            """
            SELECT count(*) AS count, coalesce(sum(rating), 0) AS total,
                   count(*) FILTER (WHERE rating = 1) AS one, count(*) FILTER (WHERE rating = 2) AS two,
                   count(*) FILTER (WHERE rating = 3) AS three, count(*) FILTER (WHERE rating = 4) AS four,
                   count(*) FILTER (WHERE rating = 5) AS five
              FROM review.reviews
             WHERE product_id = :product AND status = 'PUBLISHED'
            """)
        .param("product", product)
        .query(
            (row, number) ->
                new Sums(
                    row.getLong("count"),
                    row.getLong("total"),
                    List.of(
                        row.getLong("one"),
                        row.getLong("two"),
                        row.getLong("three"),
                        row.getLong("four"),
                        row.getLong("five"))))
        .single();
  }

  /**
   * Published reviews of the product, the newest first.
   *
   * @param afterAt with {@code afterId}, the last review of the page before, or null for the newest
   */
  public List<Review> published(UUID product, @Nullable Instant afterAt, @Nullable UUID afterId, int most) {
    String after = afterAt == null ? "" : " AND (r.published_at, r.id) < (:afterAt, :afterId)";
    var query =
        database
            .sql(
                REVIEW_WITH_VERSION
                    + " WHERE r.product_id = :product AND r.status = 'PUBLISHED'"
                    + after
                    + " ORDER BY r.published_at DESC, r.id DESC LIMIT :most")
            .param("product", product)
            .param("most", most);
    if (afterAt != null) {
      query = query.param("afterAt", Timestamp.from(afterAt)).param("afterId", afterId);
    }
    return query.query((row, number) -> reviewOf(row)).list();
  }

  private static Review reviewOf(ResultSet row) throws SQLException {
    Timestamp published = row.getTimestamp("published_at");
    return new Review(
        row.getObject("id", UUID.class),
        row.getObject("product_id", UUID.class),
        new ReviewContent(
            row.getInt("rating"), row.getString("title"), row.getString("body"), row.getString("shown_as")),
        row.getString("version"),
        ReviewStatus.valueOf(row.getString("status")),
        row.getTimestamp("written_at").toInstant(),
        row.getTimestamp("changed_at").toInstant(),
        published == null ? null : published.toInstant());
  }
}
