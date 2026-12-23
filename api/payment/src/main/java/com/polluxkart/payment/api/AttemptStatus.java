package com.polluxkart.payment.api;

/** Where one attempt to pay stands. Later tickets add the payment that was made on it (#139). */
public enum AttemptStatus {
  /** Razorpay is being asked for its order. */
  CREATING,
  /** Razorpay created its order, and the shopper can pay in its window. */
  CREATED,
  /** Razorpay did not create it, and the attempt is closed. */
  NOT_CREATED
}
