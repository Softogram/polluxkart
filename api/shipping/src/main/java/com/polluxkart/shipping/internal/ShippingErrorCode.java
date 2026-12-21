package com.polluxkart.shipping.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these. The four about the tracking page are each about that one field of the form. */
public enum ShippingErrorCode implements ErrorCode {
  COURIER_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such courier"),
  COURIER_EXISTS(ErrorCategory.ALREADY_EXISTS, "Another courier has this name"),
  TRACKING_PAGE_NOT_HTTPS(ErrorCategory.INVALID_ARGUMENT, "A tracking page begins with https://"),
  TRACKING_PAGE_WITHOUT_NUMBER(
      ErrorCategory.INVALID_ARGUMENT, "A tracking page holds {number} once, and no other curly bracket"),
  TRACKING_PAGE_INVALID(
      ErrorCategory.INVALID_ARGUMENT,
      "A tracking page is a web address of plain signs, with a website and no user name"),
  TRACKING_PAGE_NUMBER_TOO_EARLY(
      ErrorCategory.INVALID_ARGUMENT, "{number} stands after the end of the name of the website"),
  TRACKING_NUMBER_INVALID(ErrorCategory.INVALID_ARGUMENT, "A tracking number has 1 to 40 signs");

  private final ErrorCategory category;
  private final String title;

  ShippingErrorCode(ErrorCategory category, String title) {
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
