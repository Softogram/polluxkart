package com.polluxkart.payment.api;

/** Whether an order's next attempt to pay could start now (#141). */
public enum NextAttempt {
  /** A new key would start the next attempt. */
  CAN_START,
  /** The order has {@link PaymentApi#MOST_ATTEMPTS} attempts already. */
  ATTEMPTS_USED_UP,
  /** Money for the order is with Razorpay already, or was, and it is being checked. No other attempt starts. */
  BEING_CHECKED
}
