package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to {@link PaymentApi#start}.
 *
 * @param attempt counts the order's attempts from 1. 0 when none was started
 * @param razorpayOrderId what Razorpay's window needs, exactly when it is {@link StartOutcome#CREATED}
 * @param keyId the shop's public key at Razorpay, which the window needs too, exactly when it is created. Never the
 *     secret
 * @param amount what Razorpay's order holds, which Razorpay said back
 * @param currency always INR
 */
public record StartedPayment(
    StartOutcome outcome,
    int attempt,
    @Nullable String razorpayOrderId,
    @Nullable String keyId,
    Money amount,
    String currency) {

  public StartedPayment {
    Objects.requireNonNull(outcome, "outcome");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(currency, "currency");
    boolean created = outcome == StartOutcome.CREATED;
    if (created != (razorpayOrderId != null) || created != (keyId != null)) {
      throw new IllegalArgumentException("a created payment has its Razorpay order and key, and nothing else does");
    }
    boolean refused = outcome == StartOutcome.ATTEMPTS_USED_UP || outcome == StartOutcome.BEING_CHECKED;
    if (refused != (attempt == 0) || attempt < 0) {
      throw new IllegalArgumentException("only a payment that was not started has no attempt");
    }
  }
}
