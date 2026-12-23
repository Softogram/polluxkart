package com.polluxkart.payment.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to {@link PaymentApi#verify}.
 *
 * @param captured what was taken, exactly when it is {@link VerifyOutcome#CAPTURED}: the same as the event says
 */
public record VerifiedPayment(VerifyOutcome outcome, @Nullable PaymentCaptured captured) {

  public VerifiedPayment {
    Objects.requireNonNull(outcome, "outcome");
    if ((outcome == VerifyOutcome.CAPTURED) != (captured != null)) {
      throw new IllegalArgumentException("a captured payment says what was taken, and nothing else does");
    }
  }
}
