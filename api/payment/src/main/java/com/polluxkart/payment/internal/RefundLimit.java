package com.polluxkart.payment.internal;

import com.polluxkart.payment.api.RefundStatus;
import com.polluxkart.shared.Money;
import java.util.List;
import java.util.Objects;

/**
 * How much of a captured attempt can still go back (#145). Pure: it reads no clock and asks nobody. A refund that
 * gave money back, or still may, counts; one that failed or was refused gave nothing back, and does not. The database
 * checks the same sum again ({@code refunds_within_the_capture}).
 */
final class RefundLimit {

  private RefundLimit() {}

  /** One refund of the attempt, as far as the limit cares. */
  record Given(Money amount, RefundStatus status) {

    Given {
      Objects.requireNonNull(amount, "amount");
      Objects.requireNonNull(status, "status");
    }
  }

  /**
   * What is left of the captured money after the refunds that count. Never below nothing.
   *
   * @throws ArithmeticException when the refunds add up past what a {@code long} holds, which no real refunds do
   */
  static Money left(Money captured, List<Given> refunds) {
    long counted = 0;
    for (Given refund : refunds) {
      if (refund.status().counts()) {
        counted = Math.addExact(counted, refund.amount().paise());
      }
    }
    return counted >= captured.paise() ? Money.ZERO : new Money(captured.paise() - counted);
  }

  /** Whether this much more can go back. */
  static boolean fits(Money captured, List<Given> refunds, Money asked) {
    return asked.compareTo(left(captured, refunds)) <= 0;
  }
}
