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
  /**
   * The return was accepted with a replacement of the same item at no charge (#403): its units are held, and the shop
   * owes the shopper a parcel. The payment stays as it was.
   */
  REPLACEMENT_DUE,
  /** The replacement left with a courier, with its delivery challan (#435). Its shopper waits for the parcel. */
  REPLACEMENT_SHIPPED,
  /** The replacement was delivered (#435). Nothing follows. */
  REPLACED,
  CANCELLED
}
