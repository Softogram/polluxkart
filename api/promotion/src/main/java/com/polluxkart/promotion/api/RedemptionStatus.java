package com.polluxkart.promotion.api;

/** Where an order's use of a coupon stands. */
public enum RedemptionStatus {
  /** The order took no coupon. */
  NONE,
  /** Held for the order while it is being placed. */
  HELD,
  /** The order is saved, and the use counts for good. */
  USED,
  /** Given back: the order failed, was cancelled, or never came. */
  RELEASED
}
