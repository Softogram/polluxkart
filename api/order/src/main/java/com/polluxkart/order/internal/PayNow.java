package com.polluxkart.order.internal;

/**
 * Whether "Pay now" would start a payment of a shopper's order, and if not, why (#141). The order's pages show the
 * button for {@link #YES} alone, and a sentence for each other answer.
 */
public enum PayNow {
  /** A new visit of the pay page would start the order's next attempt. */
  YES,
  /** The order does not wait for an online payment: it is paid in cash, confirmed, cancelled, or its money is in. */
  NOT_WAITING,
  /** Money for the order is with Razorpay already, or was, and it is being checked. */
  BEING_CHECKED,
  /** The time to pay is over, or too nearly over to start. */
  TOO_LATE,
  /** The order has every attempt that it may have. */
  ATTEMPTS_USED_UP
}
