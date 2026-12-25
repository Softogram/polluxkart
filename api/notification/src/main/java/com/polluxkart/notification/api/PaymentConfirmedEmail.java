package com.polluxkart.notification.api;

import java.util.Objects;

/**
 * Tells a shopper that the shop has the payment of their order, and what the order holds.
 *
 * @param cameBack the payment reached the shop after the time to pay ran out, the shop had cancelled the order, and
 *     the order is confirmed again now (#144)
 */
public record PaymentConfirmedEmail(EmailedOrder order, boolean cameBack) {

  public PaymentConfirmedEmail {
    Objects.requireNonNull(order, "order");
  }
}
