package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.MoneyOutcome;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * How long the job {@code payment_reconciliation} watches an attempt, and what one look means for it (#143). Pure: it
 * reads no clock and asks nobody. The design: docs/design/low-level/issue-143-payment-reconciliation.md.
 *
 * <p>Razorpay captures by itself up to 3 days after a payment was created, the longest window of its automatic
 * capture, and asks the bank about a failed payment for 3 days too. So until then any payment of an attempt may still
 * become the shop's money, and the watch lasts a day more than that.
 */
final class AttemptWatch {

  /**
   * An attempt is watched from this long after it began: at least 30 minutes after its order's stock hold, which ends
   * 30 minutes after placing, because an attempt begins at most 23 minutes after it. Before, the page's report,
   * Razorpay's messages and order's job settle the money.
   */
  static final Duration WATCH_FROM = Duration.ofHours(1);

  /** How long after a payment was created Razorpay may still capture it by itself, as its documentation says. */
  static final Duration RAZORPAY_MAY_CAPTURE = Duration.ofDays(3);

  /** How long after its newest payment an attempt is watched: a day more than Razorpay's own time. */
  static final Duration WATCH_FOR = RAZORPAY_MAY_CAPTURE.plusDays(1);

  /** A stuck attempt is asked about again this soon. */
  static final Duration AGAIN_WHEN_STUCK = Duration.ofMinutes(15);

  /** A quiet attempt is asked about again after a quarter of its age, but never sooner than this. */
  static final Duration QUIET_AT_LEAST = Duration.ofMinutes(15);

  /** Nor later than this. */
  static final Duration QUIET_AT_MOST = Duration.ofHours(12);

  private AttemptWatch() {}

  /** Where an attempt stands after a look. */
  enum Step {
    /** Razorpay holds money of exactly the amount that it has not taken, or gave no answer. Counted for the alarm. */
    STUCK,
    /** Razorpay holds no such money now, and may still be paid: a failed payment can be authorized late. */
    QUIET,
    /** Its money was taken, or Razorpay can no longer be paid for it. Never looked at again. */
    DONE,
    /** Razorpay still calls money of it authorized or at work after it could no longer capture it. */
    GIVEN_UP
  }

  /**
   * @param at when the attempt is looked at next, always after the look's run began; nothing when never again
   */
  record Next(Step step, @Nullable Instant at) {

    Next {
      Objects.requireNonNull(step, "step");
      if ((at == null) != (step == Step.DONE || step == Step.GIVEN_UP)) {
        throw new IllegalArgumentException("only a watch that ended has no next look");
      }
    }
  }

  /**
   * The last moment of the watch: 4 days after the attempt's newest payment, or after its start when it has none or
   * only ones that Razorpay dates before it, which happens because Razorpay writes whole seconds.
   */
  static Instant end(Instant started, @Nullable Instant newestPayment) {
    Instant from = newestPayment != null && newestPayment.isAfter(started) ? newestPayment : started;
    return from.plus(WATCH_FOR);
  }

  /**
   * What follows from one look.
   *
   * @param heard what Razorpay said of the attempt's money, as {@code RazorpayMoney} wrote it
   * @param run when the look's run began
   * @param started when the attempt began
   * @param newestPayment when Razorpay created the newest payment that it named
   */
  static Next after(MoneyOutcome heard, Instant run, Instant started, @Nullable Instant newestPayment) {
    Instant end = end(started, newestPayment);
    boolean over = run.isAfter(end);
    return switch (heard) {
      case TAKEN -> new Next(Step.DONE, null);
      // A watch never ends without an answer: the money may have been taken meanwhile.
      case UNKNOWN -> new Next(Step.STUCK, run.plus(AGAIN_WHEN_STUCK));
      case ON_ITS_WAY -> over ? new Next(Step.GIVEN_UP, null) : new Next(Step.STUCK, run.plus(AGAIN_WHEN_STUCK));
      case NONE -> {
        if (over) {
          yield new Next(Step.DONE, null);
        }
        Instant later = run.plus(quietFor(Duration.between(started, run)));
        // The last look comes just after the end, when Razorpay can no longer be paid.
        Instant last = end.plusSeconds(1);
        yield new Next(Step.QUIET, later.isBefore(last) ? later : last);
      }
    };
  }

  /** A quarter of the attempt's age, from 15 minutes to 12 hours: often while it is young, rarely once it is old. */
  static Duration quietFor(Duration age) {
    Duration quarter = age.dividedBy(4);
    if (quarter.compareTo(QUIET_AT_LEAST) < 0) {
      return QUIET_AT_LEAST;
    }
    return quarter.compareTo(QUIET_AT_MOST) > 0 ? QUIET_AT_MOST : quarter;
  }
}
