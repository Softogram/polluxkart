package com.polluxkart.payment.api;

/** What became of a request for a refund (#145). */
public enum RefundOutcome {
  /** A refund stands for it, new or asked before with the same key: its status says where it is. */
  ASKED,
  /** The attempt is not this order's, or Razorpay did not take its money: nothing can go back. Nothing is written. */
  NOT_CAPTURED,
  /** More than is left of the attempt's money after its refunds. Nothing is written. */
  TOO_MUCH,
  /** The key named another refund of the attempt, of another amount or reason. Nothing is written. */
  KEY_USED
}
