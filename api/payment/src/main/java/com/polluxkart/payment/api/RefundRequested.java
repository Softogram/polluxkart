package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A refund was written down, before Razorpay is asked (#145). Published once, in the transaction that writes it.
 *
 * @param payment the attempt whose money goes back
 */
public record RefundRequested(
    OrderId order, UUID payment, UUID refund, Money amount, RefundReason reason, Instant at) {

  public RefundRequested {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(refund, "refund");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(reason, "reason");
    Objects.requireNonNull(at, "at");
  }
}
