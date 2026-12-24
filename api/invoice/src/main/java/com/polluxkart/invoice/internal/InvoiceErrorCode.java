package com.polluxkart.invoice.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these. Each begins with the field of the form that it is about. */
public enum InvoiceErrorCode implements ErrorCode {
  STATE_CHARGES_UTGST(
      ErrorCategory.INVALID_ARGUMENT, "A shop in this union territory charges UTGST, which is not built"),
  GSTIN_MISTYPED(ErrorCategory.INVALID_ARGUMENT, "The last character of the GSTIN does not fit the others"),
  GSTIN_OF_ANOTHER_STATE(
      ErrorCategory.INVALID_ARGUMENT, "The first two digits of the GSTIN are not those of the state"),
  SIGNATURE_UNREADABLE(ErrorCategory.INVALID_ARGUMENT, "The signature is not a whole JPEG picture"),
  SIGNATURE_WRONG_SIZE(
      ErrorCategory.INVALID_ARGUMENT, "The longer side of the signature has 200 to 600 pixels"),
  SIGNATURE_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no signature yet");

  private final ErrorCategory category;
  private final String title;

  InvoiceErrorCode(ErrorCategory category, String title) {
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
