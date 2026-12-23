package com.polluxkart.payment.api;

/** What became of a request to check a payment. */
public enum VerifyOutcome {
  /** Razorpay took exactly the order's amount, now or before. */
  CAPTURED,
  /** The payment is genuine, and Razorpay has not taken the money yet. The same request later may say more. */
  NOT_CAPTURED_YET,
  /** The signature fits no attempt of this order. Nothing changed. */
  NOT_GENUINE,
  /** Razorpay named another amount, currency or order, or a refunded payment. A person looks at it. */
  MISMATCHED,
  /** Razorpay gave no answer, or none that says anything. The same request later may say more. */
  UNAVAILABLE
}
