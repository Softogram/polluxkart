package com.polluxkart.payment.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only Razorpay's servers meet these, at the door for their messages. Shoppers meet those of the order service. */
public enum PaymentErrorCode implements ErrorCode {
  WEBHOOK_SIGNATURE_INVALID(
      ErrorCategory.INVALID_ARGUMENT, "The message is not signed with the shop's webhook secret");

  private final ErrorCategory category;
  private final String title;

  PaymentErrorCode(ErrorCategory category, String title) {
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
