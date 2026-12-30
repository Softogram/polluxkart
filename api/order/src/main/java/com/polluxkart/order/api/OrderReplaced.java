package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * An admin marked the replacement of an order delivered, once the courier said that it reached its shopper (#435). It
 * is published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved, which is the moment of the delivery
 */
public record OrderReplaced(OrderId order, String number, UserId shopper, Instant at) {

  public OrderReplaced {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
  }
}
