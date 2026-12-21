package com.polluxkart.inventory.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Only admins meet these. */
public enum InventoryErrorCode implements ErrorCode {
  STOCK_TOO_LOW(
      ErrorCategory.FAILED_PRECONDITION,
      "The number would fall below zero, or below the units held for orders"),
  CAUSE_DOES_NOT_FIT(ErrorCategory.INVALID_ARGUMENT, "Damage and loss only take units away"),
  NOTE_NEEDED(ErrorCategory.INVALID_ARGUMENT, "Say in the note what happened"),
  IDEMPOTENCY_KEY_REUSED(
      ErrorCategory.INVALID_ARGUMENT, "This key was sent before, with another change"),
  DAYS_DO_NOT_FIT(
      ErrorCategory.INVALID_ARGUMENT,
      "Days are 1 to 30, the fewest first, and only where the shop delivers");

  private final ErrorCategory category;
  private final String title;

  InventoryErrorCode(ErrorCategory category, String title) {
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
