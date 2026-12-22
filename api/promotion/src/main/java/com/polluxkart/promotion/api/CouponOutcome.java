package com.polluxkart.promotion.api;

/** Whether a coupon can be used, and if not, why. Each one has its own sentence at checkout. */
public enum CouponOutcome {
  /** The shopper may use it now. */
  APPLIES,
  /** No coupon has this code. */
  NOT_FOUND,
  /** Admins paused it. */
  PAUSED,
  /** It may be used only from a later day. */
  NOT_STARTED,
  /** Its last day has passed. */
  EXPIRED,
  /** Every use that it allows is taken. */
  USED_UP,
  /** The shopper used it on as many orders as it allows them. */
  ALREADY_USED,
  /** The goods come to less than its minimum order. */
  BELOW_MINIMUM
}
