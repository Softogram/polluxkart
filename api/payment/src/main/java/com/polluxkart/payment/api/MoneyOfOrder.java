package com.polluxkart.payment.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to {@link PaymentApi#moneyOf}.
 *
 * @param captured what was taken, exactly when it is {@link MoneyOutcome#TAKEN}: the same as the event says
 * @param attempts how many attempts the order has, also those that Razorpay never created
 */
public record MoneyOfOrder(MoneyOutcome outcome, @Nullable PaymentCaptured captured, int attempts) {

  public MoneyOfOrder {
    Objects.requireNonNull(outcome, "outcome");
    if ((outcome == MoneyOutcome.TAKEN) != (captured != null)) {
      throw new IllegalArgumentException("money that was taken says what was taken, and nothing else does");
    }
    if (attempts < 0 || attempts > PaymentApi.MOST_ATTEMPTS || (outcome != MoneyOutcome.NONE && attempts == 0)) {
      throw new IllegalArgumentException("an order has from none to ten attempts, and only one with any has money");
    }
  }
}
