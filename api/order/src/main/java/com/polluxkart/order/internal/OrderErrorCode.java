package com.polluxkart.order.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** What a shopper meets when checkout cannot do what they asked. Nothing changed then. */
public enum OrderErrorCode implements ErrorCode {
  /**
   * The address is not in the shopper's book: it was deleted, or it is somebody else's. Both answer alike, so that
   * nobody learns whether an address of another shopper exists.
   */
  DELIVERY_ADDRESS_NOT_FOUND(ErrorCategory.NOT_FOUND, "This address is not in your address book");

  private final ErrorCategory category;
  private final String title;

  OrderErrorCode(ErrorCategory category, String title) {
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
