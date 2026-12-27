package com.polluxkart.review.internal.web;

import com.polluxkart.catalog.api.ProductId;
import com.polluxkart.review.api.ReviewStatus;
import com.polluxkart.review.internal.Review;
import com.polluxkart.review.internal.ReviewContent;
import com.polluxkart.review.internal.ReviewText;
import com.polluxkart.review.internal.Reviews;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * A shopper's own review of one product. Only a shopper who is signed in gets here, never an admin
 * ({@code SecurityConfiguration}). No address names a review or an account: the account comes from the session, so a
 * request can only ever reach its own. Nobody keeps the answers ({@code no-store}, as every answer that does not say
 * otherwise).
 */
@RestController
class MyReviewController {

  private final Reviews reviews;

  MyReviewController(Reviews reviews) {
    this.reviews = reviews;
  }

  /** It writes nothing. */
  @GetMapping("/api/v1/reviews/mine/{product}")
  Answer readMyReview(@AuthenticationPrincipal UserId user, @PathVariable UUID product) {
    Reviews.Mine mine = reviews.mine(user, new ProductId(product));
    Review review = mine.review();
    return new Answer(mine.received(), review == null ? null : Own.of(review));
  }

  /** Writes the review, which waits for an admin and is shown to nobody else until it is published. */
  @PostMapping("/api/v1/reviews/mine/{product}")
  @ResponseStatus(HttpStatus.CREATED)
  Own writeMyReview(@AuthenticationPrincipal UserId user, @PathVariable UUID product, @Valid @RequestBody Form form) {
    return Own.of(reviews.write(user, new ProductId(product), form.content()));
  }

  /** Changes the review, which then waits for an admin again, also when it was published. */
  @PutMapping("/api/v1/reviews/mine/{product}")
  Own changeMyReview(@AuthenticationPrincipal UserId user, @PathVariable UUID product, @Valid @RequestBody Form form) {
    return Own.of(reviews.change(user, new ProductId(product), form.content()));
  }

  /** One that is not there is fine, so pressing twice does no harm. */
  @DeleteMapping("/api/v1/reviews/mine/{product}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void deleteMyReview(@AuthenticationPrincipal UserId user, @PathVariable UUID product) {
    reviews.delete(user, new ProductId(product));
  }

  /**
   * What a review says. Spaces at the ends, control signs and runs of spaces go before the rules are checked, and the
   * text keeps its line breaks.
   *
   * @param rating from 1 to 5 stars
   * @param title on one line
   * @param shownAs the name that others see beside it
   */
  record Form(
      @NotNull @Min(1) @Max(5) Integer rating,
      @NotNull @Size(max = 100) String title,
      @NotNull @Size(max = 2000) String text,
      @NotNull @Size(max = 40) String shownAs) {

    Form {
      title = ReviewText.line(title);
      text = ReviewText.paragraphs(text);
      shownAs = ReviewText.line(shownAs);
    }

    ReviewContent content() {
      return new ReviewContent(
          Objects.requireNonNull(rating),
          Objects.requireNonNull(title),
          Objects.requireNonNull(text),
          Objects.requireNonNull(shownAs));
    }

    /** What a person typed stays out of every log. */
    @Override
    public String toString() {
      return "Form[rating=" + rating + "]";
    }
  }

  /**
   * @param received whether an order of the account with the product was delivered, which a review needs
   * @param review null when the account wrote none
   */
  record Answer(boolean received, @Nullable Own review) {}

  /**
   * The shopper's own review, as only they see it.
   *
   * @param version the version that they received, such as "Black, 8 GB", or empty
   * @param publishedAt null while it is not published
   */
  record Own(
      int rating,
      String title,
      String text,
      String shownAs,
      String version,
      ReviewStatus status,
      Instant writtenAt,
      Instant changedAt,
      @Nullable Instant publishedAt) {

    static Own of(Review review) {
      return new Own(
          review.content().rating(),
          review.content().title(),
          review.content().text(),
          review.content().shownAs(),
          review.version(),
          review.status(),
          review.writtenAt(),
          review.changedAt(),
          review.publishedAt());
    }
  }
}
