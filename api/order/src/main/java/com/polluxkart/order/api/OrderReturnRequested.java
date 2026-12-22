package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * The shopper of a delivered order asked to return it. It is published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 */
public record OrderReturnRequested(OrderId order, String number, UserId shopper, Instant at) {

  public OrderReturnRequested {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
  }
}
