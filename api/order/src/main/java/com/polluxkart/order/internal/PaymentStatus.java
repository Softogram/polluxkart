package com.polluxkart.order.internal;

/** Where the money of an order is. */
public enum PaymentStatus {
  /** Online payment not yet completed. */
  AWAITING,
  CAPTURED,
  FAILED,
  /** Cash on delivery, not yet collected. */
  COD_PENDING,
  COD_COLLECTED,
  REFUND_PENDING,
  REFUNDED
}
