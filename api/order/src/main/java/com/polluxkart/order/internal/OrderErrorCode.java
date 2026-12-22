package com.polluxkart.order.internal;

import com.polluxkart.shared.ErrorCategory;
import com.polluxkart.shared.ErrorCode;
import java.util.Locale;

/** What a shopper meets when checkout cannot do what they asked. No order was made then. */
public enum OrderErrorCode implements ErrorCode {
  /**
   * The address is not in the shopper's book: it was deleted, or it is somebody else's. Both answer alike, so that
   * nobody learns whether an address of another shopper exists.
   */
  DELIVERY_ADDRESS_NOT_FOUND(ErrorCategory.NOT_FOUND, "This address is not in your address book"),
  /** The fresh quote lists a problem, such as a line out of stock: the page asks for it and shows what to change. */
  ORDER_NOT_READY(ErrorCategory.FAILED_PRECONDITION, "Something stops this order"),
  /** The fresh quote's total is not the one that the shopper saw: the page shows the new one and asks again. */
  PRICE_CHANGED(ErrorCategory.FAILED_PRECONDITION, "The total changed since you looked"),
  /** Other shoppers took the last units between the quote and the press. Nothing is held. */
  NOT_ENOUGH_STOCK(ErrorCategory.FAILED_PRECONDITION, "Too few are left of something in your order"),
  /** The idempotency key came before with another address, way to pay or total. A mistake of the page. */
  ORDER_KEY_REUSED(ErrorCategory.INVALID_ARGUMENT, "This attempt came before with other choices"),
  /** Another request of the same attempt is still at work. The same request a moment later gets its order. */
  ORDER_BEING_PLACED(ErrorCategory.CONFLICT, "This order is still being placed");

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
