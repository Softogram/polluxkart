package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One attempt to pay an order, as payment keeps it. It never holds a card number or anything else that the shopper
 * typed into Razorpay's window: the shop never sees those.
 *
 * @param razorpayOrderId Razorpay's name for it, once Razorpay created it
 * @param razorpayPaymentId Razorpay's name for the payment, once the shopper paid
 * @param capturedAt when the shop learned that Razorpay took the money. Null until then
 * @param mismatch what was not as asked. Null for none. It stays when the right payment came after all
 */
public record SavedPayment(
    OrderId order,
    int attempt,
    Money amount,
    String currency,
    AttemptStatus status,
    @Nullable String razorpayOrderId,
    Instant startedAt,
    @Nullable String razorpayPaymentId,
    @Nullable Instant capturedAt,
    @Nullable PaymentMismatch mismatch) {

  public SavedPayment {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(currency, "currency");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(startedAt, "startedAt");
  }
}
