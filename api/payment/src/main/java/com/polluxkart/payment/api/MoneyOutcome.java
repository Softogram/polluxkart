package com.polluxkart.payment.api;

/** What became of the money of an order whose time to pay is over, as Razorpay says it (#142). */
public enum MoneyOutcome {
  /** Razorpay took exactly the order's amount for one of its attempts, now or before. */
  TAKEN,
  /**
   * Razorpay holds a payment of exactly the amount that is not taken yet: authorized, or still at work, such as a UPI
   * request that waits in the shopper's app. Asked again later, it may say more.
   */
  ON_ITS_WAY,
  /** Razorpay gave no answer about an attempt that could hold money, and none is taken. Asked again later. */
  UNKNOWN,
  /** No money can pay the order: it has no attempt, or only payments that failed or are not what was asked. */
  NONE
}
