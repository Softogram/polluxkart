package com.polluxkart.promotion.internal;

/** Where a coupon stands today, as the list in admin shows it. */
public enum CouponStanding {
  /** Checkout takes it now. */
  RUNNING,
  PAUSED,
  /** Its first day is still to come. */
  NOT_STARTED,
  /** Its last day has passed. */
  ENDED,
  /** Every use that it allows is taken. */
  USED_UP
}
