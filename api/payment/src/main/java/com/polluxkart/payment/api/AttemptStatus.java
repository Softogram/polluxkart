package com.polluxkart.payment.api;

/** Where one attempt to pay stands. */
public enum AttemptStatus {
  /** Razorpay is being asked for its order. */
  CREATING,
  /** Razorpay created its order, and the shopper can pay in its window. */
  CREATED,
  /** Razorpay did not create it, and the attempt is closed. */
  NOT_CREATED,
  /** The shopper paid, and Razorpay has not said yet that the money is taken (#139). */
  AUTHORIZED,
  /** Razorpay took exactly the amount. Only this counts as paid. */
  CAPTURED,
  /** Razorpay named a payment that is not what the shop asked for. A person looks at it. */
  MISMATCHED;

  /** Whether money of the shopper is with Razorpay for this attempt, or was. No other attempt starts then. */
  public boolean paid() {
    return this == AUTHORIZED || this == CAPTURED || this == MISMATCHED;
  }
}
