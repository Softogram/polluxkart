package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * An order was saved, with its stock held. It is published in the transaction that saves the order, so it exists
 * exactly when the order does.
 *
 * @param number such as PK2612-00042
 */
public record OrderPlaced(OrderId order, String number, UserId shopper, Instant placedAt) {

  public OrderPlaced {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(placedAt, "placedAt");
  }
}
