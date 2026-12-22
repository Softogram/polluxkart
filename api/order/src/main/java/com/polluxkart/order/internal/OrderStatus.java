package com.polluxkart.order.internal;

/**
 * Where the goods of an order are. A new order starts as {@link #PENDING_PAYMENT} when the shopper pays online, and
 * as {@link #CONFIRMED} for cash on delivery (docs/design/high-level/order-lifecycle.md). The moves between them are
 * #146's.
 */
public enum OrderStatus {
  PENDING_PAYMENT,
  CONFIRMED,
  PACKED,
  SHIPPED,
  DELIVERED,
  /** The courier brought it back to the shop. */
  RTO,
  RETURN_REQUESTED,
  RETURNED,
  CANCELLED
}
