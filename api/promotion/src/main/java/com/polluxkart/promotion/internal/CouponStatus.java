package com.polluxkart.promotion.internal;

/** Whether admins let checkout take a coupon. */
public enum CouponStatus {
  ACTIVE,
  /** Checkout refuses it. Orders that used it keep it. */
  PAUSED
}
