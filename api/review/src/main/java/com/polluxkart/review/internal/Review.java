package com.polluxkart.review.internal;

import com.polluxkart.review.api.RejectionReason;
import com.polluxkart.review.api.ReviewStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A review with the version that its writer received.
 *
 * @param version such as "Black, 8 GB", or empty
 * @param revision 1 when written, and one more with each change of its words by the shopper
 * @param publishedAt exactly while it is published
 * @param decision what an admin last decided, or null while it waits
 */
public record Review(
    UUID id,
    UUID product,
    ReviewContent content,
    String version,
    ReviewStatus status,
    int revision,
    Instant writtenAt,
    Instant changedAt,
    @Nullable Instant publishedAt,
    @Nullable Decision decision) {

  /**
   * @param reason why it is not published, exactly while it is not
   * @param by the account of the admin
   */
  public record Decision(Instant at, UUID by, @Nullable RejectionReason reason) {}

  /** Why it is not published, or null. */
  public @Nullable RejectionReason rejectionReason() {
    return decision == null ? null : decision.reason();
  }
}
