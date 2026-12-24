package com.polluxkart.payment.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.payment.internal.RefundLimit.Given;
import com.polluxkart.shared.Money;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Never more than was captured (#145). The ids of the cases are those of the test plan,
 * docs/design/test/issue-145-refunds.md.
 */
class RefundLimitTest {

  private static final Money CAPTURED = new Money(100_000);

  /** U1 */
  @Test
  void withoutRefundsEverythingIsLeft() {
    assertThat(RefundLimit.left(CAPTURED, List.of())).isEqualTo(CAPTURED);
  }

  /** U2: a refund that gave money back, or still may, counts. */
  @ParameterizedTest
  @EnumSource(value = RefundStatus.class, names = {"REQUESTED", "PENDING", "PROCESSED"})
  void aRefundThatMayGiveMoneyBackCounts(RefundStatus status) {
    assertThat(RefundLimit.left(CAPTURED, List.of(new Given(new Money(30_000), status)))).isEqualTo(new Money(70_000));
  }

  /** U3: one that gave nothing back does not. */
  @ParameterizedTest
  @EnumSource(value = RefundStatus.class, names = {"FAILED", "REFUSED"})
  void aRefundThatGaveNothingBackDoesNotCount(RefundStatus status) {
    assertThat(RefundLimit.left(CAPTURED, List.of(new Given(CAPTURED, status)))).isEqualTo(CAPTURED);
  }

  /** U2, U3: together. */
  @Test
  void onlyThoseThatCountAddUp() {
    List<Given> given =
        List.of(
            new Given(new Money(10_000), RefundStatus.PROCESSED),
            new Given(new Money(20_000), RefundStatus.PENDING),
            new Given(new Money(40_000), RefundStatus.FAILED),
            new Given(new Money(5_000), RefundStatus.REQUESTED),
            new Given(new Money(50_000), RefundStatus.REFUSED));

    assertThat(RefundLimit.left(CAPTURED, given)).isEqualTo(new Money(65_000));
  }

  /** U4: exactly what is left fits, and a paisa more does not. */
  @Test
  void exactlyWhatIsLeftFits() {
    List<Given> given = List.of(new Given(new Money(60_000), RefundStatus.PROCESSED));

    assertThat(RefundLimit.fits(CAPTURED, given, new Money(40_000))).isTrue();
    assertThat(RefundLimit.fits(CAPTURED, given, new Money(40_001))).isFalse();
    assertThat(RefundLimit.fits(CAPTURED, List.of(), CAPTURED)).isTrue();
    assertThat(RefundLimit.fits(CAPTURED, List.of(), new Money(100_001))).isFalse();
  }

  /** U4: ₹1 does not fit into 99 paise, and nothing is left below nothing. */
  @Test
  void nothingIsLeftBelowNothing() {
    List<Given> given = List.of(new Given(new Money(99_901), RefundStatus.PROCESSED));

    assertThat(RefundLimit.left(CAPTURED, given)).isEqualTo(new Money(99));
    assertThat(RefundLimit.fits(CAPTURED, given, new Money(100))).isFalse();
    assertThat(RefundLimit.left(CAPTURED, List.of(new Given(new Money(200_000), RefundStatus.PROCESSED))))
        .isEqualTo(Money.ZERO);
  }

  /** U5: a sum past what a long holds is refused, never a wrong sum. */
  @Test
  void aSumPastTheLongRangeIsRefused() {
    List<Given> given =
        List.of(
            new Given(new Money(Long.MAX_VALUE), RefundStatus.PROCESSED),
            new Given(new Money(1), RefundStatus.PENDING));

    assertThatThrownBy(() -> RefundLimit.left(CAPTURED, given)).isInstanceOf(ArithmeticException.class);
  }
}
