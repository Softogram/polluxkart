package com.polluxkart.inventory.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** Admins meet most of these. The last three are for other services, and come from a mistake in their code. */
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
      "Days are 1 to 30, the fewest first, and only where the shop delivers"),
  CASH_NEEDS_DELIVERY(
      ErrorCategory.INVALID_ARGUMENT, "Cash on delivery only where the shop delivers in a number of days"),
  AREA_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such delivery area"),
  AREA_NAME_TAKEN(ErrorCategory.ALREADY_EXISTS, "Another delivery area has this name"),
  AREA_COVERS_NOTHING(
      ErrorCategory.INVALID_ARGUMENT, "A delivery area covers a state, a district, a pincode or a circle"),
  EVERYWHERE_ELSE_STAYS(
      ErrorCategory.INVALID_ARGUMENT,
      "Everywhere else stays last, keeps its name, and covers what no other area covers"),
  ORDER_DOES_NOT_FIT(
      ErrorCategory.INVALID_ARGUMENT, "The new order names each delivery area once, and no other"),
  ORDER_HOLDS_STOCK(
      ErrorCategory.ALREADY_EXISTS, "This order holds stock already, with a reservation that is not released"),
  RESERVATION_NOT_FOUND(ErrorCategory.NOT_FOUND, "There is no such reservation");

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
