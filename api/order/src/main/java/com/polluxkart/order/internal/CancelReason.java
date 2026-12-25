package com.polluxkart.order.internal;

import com.polluxkart.notification.api.OrderCancelledEmail;

/**
 * Why an admin cancelled an order (#153), from a short list. The shopper is told it in their own words, by their
 * email; the admin's note, which the move keeps beside it, is for the shop alone. The database knows the same five
 * ({@code order_status_history_reason_known}).
 */
public enum CancelReason {
  /** The units are not there after all, or the one on the shelf is damaged. */
  OUT_OF_STOCK,
  /** The shopper asked the shop to cancel it, such as on the phone after it was packed. */
  SHOPPER_ASKED,
  /** No courier can deliver to the order's address. */
  ADDRESS_NOT_REACHABLE,
  /** The order looks like fraud. The shopper is told only that the shop could not confirm it. */
  SUSPECTED_FRAUD,
  OTHER;

  /** What the shopper's email says of it: never the word fraud, which the shop does not say to a shopper. */
  OrderCancelledEmail.Why toldAs() {
    return switch (this) {
      case OUT_OF_STOCK -> OrderCancelledEmail.Why.OUT_OF_STOCK;
      case SHOPPER_ASKED -> OrderCancelledEmail.Why.YOU_ASKED;
      case ADDRESS_NOT_REACHABLE -> OrderCancelledEmail.Why.ADDRESS_NOT_REACHABLE;
      case SUSPECTED_FRAUD -> OrderCancelledEmail.Why.COULD_NOT_CONFIRM;
      case OTHER -> OrderCancelledEmail.Why.OTHER;
    };
  }
}
