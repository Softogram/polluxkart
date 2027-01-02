package com.polluxkart.order.internal;

import org.jspecify.annotations.Nullable;

/** One parcel of an order: the sale's (#149), or the replacement's of a returned order (#435). */
public enum OrderParcel {
  SALE,
  REPLACEMENT;

  /**
   * The parcel that is on its way while the order is in this status (#453): the sale's while it is shipped, the
   * replacement's while that is shipped. Null for every other status, in which no parcel is on its way, or in which one
   * was delivered or came back.
   */
  public static @Nullable OrderParcel onItsWay(OrderStatus status) {
    return switch (status) {
      case SHIPPED -> SALE;
      case REPLACEMENT_SHIPPED -> REPLACEMENT;
      default -> null;
    };
  }
}
