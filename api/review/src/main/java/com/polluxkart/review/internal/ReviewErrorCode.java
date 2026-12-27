package com.polluxkart.review.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** What a shopper meets when their review cannot be saved. Nothing changed then. */
public enum ReviewErrorCode implements ErrorCode {
  /** It speaks only of the shopper's own orders, so it tells nobody anything about others. */
  NOT_RECEIVED(
      ErrorCategory.FAILED_PRECONDITION, "Only a shopper who received the product may review it"),
  ALREADY_REVIEWED(ErrorCategory.ALREADY_EXISTS, "This shopper reviewed the product already"),
  /** Only one's own review can be changed, so another's is as one that does not exist. */
  REVIEW_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such review, or no longer");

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
