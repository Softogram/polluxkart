package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One refund, as payment keeps it (#145).
 *
 * @param id the shop's, also Razorpay's receipt of it
 * @param payment the attempt whose money goes back
 * @param attempt that attempt's number, from 1
 * @param razorpayRefundId Razorpay's name for it, by which a person finds it in Razorpay's dashboard, once known
 * @param endedAt when it was processed, failed or refused
 */
public record SavedRefund(
    UUID id,
    OrderId order,
    UUID payment,
    int attempt,
    Money amount,
    RefundReason reason,
    RefundStatus status,
    Instant requestedAt,
    @Nullable String razorpayRefundId,
    @Nullable Instant endedAt) {

  public SavedRefund {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(requestedAt, "requestedAt");
    if (status.ended() != (endedAt != null)) {
      throw new IllegalArgumentException("a refund has an end exactly when it ended");
    }
  }
}
