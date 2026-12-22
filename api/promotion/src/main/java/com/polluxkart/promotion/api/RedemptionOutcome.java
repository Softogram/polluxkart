package com.polluxkart.promotion.api;

/** What became of an order's request for a use of a coupon. */
public enum RedemptionOutcome {
  /** The use is held for the order, now or by an earlier request for the same order. */
  REDEEMED,
  /** The order had a use that was given back since, because its placing took too long. It needs a new order. */
  RELEASED,
  /** The coupon cannot be used: {@link Redemption#refusal()} says why. Nothing is held. */
  REFUSED,
  /** The coupon would now take off another amount than the quote did, because admins changed it. Nothing is held. */
  CHANGED
}
