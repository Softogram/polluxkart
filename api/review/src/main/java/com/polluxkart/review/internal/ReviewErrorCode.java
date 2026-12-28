package com.polluxkart.review.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/**
 * What a shopper meets when their review cannot be saved, or an admin when a decision cannot be made. Nothing changed
 * then.
 */
public enum ReviewErrorCode implements ErrorCode {
  /** It speaks only of the shopper's own orders, so it tells nobody anything about others. */
  NOT_RECEIVED(
      ErrorCategory.FAILED_PRECONDITION, "Only a shopper who received the product may review it"),
  ALREADY_REVIEWED(ErrorCategory.ALREADY_EXISTS, "This shopper reviewed the product already"),
  /** Only one's own review can be changed, so another's is as one that does not exist. */
  REVIEW_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such review, or no longer"),
  /** An admin decided about words that the shopper changed since the admin read them (#161). */
  REVIEW_CHANGED(ErrorCategory.CONFLICT, "The shopper changed this review since it was read"),
  /** Another admin decided about the review first (#161). */
  REVIEW_DECIDED(ErrorCategory.CONFLICT, "An admin decided about this review a moment before");

  private final ErrorCategory category;
  private final String title;

  ReviewErrorCode(ErrorCategory category, String title) {
    this.category = category;
    this.title = title;
  }

  @Override
  public String code() {
    return name().toLowerCase(Locale.ROOT);
  }

  @Override
  public ErrorCategory category() {
    return category;
  }

  @Override
  public String title() {
    return title;
  }
}
