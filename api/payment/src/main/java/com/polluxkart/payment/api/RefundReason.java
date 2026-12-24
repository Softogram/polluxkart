package com.polluxkart.payment.api;

/** Why money of an attempt goes back (#145). The caller that asks for the refund names it. */
public enum RefundReason {
  /** The order was cancelled after it was paid. */
  CANCELLED,
  /** The courier brought the parcel back to the shop. */
  SENT_BACK,
  /** The shopper returned the order. */
  RETURNED,
  /** The money came after the order could no longer take it, such as after its cancel (#144). */
  PAID_LATE,
  /** The order was paid by another attempt or payment already (#144). */
  PAID_TWICE
}
