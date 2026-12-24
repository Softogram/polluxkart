package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Razorpay sent the money of a refund back (#145). Published once for each refund, in the transaction that writes it.
 *
 * @param payment the attempt whose money went back
 */
public record RefundProcessed(OrderId order, UUID payment, UUID refund, Money amount, Instant at) {

  public RefundProcessed {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(refund, "refund");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(at, "at");
  }
}
