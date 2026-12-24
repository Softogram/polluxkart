package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.payment.internal.RefundWatch.Heard;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/**
 * When the job refund_reconciliation looks at a refund again (#145). The ids of the cases are those of the test plan,
 * docs/design/test/issue-145-refunds.md.
 */
class RefundWatchTest {

  private static final Instant ASKED = Instant.parse("2026-12-24T10:00:00Z");

  /** U6: an ended refund is never looked at again. */
  @Test
  void anEndedRefundIsNeverLookedAtAgain() {
    assertThat(RefundWatch.next(Heard.ENDED, ASKED.plusSeconds(60), ASKED)).isNull();
  }

  /** U7: a pending one, often while it is young and rarely once it is old. */
  @Test
  void aPendingRefundIsLookedAtLessOftenAsItAges() {
    assertThat(after(Duration.ofMinutes(10))).isEqualTo(Duration.ofMinutes(15));
    assertThat(after(Duration.ofHours(4))).isEqualTo(Duration.ofHours(1));
    assertThat(after(Duration.ofDays(3))).isEqualTo(Duration.ofHours(6));
    assertThat(after(Duration.ZERO)).isEqualTo(Duration.ofMinutes(15));
    assertThat(after(Duration.ofMinutes(-5))).as("a clock that went back").isEqualTo(Duration.ofMinutes(15));
  }

  /** U8 */
  @Test
  void withoutAnAnswerItIsAskedAgainIn15Minutes() {
    Instant look = ASKED.plus(Duration.ofDays(1));

    assertThat(RefundWatch.next(Heard.NO_ANSWER, look, ASKED)).isEqualTo(look.plus(Duration.ofMinutes(15)));
  }

  /** U9: whatever was heard, the next look is after this one's start, so no run takes a refund twice. */
  @Test
  void everyNextLookIsAfterTheLook() {
    for (int hour = 0; hour <= 200; hour++) {
      Instant look = ASKED.plus(Duration.ofHours(hour));
      for (Heard heard : Heard.values()) {
        Instant next = RefundWatch.next(heard, look, ASKED);
        if (heard == Heard.ENDED) {
          assertThat(next).isNull();
        } else {
          assertThat(next).as("%s after %d hours", heard, hour).isAfter(look);
        }
      }
    }
  }

  /** U10: a refund waits, for the alarm, once 2 days went by without its money going back. */
  @Test
  void aRefundWaitsAfterTwoDays() {
    Instant twoDays = ASKED.plus(Duration.ofDays(2));

    assertThat(ASKED.isBefore(RefundWatch.waitingIfAskedBefore(twoDays.minusSeconds(1)))).isFalse();
    assertThat(ASKED.isBefore(RefundWatch.waitingIfAskedBefore(twoDays))).isFalse();
    assertThat(ASKED.isBefore(RefundWatch.waitingIfAskedBefore(twoDays.plusSeconds(1)))).isTrue();
  }

  private static Duration after(Duration age) {
    Instant look = ASKED.plus(age);
    return Duration.between(look, RefundWatch.next(Heard.PENDING, look, ASKED));
  }
}
