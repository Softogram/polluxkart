package com.polluxkart.payment.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to {@link PaymentApi#refund}. Once a refund stands, the shop finishes it by itself, so the caller never
 * needs to ask again.
 *
 * @param refund the refund, exactly when {@link RefundOutcome#ASKED}
 */
public record RefundAnswer(RefundOutcome outcome, @Nullable SavedRefund refund) {

  public RefundAnswer {
    Objects.requireNonNull(outcome, "outcome");
    if ((outcome == RefundOutcome.ASKED) != (refund != null)) {
      throw new IllegalArgumentException("only an asked refund names one, and it always does");
    }
  }
}
