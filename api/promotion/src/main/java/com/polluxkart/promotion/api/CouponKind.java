package com.polluxkart.promotion.api;

/** What a coupon takes off. */
public enum CouponKind {
  /** A share of the goods, in whole percent, such as 10% off. */
  PERCENT,
  /** An amount, such as ₹500 off. */
  FIXED
}
