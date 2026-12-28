package com.polluxkart.review.internal;

import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.catalog.api.ProductPageOutdated;
import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.internal.persistence.PurchaseBook;
import com.polluxkart.review.internal.persistence.PurchaseBook.Purchase;
import com.polluxkart.review.internal.persistence.ReviewBook;
import com.polluxkart.review.internal.persistence.ReviewBook.Sums;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Reviews of products by shoppers who received them (docs/design/low-level/issue-160-verified-reviews.md). Every
 * method of one's own review takes the account of the request, so nobody can reach another's. When a published review
 * changes or goes, the page of its product hears it in the same transaction.
 */
@Service
public class Reviews {

  /** Published reviews on one page. */
  public static final int PAGE = 10;

  private static final Logger LOG = LoggerFactory.getLogger(Reviews.class);

  private final PurchaseBook purchases;
  private final ReviewBook reviews;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final TransactionTemplate sameMoment;
  private final Clock clock;

  Reviews(
      PurchaseBook purchases,
      ReviewBook reviews,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.purchases = purchases;
    this.reviews = reviews;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.sameMoment = new TransactionTemplate(transactions);
    // The summary and the list see the same moment, so they never disagree.
    sameMoment.setReadOnly(true);
    sameMoment.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    this.clock = clock;
  }

  /**
   * Whether the account received the product, and its review of it.
   *
   * @param review null when it wrote none
   */
  public record Mine(boolean received, @Nullable Review review) {}

  /**
   * The published reviews of a product.
   *
   * @param summary null when none is published: nothing is counted then, and nothing shown
   * @param next where the next page begins, or null on the last
   */
  public record Shown(@Nullable Summary summary, List<Review> items, @Nullable Cursor next) {}

  /**
   * @param averageTenths 43 is 4.3 stars
   * @param perStar how many gave 1, 2, 3, 4 and 5 stars
   */
  public record Summary(long count, int averageTenths, List<Long> perStar) {}

  /**
   * What the card of a product in a list shows.
   *
   * @param count at least 1
   * @param averageTenths 43 is 4.3 stars
   */
  public record OnCard(ProductId product, long count, int averageTenths) {}

  /** It writes nothing. */
  public Mine mine(UserId user, ProductId product) {
    return Objects.requireNonNull(
        sameMoment.execute(
            status ->
                new Mine(
                    purchases.newest(user.value(), product.value()).isPresent(),
                    reviews.of(user.value(), product.value()).orElse(null))));
  }

  /**
   * Writes the account's review, which waits for an admin.
   *
   * @throws ServiceException {@code not_received} without a delivery of the product to the account, {@code
   *     already_reviewed} when it has one already
   */
  public Review write(UserId user, ProductId product, ReviewContent content) {
    transaction.executeWithoutResult(
        status -> {
          Purchase purchase =
              purchases
                  .newest(user.value(), product.value())
                  .orElseThrow(() -> notReceived(product));
          switch (reviews.add(purchase, content, clock.instant())) {
            case WRITTEN -> {}
            case TWICE ->
                throw new ServiceException(
                    ReviewErrorCode.ALREADY_REVIEWED, "a second review of " + product.value());
            case NO_PURCHASE -> throw notReceived(product);
          }
        });
    Review written = reviews.of(user.value(), product.value()).orElseThrow();
    told("review_written", written);
    return written;
  }

  /**
   * Changes the account's review, which then waits for an admin again, also when it was published. The same words as
   * before change nothing.
   *
   * @throws ServiceException {@code review_not_found} when the account has no review of the product
   */
  public Review change(UserId user, ProductId product, ReviewContent content) {
    boolean changed =
        Boolean.TRUE.equals(
            transaction.execute(
                status -> {
                  ReviewBook.Before before =
                      reviews
                          .hold(user.value(), product.value())
                          .orElseThrow(
                              () ->
                                  new ServiceException(
                                      ReviewErrorCode.REVIEW_NOT_FOUND, "no review of " + product.value()));
                  if (before.content().equals(content)) {
                    return false;
                  }
                  reviews.change(user.value(), product.value(), content, clock.instant());
                  if (before.status() == ReviewStatus.PUBLISHED) {
                    events.publishEvent(new ProductPageOutdated(product));
                  }
                  return true;
                }));
    Review now = reviews.of(user.value(), product.value()).orElseThrow();
    if (changed) {
      told("review_changed", now);
    }
    return now;
  }

  /** One that is not there is fine, so a second press does no harm. */
  public void delete(UserId user, ProductId product) {
    transaction.executeWithoutResult(
        status ->
            reviews
                .delete(user.value(), product.value())
                .ifPresent(
                    was -> {
                      if (was == ReviewStatus.PUBLISHED) {
                        events.publishEvent(new ProductPageOutdated(product));
                      }
                      LOG.atInfo()
                          .addKeyValue("event", "review_deleted")
                          .addKeyValue("productId", product.value())
                          .log("a shopper deleted their review");
                    }));
  }

  /**
   * The published reviews of a product, the newest first, with their summary. A product that does not exist has
   * none, as one without reviews.
   *
   * @param after the cursor of the page before, or null for the newest
   */
  public Shown published(ProductId product, @Nullable Cursor after) {
    return Objects.requireNonNull(
        sameMoment.execute(
            status -> {
              Sums sums = reviews.sumsOf(product.value());
              if (sums.count() == 0) {
                return new Shown(null, List.of(), null);
              }
              List<Review> found =
                  reviews.published(
                      product.value(),
                      after == null ? null : after.publishedAt(),
                      after == null ? null : after.review(),
                      PAGE + 1);
              List<Review> page = found.subList(0, Math.min(PAGE, found.size()));
              Cursor next = found.size() > PAGE ? Cursor.after(page.getLast()) : null;
              var summary =
                  new Summary(
                      sums.count(), ReviewText.averageInTenths(sums.total(), sums.count()), sums.perStar());
              return new Shown(summary, List.copyOf(page), next);
            }));
  }

  /**
   * The published reviews of each of these products, summed, for the cards of a list (#396). One query for all of them.
   * A product without a published review is left out, and so is one that does not exist.
   */
  public List<OnCard> onCards(Collection<ProductId> products) {
    return reviews.sumsOfEach(products.stream().map(ProductId::value).toList()).stream()
        .map(
            sums ->
                new OnCard(
                    new ProductId(sums.product()),
                    sums.count(),
                    ReviewText.averageInTenths(sums.total(), sums.count())))
        .toList();
  }

  private static ServiceException notReceived(ProductId product) {
    return new ServiceException(ReviewErrorCode.NOT_RECEIVED, "no delivery of " + product.value());
  }

  /** Ids only: the words are what a person typed. */
  private static void told(String event, Review review) {
    LOG.atInfo()
        .addKeyValue("event", event)
        .addKeyValue("reviewId", review.id())
        .addKeyValue("productId", review.product())
        .log("a shopper wrote their review");
  }

  /** Where a page of published reviews ends. */
  public record Cursor(Instant publishedAt, UUID review) {

    static Cursor after(Review last) {
      return new Cursor(Objects.requireNonNull(last.publishedAt()), last.id());
    }
  }
}
