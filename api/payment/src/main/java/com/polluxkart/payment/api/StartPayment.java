package com.polluxkart.payment.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.util.Objects;
import java.util.UUID;

/**
 * An attempt to take the money of one order.
 *
 * @param orderNumber such as PK2612-00042, which Razorpay keeps as a note, so that the owner finds the order there
 * @param amount the order's stored total, never an amount that a browser sent. Every attempt of one order asks for
 *     the same
 * @param idempotencyKey the key of the shopper's request: the same key again answers with the same attempt
 */
public record StartPayment(OrderId order, String orderNumber, Money amount, UUID idempotencyKey) {

  public StartPayment {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(orderNumber, "orderNumber");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(idempotencyKey, "idempotencyKey");
  }
}
