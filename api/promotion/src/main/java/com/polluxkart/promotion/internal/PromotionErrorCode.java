package com.polluxkart.promotion.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these, in the form of a coupon. A shopper's coupon that does not work is part of the quote. */
public enum PromotionErrorCode implements ErrorCode {
  COUPON_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such coupon"),
  COUPON_CODE_INVALID(ErrorCategory.INVALID_ARGUMENT, "A code has 3 to 20 letters and digits"),
  COUPON_EXISTS(ErrorCategory.ALREADY_EXISTS, "Another coupon has this code"),
  COUPON_VALUE_INVALID(
      ErrorCategory.INVALID_ARGUMENT,
      "A percent coupon takes off 1 to 90 percent and may have a maximum, a fixed one an amount and no maximum"),
  COUPON_DATES_INVALID(ErrorCategory.INVALID_ARGUMENT, "A coupon ends on or after the day it starts"),
  COUPON_LIMIT_BELOW_USES(ErrorCategory.FAILED_PRECONDITION, "The limit is below the uses so far");

  private final ErrorCategory category;
  private final String title;

  PromotionErrorCode(ErrorCategory category, String title) {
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
