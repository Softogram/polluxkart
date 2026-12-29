package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * An admin received an order that its shopper returned, and accepted it with a replacement of the same item at no
 * charge, in place of a refund (#403). It is published in the transaction of the move, so it exists exactly when the
 * move does. An order is accepted at most once, so the order alone names it.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 */
public record OrderReplacementDue(OrderId order, String number, UserId shopper, Instant at) {

  public OrderReplacementDue {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
  }
}
