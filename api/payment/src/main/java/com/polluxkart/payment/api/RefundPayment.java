package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.util.Objects;
import java.util.UUID;

/**
 * Give back this much of the money of one captured attempt (#145).
 *
 * @param payment the attempt, by the id that {@link PaymentCaptured#payment()} and {@link PaymentApi#taken} give
 * @param amount at least 1 rupee, as Razorpay refunds no less
 * @param key the caller's own: the same key again gets the same refund, and never a second one
 */
public record RefundPayment(OrderId order, UUID payment, Money amount, RefundReason reason, UUID key) {

  /** Razorpay refunds at least this much. */
  public static final long LEAST_PAISE = 100;

  public RefundPayment {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(key, "key");
    if (amount.paise() < LEAST_PAISE) {
      throw new IllegalArgumentException("Razorpay refunds at least 1 rupee");
    }
  }
}
