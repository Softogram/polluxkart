package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * An admin handed the replacement of an order to a courier, with its delivery challan (#435). It is published in the
 * transaction of the move, so it exists exactly when the move does. An order is replaced at most once, so the order
 * alone names it.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 */
public record OrderReplacementShipped(OrderId order, String number, UserId shopper, Instant at) {

  public OrderReplacementShipped {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
  }
}
