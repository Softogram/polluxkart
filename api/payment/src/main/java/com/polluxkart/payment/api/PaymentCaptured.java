package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Razorpay took the money of an attempt: exactly its amount, in rupees. Published once for each attempt, in the
 * transaction that writes it.
 *
 * @param payment the attempt's id, the same whoever told the shop of it
 */
public record PaymentCaptured(OrderId order, UUID payment, Money amount, Instant at) {

  public PaymentCaptured {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(at, "at");
  }
}
