package com.polluxkart.payment.api;

/** Where one refund stands (#145). */
public enum RefundStatus {
  /** The shop wrote it down, and Razorpay's answer is not known yet. The shop finishes it by itself. */
  REQUESTED,
  /** Razorpay made it, and is sending the money. */
  PENDING,
  /** Razorpay sent the money: its last word. */
  PROCESSED,
  /** Razorpay says that it failed: no money went back, and the shopper is still owed it. */
  FAILED,
  /** Razorpay refused to make it: no money went back, and the shopper is still owed it. */
  REFUSED;

  /** Whether it gave money back, or still may: only these count against what was captured. */
  public boolean counts() {
    return this == REQUESTED || this == PENDING || this == PROCESSED;
  }

  /** Whether nothing about it changes any more. */
  public boolean ended() {
    return this == PROCESSED || this == FAILED || this == REFUSED;
  }
}
