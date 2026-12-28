package com.polluxkart.review.internal;

import com.polluxkart.audit.api.Actor;
import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.catalog.api.CatalogApi;
import com.polluxkart.catalog.api.CatalogProduct;
import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.catalog.api.ProductPageOutdated;
import com.polluxkart.review.api.RejectionReason;
import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.internal.persistence.ReviewBook;
import com.polluxkart.review.internal.persistence.ReviewBook.Held;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An admin reads the reviews and decides about each (docs/design/low-level/issue-161-review-moderation.md): publish it,
 * or do not with one of four reasons about its words, which also takes a published one down. A decision changes the
 * review only while it is as the admin read it, and writes its audit entry, and the news for the product's page when
 * what everybody reads changes, in the same transaction. An admin never changes the words.
 */
@Service
public class ReviewModeration {

  private static final Logger LOG = LoggerFactory.getLogger(ReviewModeration.class);

  private final ReviewBook reviews;
  private final CatalogApi catalog;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate transaction;
  private final Clock clock;

  ReviewModeration(
      ReviewBook reviews,
      CatalogApi catalog,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactions,
      Clock clock) {
    this.reviews = reviews;
    this.catalog = catalog;
    this.events = events;
    this.transaction = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  /**
   * The product of a review as catalog knows it now.
   *
   * @param slug the last part of the address of its page
   */
  public record Product(ProductId id, String name, String brand, String slug) {}

  /** @param product null when catalog no longer knows it */
  public record Moderated(Review review, @Nullable Product product) {}

  /** @param total how many reviews match in all */
  public record Page(List<Moderated> items, long total) {}

  /**
   * One page of the reviews that match, in the order of when their shoppers last wrote: the oldest first, so that the
   * queue begins with the one that waited longest, unless {@code newest}.
   *
   * @param status null for every review
   * @param product null for every product
   * @param page counts from 1. A page behind the last one has no items
   */
  public Page find(
      @Nullable ReviewStatus status, @Nullable ProductId product, boolean newest, int page, int size) {
    ReviewBook.Listed found =
        reviews.listed(status, product == null ? null : product.value(), newest, size, (long) (page - 1) * size);
    Map<ProductId, Product> products = productsOf(found.items());
    return new Page(
        found.items().stream()
            .map(review -> new Moderated(review, products.get(new ProductId(review.product()))))
            .toList(),
        found.total());
  }

  /**
   * Any review, with its product.
   *
   * @throws ServiceException {@code review_not_found} when there is none, or no longer
   */
  public Moderated one(UUID id) {
    Review review = reviews.byId(id).orElseThrow(() -> notFound(id));
    return new Moderated(review, productsOf(List.of(review)).get(new ProductId(review.product())));
  }

  /**
   * Lets everybody read the review, also one that was not published.
   *
   * @param from {@code PENDING} or {@code REJECTED}: the status that the admin read
   * @param revision the revision that the admin read
   * @throws ServiceException {@code review_not_found}, {@code review_changed} when the shopper changed the words since,
   *     {@code review_decided} when another admin decided otherwise first
   */
  public Moderated publish(UserId admin, UUID review, ReviewStatus from, int revision) {
    if (from == ReviewStatus.PUBLISHED) {
      throw new IllegalArgumentException("a published review cannot be published");
    }
    decide(admin, review, from, revision, ReviewStatus.PUBLISHED, null);
    return one(review);
  }

  /**
   * Does not publish the review, or takes it down, or gives it another reason.
   *
   * @param from the status that the admin read
   * @param revision the revision that the admin read
   * @throws ServiceException {@code review_not_found}, {@code review_changed} when the shopper changed the words since,
   *     {@code review_decided} when another admin decided otherwise first
   */
  public Moderated reject(UserId admin, UUID review, ReviewStatus from, int revision, RejectionReason reason) {
    decide(admin, review, from, revision, ReviewStatus.REJECTED, Objects.requireNonNull(reason));
    return one(review);
  }

  /**
   * The same decision as the one already made changes nothing and writes nothing, so a second press, or a second admin
   * who decided the same, counts once.
   */
  private void decide(
      UserId admin,
      UUID review,
      ReviewStatus from,
      int revision,
      ReviewStatus to,
      @Nullable RejectionReason reason) {
    @Nullable AuditedAction done =
        transaction.execute(
            status -> {
              Held held = reviews.holdById(review).orElseThrow(() -> notFound(review));
              if (held.revision() != revision) {
                throw new ServiceException(
                    ReviewErrorCode.REVIEW_CHANGED,
                    "review " + review + " is at revision " + held.revision() + ", not " + revision);
              }
              if (held.status() == to && held.reason() == reason) {
                return null;
              }
              if (held.status() != from) {
                throw new ServiceException(
                    ReviewErrorCode.REVIEW_DECIDED, "review " + review + " is " + held.status() + ", not " + from);
              }
              if (!reviews.decide(review, from, revision, to, reason, admin.value(), clock.instant())) {
                throw new IllegalStateException("review " + review + " was held and did not change");
              }
              AuditedAction action =
                  to == ReviewStatus.PUBLISHED
                      ? AuditedAction.REVIEW_PUBLISHED
                      : from == ReviewStatus.PUBLISHED
                          ? AuditedAction.REVIEW_TAKEN_DOWN
                          : AuditedAction.REVIEW_REJECTED;
              events.publishEvent(
                  AuditEntry.now(
                      clock,
                      Actor.admin(admin),
                      action,
                      review.toString(),
                      changesOf(held, to, reason).toArray(Change[]::new)));
              if (from == ReviewStatus.PUBLISHED || to == ReviewStatus.PUBLISHED) {
                events.publishEvent(new ProductPageOutdated(new ProductId(held.product())));
              }
              return action;
            });
    if (done != null) {
      LOG.atInfo()
          .addKeyValue("event", done.name().toLowerCase(Locale.ROOT))
          .addKeyValue("reviewId", review)
          .addKeyValue("userId", admin.value())
          .log("an admin decided about a review");
    }
  }

  /** The status and the reason, each only when it changed: fixed words, never anything that the shopper typed. */
  private static List<Change> changesOf(Held held, ReviewStatus to, @Nullable RejectionReason reason) {
    List<Change> changes = new ArrayList<>();
    if (held.status() != to) {
      changes.add(new Change(AuditedField.REVIEW_STATUS, held.status().name(), to.name()));
    }
    if (held.reason() != reason) {
      changes.add(
          new Change(
              AuditedField.REVIEW_REJECTION_REASON,
              held.reason() == null ? null : held.reason().name(),
              reason == null ? null : reason.name()));
    }
    return changes;
  }

  /** The products of these reviews, in as few questions to catalog as its limit allows, outside any transaction. */
  private Map<ProductId, Product> productsOf(List<Review> found) {
    List<ProductId> ids = found.stream().map(review -> new ProductId(review.product())).distinct().toList();
    Map<ProductId, Product> products = new HashMap<>();
    for (int from = 0; from < ids.size(); from += CatalogApi.MOST_PRODUCTS) {
      for (CatalogProduct product :
          catalog.products(ids.subList(from, Math.min(ids.size(), from + CatalogApi.MOST_PRODUCTS)))) {
        products.put(
            product.id(), new Product(product.id(), product.name(), product.brand(), product.slug()));
      }
    }
    return products;
  }

  private static ServiceException notFound(UUID review) {
    return new ServiceException(ReviewErrorCode.REVIEW_NOT_FOUND, "no review " + review);
  }
}
