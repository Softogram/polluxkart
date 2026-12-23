package com.polluxkart.payment.api;

/** What became of a request to start a payment. */
public enum StartOutcome {
  /** Razorpay created its order, now or for an earlier request with the same key. The window can open. */
  CREATED,
  /** An earlier request with the same key is still asking Razorpay. The same request a moment later gets its answer. */
  BEING_CREATED,
  /** Razorpay did not create it: no answer in time, no connection, busy, or a refusal. The attempt is closed. */
  NOT_CREATED,
  /** The order has {@link PaymentApi#MOST_ATTEMPTS} attempts already. Nothing was started. */
  ATTEMPTS_USED_UP,
  /** Money for the order is with Razorpay already, or was, and it is being checked. Nothing was started. */
  BEING_CHECKED
}
