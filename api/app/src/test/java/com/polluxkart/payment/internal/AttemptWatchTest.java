package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.payment.api.MoneyOutcome;
import com.polluxkart.payment.internal.AttemptWatch.Next;
import com.polluxkart.payment.internal.AttemptWatch.Step;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * The rule of how long an attempt is watched, and what one look means for it (#143). The ids are those of
 * docs/design/test/issue-143-payment-reconciliation.md.
 */
class AttemptWatchTest {

  private static final Instant STARTED = Instant.parse("2026-12-24T10:00:00.250Z");

  /** A payment that Razorpay dates in the same second, a moment after the attempt began. */
  private static final Instant PAID = Instant.parse("2026-12-24T10:03:00Z");

  /** Written out, not taken from the rule, so that a change of it fails here. */
  private static final Instant END = PAID.plus(Duration.ofDays(4));

  private static final Duration A_MICROSECOND = Duration.ofNanos(1_000);

  /** U1: a capture ends the watch, whenever it comes. */
  @Test
  void aCaptureEndsTheWatch() {
    assertThat(AttemptWatch.after(MoneyOutcome.TAKEN, STARTED.plus(Duration.ofHours(1)), STARTED, PAID))
        .isEqualTo(new Next(Step.DONE, null));
    assertThat(AttemptWatch.after(MoneyOutcome.TAKEN, END.plus(Duration.ofDays(30)), STARTED, PAID))
        .isEqualTo(new Next(Step.DONE, null));
  }

  /** U2: money on its way is stuck until the end of the watch, the end itself too, and given up only after it. */
  @Test
  void moneyOnItsWayIsStuckUntilTheEndAndGivenUpAfterIt() {
    Instant aSecondBefore = END.minusSeconds(1);

    assertThat(AttemptWatch.after(MoneyOutcome.ON_ITS_WAY, aSecondBefore, STARTED, PAID))
        .isEqualTo(new Next(Step.STUCK, aSecondBefore.plus(Duration.ofMinutes(15))));
    assertThat(AttemptWatch.after(MoneyOutcome.ON_ITS_WAY, END, STARTED, PAID))
        .isEqualTo(new Next(Step.STUCK, END.plus(Duration.ofMinutes(15))));
    assertThat(AttemptWatch.after(MoneyOutcome.ON_ITS_WAY, END.plus(A_MICROSECOND), STARTED, PAID))
        .isEqualTo(new Next(Step.GIVEN_UP, null));
  }

  /** U3: no answer is stuck, also long after the end: a watch never ends without an answer. */
  @Test
  void noAnswerIsStuckAndNeverEnds() {
    Instant early = STARTED.plus(Duration.ofHours(2));
    Instant late = END.plus(Duration.ofDays(365));

    assertThat(AttemptWatch.after(MoneyOutcome.UNKNOWN, early, STARTED, null))
        .isEqualTo(new Next(Step.STUCK, early.plus(Duration.ofMinutes(15))));
    assertThat(AttemptWatch.after(MoneyOutcome.UNKNOWN, late, STARTED, PAID))
        .isEqualTo(new Next(Step.STUCK, late.plus(Duration.ofMinutes(15))));
  }

  /** U4: a quiet attempt is asked again after a quarter of its age, from 15 minutes to 12 hours. */
  @Test
  void aQuietAttemptIsAskedLessOftenAsItAges() {
    assertThat(quietAt(Duration.ofHours(1))).isEqualTo(Duration.ofMinutes(15));
    assertThat(quietAt(Duration.ofMinutes(61))).isEqualTo(Duration.ofMinutes(15).plusSeconds(15));
    assertThat(quietAt(Duration.ofHours(8))).isEqualTo(Duration.ofHours(2));
    assertThat(quietAt(Duration.ofHours(48))).isEqualTo(Duration.ofHours(12));
    assertThat(quietAt(Duration.ofDays(3))).isEqualTo(Duration.ofHours(12));
    assertThat(AttemptWatch.quietFor(Duration.ofMinutes(-5))).isEqualTo(Duration.ofMinutes(15));
  }

  /** U5: the last look comes a second after the end, and a look after the end with no money ends the watch. */
  @Test
  void theLastLookComesJustAfterTheEnd() {
    Instant tenMinutesBefore = END.minus(Duration.ofMinutes(10));

    assertThat(AttemptWatch.after(MoneyOutcome.NONE, tenMinutesBefore, STARTED, PAID))
        .isEqualTo(new Next(Step.QUIET, END.plusSeconds(1)));
    assertThat(AttemptWatch.after(MoneyOutcome.NONE, END, STARTED, PAID))
        .isEqualTo(new Next(Step.QUIET, END.plusSeconds(1)));
    assertThat(AttemptWatch.after(MoneyOutcome.NONE, END.plus(A_MICROSECOND), STARTED, PAID))
        .isEqualTo(new Next(Step.DONE, null));
  }

  /** U6: the watch lasts 4 days after the newest payment, or after the start when there is none or only older ones. */
  @Test
  void theWatchEndsFourDaysAfterTheNewestPayment() {
    assertThat(AttemptWatch.end(STARTED, PAID)).isEqualTo(END);
    assertThat(AttemptWatch.end(STARTED, null)).isEqualTo(STARTED.plus(Duration.ofDays(4)));
    // Razorpay writes whole seconds, so the first payment can seem older than the attempt.
    assertThat(AttemptWatch.end(STARTED, Instant.parse("2026-12-24T10:00:00Z")))
        .isEqualTo(STARTED.plus(Duration.ofDays(4)));
    assertThat(AttemptWatch.WATCH_FROM).isEqualTo(Duration.ofHours(1));
    assertThat(AttemptWatch.RAZORPAY_MAY_CAPTURE).isEqualTo(Duration.ofDays(3));
  }

  /** U7: every next look is after the run's start, so no run looks at an attempt twice. */
  @Test
  void everyNextLookIsAfterTheRun() {
    for (MoneyOutcome heard : MoneyOutcome.values()) {
      for (int hours = 1; hours <= 120; hours++) {
        Instant run = STARTED.plus(Duration.ofHours(hours));
        for (Instant newest : new Instant[] {null, PAID, STARTED.plus(Duration.ofHours(hours / 2))}) {
          Next next = AttemptWatch.after(heard, run, STARTED, newest);
          if (next.at() != null) {
            assertThat(next.at()).as(heard + " at hour " + hours).isAfter(run);
          }
        }
      }
    }
    // At the end itself, and the moment before it.
    assertThat(AttemptWatch.after(MoneyOutcome.NONE, END.minusNanos(1_000), STARTED, PAID).at()).isAfter(END);
  }

  /** How long a quiet attempt of this age waits for its next look, far from the end of its watch. */
  private static Duration quietAt(Duration age) {
    Instant run = STARTED.plus(age);
    Next next = AttemptWatch.after(MoneyOutcome.NONE, run, STARTED, null);
    assertThat(next.step()).isEqualTo(Step.QUIET);
    return Duration.between(run, next.at());
  }
}
