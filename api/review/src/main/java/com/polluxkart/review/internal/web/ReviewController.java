package com.polluxkart.review.internal.web;

import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.review.internal.Review;
import com.polluxkart.review.internal.Reviews;
import com.polluxkart.review.internal.Reviews.Cursor;
import com.polluxkart.review.internal.Reviews.Shown;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The published reviews of a product, for everybody alike: the website keeps the answer for all visitors, so it never
 * says anything about who asks. A review that waits is in no answer here.
 */
@RestController
class ReviewController {

  /**
   * Where the page before ended: when its last review was published, in microseconds since 1970, and that review's id.
   * Sixteen digits reach the year 2286, and no more can overflow.
   */
  static final String CURSOR = "[0-9]{1,16}_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

  private final Reviews reviews;

  ReviewController(Reviews reviews) {
    this.reviews = reviews;
  }

  /**
   * The summary and 10 published reviews, the newest first. A product that does not exist has none, as one without
   * reviews.
   *
   * @param product the id of the product, as its page knows it
   * @param cursor the nextCursor of the page before. Without it, the newest come
   */
  @GetMapping("/api/v1/reviews")
  Page readReviews(
      @RequestParam UUID product, @RequestParam(required = false) @Nullable @Pattern(regexp = CURSOR) String cursor) {
    return Page.of(reviews.published(new ProductId(product), cursorIn(cursor)));
  }

  private static @Nullable Cursor cursorIn(@Nullable String text) {
    if (text == null) {
      return null;
    }
    String[] parts = text.split("_");
    return new Cursor(
        Instant.EPOCH.plus(Long.parseLong(parts[0]), ChronoUnit.MICROS), UUID.fromString(parts[1]));
  }

  private static @Nullable String textOf(@Nullable Cursor cursor) {
    return cursor == null
        ? null
        : ChronoUnit.MICROS.between(Instant.EPOCH, cursor.publishedAt()) + "_" + cursor.review();
  }

  /**
   * @param summary null when the product has no published review. Then nothing may show stars, a number or a count
   * @param items the newest first
   * @param nextCursor null on the last page
   */
  record Page(@Nullable Summary summary, List<Item> items, @Nullable String nextCursor) {

    static Page of(Shown shown) {
      Reviews.Summary summary = shown.summary();
      return new Page(
          summary == null
              ? null
              : new Summary(summary.count(), summary.averageTenths(), summary.perStar()),
          shown.items().stream().map(Item::of).toList(),
          textOf(shown.next()));
    }
  }

  /**
   * @param count how many reviews are published
   * @param averageTenths the average of their stars in tenths, rounded half up: 43 is 4.3
   * @param perStar how many gave 1, 2, 3, 4 and 5 stars, in this order
   */
  record Summary(long count, int averageTenths, List<Long> perStar) {}

  /**
   * One published review. Every review is by a shopper who received the product. It never names the account or the
   * order.
   *
   * @param rating from 1 to 5 stars
   * @param text its line breaks are the writer's. Shown as letters, never as HTML
   * @param shownAs the name that its writer chose to be shown
   * @param version the version that they received, such as "Black, 8 GB", or empty
   */
  record Item(
      UUID id, int rating, String title, String text, String shownAs, String version, Instant publishedAt) {

    static Item of(Review review) {
      return new Item(
          review.id(),
          review.content().rating(),
          review.content().title(),
          review.content().text(),
          review.content().shownAs(),
          review.version(),
          Objects.requireNonNull(review.publishedAt()));
    }
  }
}
