package com.polluxkart.payment.internal;

import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * When the job {@code refund_reconciliation} looks at a refund again (#145). Pure: it reads no clock and asks nobody.
 * A refund never ends without Razorpay's answer: the shopper is owed its money until Razorpay says what became of it.
 */
final class RefundWatch {

  /** How long one request or one run holds a refund that it asks Razorpay about: much longer than one question lasts. */
  static final Duration LEASE = Duration.ofMinutes(5);

  /** A refund about which Razorpay gave no answer is asked about again this soon. */
  static final Duration AGAIN_WITHOUT_ANSWER = Duration.ofMinutes(15);

  /** A pending refund is asked about again after a quarter of its age, but never sooner than this. */
  static final Duration PENDING_AT_LEAST = Duration.ofMinutes(15);

  /** Nor later than this. */
  static final Duration PENDING_AT_MOST = Duration.ofHours(6);

  /**
   * A refund that Razorpay has not processed this long after it was asked counts as waiting, for the alarm: the owner
   * promises that a refund starts within 2 working days.
   */
  static final Duration WAITING_AFTER = Duration.ofDays(2);

  private RefundWatch() {}

  /** What one look heard of a refund. */
  enum Heard {
    /** Razorpay made it, and is sending the money. */
    PENDING,
    /** Processed, failed or refused: nothing about it changes any more. */
    ENDED,
    /** Razorpay did not answer, or said something that the shop cannot write. */
    NO_ANSWER
  }

  /**
   * The next look after one at this moment.
   *
   * @param look when the look began: the next is always after it
   * @param requestedAt when the refund was written
   * @return nothing when the refund ended
   */
  static @Nullable Instant next(Heard heard, Instant look, Instant requestedAt) {
    return switch (heard) {
      case ENDED -> null;
      case NO_ANSWER -> look.plus(AGAIN_WITHOUT_ANSWER);
      case PENDING -> look.plus(pendingFor(Duration.between(requestedAt, look)));
    };
  }

  /** A quarter of the refund's age, from 15 minutes to 6 hours: often while it is young, rarely once it is old. */
  static Duration pendingFor(Duration age) {
    Duration quarter = age.isNegative() ? Duration.ZERO : age.dividedBy(4);
    if (quarter.compareTo(PENDING_AT_LEAST) < 0) {
      return PENDING_AT_LEAST;
    }
    return quarter.compareTo(PENDING_AT_MOST) > 0 ? PENDING_AT_MOST : quarter;
  }

  /** A refund asked before this moment, and not processed, counts as waiting now. */
  static Instant waitingIfAskedBefore(Instant now) {
    return now.minus(WAITING_AFTER);
  }
}
