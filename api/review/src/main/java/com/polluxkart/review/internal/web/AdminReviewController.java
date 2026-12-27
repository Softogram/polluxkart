package com.polluxkart.review.internal.web;

import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.review.api.RejectionReason;
import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.internal.Review;
import com.polluxkart.review.internal.ReviewModeration;
import com.polluxkart.review.internal.ReviewModeration.Moderated;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Admins read every review and decide about each (#161): publish it, or do not with a reason, which also takes a
 * published one down. Nothing here changes what a shopper wrote. Customers and strangers are refused, as on every
 * address under /api/v1/admin.
 */
@RestController
@RequestMapping("/api/v1/admin/reviews")
class AdminReviewController {

  private final ReviewModeration moderation;

  AdminReviewController(ReviewModeration moderation) {
    this.moderation = moderation;
  }

  /** In the order of when their shoppers last wrote, and then of their ids. */
  enum Sort {
    /** The one that waited longest first, as the queue needs it. */
    OLDEST,
    NEWEST
  }

  /**
   * The reviews that match, 20 at a time unless asked otherwise. Every filter is optional, and all that are given must
   * hold.
   *
   * @param status PENDING for the queue. Without it, every review
   * @param product the id of a product, for its reviews only
   * @param page counts from 1. A page behind the last one has no items
   */
  @GetMapping
  ListView searchReviewsAsAdmin(
      @RequestParam(required = false) @Nullable ReviewStatus status,
      @RequestParam(required = false) @Nullable UUID product,
      @RequestParam(defaultValue = "OLDEST") Sort sort,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10_000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
    ReviewModeration.Page found =
        moderation.find(
            status, product == null ? null : new ProductId(product), sort == Sort.NEWEST, page, size);
    return new ListView(
        found.items().stream().map(View::of).toList(),
        page,
        size,
        found.total(),
        Math.toIntExact(Math.ceilDiv(found.total(), size)));
  }

  /** One review, also one that waits. A review that does not exist, or no longer, answers 404 {@code review_not_found}. */
  @GetMapping("/{id}")
  View readReviewAsAdmin(@PathVariable UUID id) {
    return View.of(moderation.one(id));
  }

  /**
   * Lets everybody read the review on its product's page, where it counts in the stars, also one that was not
   * published. The same publication again answers the same and writes nothing more.
   *
   * <p>A shopper who changed the words since the admin read them answers 409 {@code review_changed}, and another admin
   * who decided otherwise first 409 {@code review_decided}. Nothing changes then.
   */
  @PutMapping("/{id}/publication")
  View publishReviewAsAdmin(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @Valid @RequestBody Publication asked) {
    return View.of(moderation.publish(admin, id, asked.from().status, asked.revision()));
  }

  /**
   * Does not publish the review, with a reason that its shopper reads. A published one leaves its product's page at
   * once, and one that was not published gets the new reason. The same rejection again answers the same and writes
   * nothing more.
   *
   * <p>A shopper who changed the words since the admin read them answers 409 {@code review_changed}, and another admin
   * who decided otherwise first 409 {@code review_decided}. Nothing changes then.
   */
  @PutMapping("/{id}/rejection")
  View rejectReviewAsAdmin(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @Valid @RequestBody Rejection asked) {
    return View.of(moderation.reject(admin, id, asked.from(), asked.revision(), asked.reason()));
  }

  /** Where a review that can be published stands. */
  enum Publishable {
    PENDING(ReviewStatus.PENDING),
    REJECTED(ReviewStatus.REJECTED);

    private final ReviewStatus status;

    Publishable(ReviewStatus status) {
      this.status = status;
    }
  }

  /**
   * What the admin asks to publish.
   *
   * @param from the status that the review's page showed
   * @param revision the revision that the review's page showed
   */
  record Publication(@NotNull Publishable from, @Min(1) int revision) {}

  /**
   * What the admin asks not to publish, or to take down.
   *
   * @param from the status that the review's page showed
   * @param revision the revision that the review's page showed
   * @param reason one of four, all about the words: few stars or a complaint are never one
   */
  record Rejection(@NotNull ReviewStatus from, @Min(1) int revision, @NotNull RejectionReason reason) {}

  /**
   * @param page counts from 1, as asked
   * @param totalItems how many reviews match in all
   * @param totalPages 0 when none matches
   */
  record ListView(List<View> items, int page, int size, long totalItems, int totalPages) {}

  /**
   * One review, as its shopper wrote it, with what admins decided. It names no account, email or order of the
   * shopper: an admin decides on the words, and the name shown is what everybody would read.
   *
   * @param productId the id of its product, as catalog calls it
   * @param product its product as catalog knows it now, or null when catalog no longer knows it
   * @param version the version that the shopper received, such as "Black, 8 GB", or empty
   * @param rating from 1 to 5 stars
   * @param shownAs the name that others see beside it
   * @param rejectionReason why it is not published, exactly while it is REJECTED
   * @param revision 1 when written, and one more with each change of its words. A decision names it
   * @param changedAt when the shopper last wrote it
   * @param publishedAt exactly while it is published
   * @param decidedAt when an admin last decided about it, or null while it waits
   * @param decidedBy the account of that admin, or null while it waits
   */
  record View(
      UUID id,
      UUID productId,
      @Nullable ProductView product,
      String version,
      int rating,
      String title,
      String text,
      String shownAs,
      ReviewStatus status,
      @Nullable RejectionReason rejectionReason,
      int revision,
      Instant writtenAt,
      Instant changedAt,
      @Nullable Instant publishedAt,
      @Nullable Instant decidedAt,
      @Nullable UUID decidedBy) {

    static View of(Moderated moderated) {
      Review review = moderated.review();
      Review.Decision decision = review.decision();
      return new View(
          review.id(),
          review.product(),
          ProductView.of(moderated.product()),
          review.version(),
          review.content().rating(),
          review.content().title(),
          review.content().text(),
          review.content().shownAs(),
          review.status(),
          review.rejectionReason(),
          review.revision(),
          review.writtenAt(),
          review.changedAt(),
          review.publishedAt(),
          decision == null ? null : decision.at(),
          decision == null ? null : decision.by());
    }
  }

  /**
   * @param name such as "Galaxy A56"
   * @param slug the last part of the address of its page in the shop
   */
  record ProductView(UUID id, String name, String brand, String slug) {

    static @Nullable ProductView of(ReviewModeration.@Nullable Product product) {
      return product == null
          ? null
          : new ProductView(product.id().value(), product.name(), product.brand(), product.slug());
    }
  }
}
