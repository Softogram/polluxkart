package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An admin recorded that the shopper of a delivered order asked to return it (#151). Its reason is kept with the move,
 * in orders.return_requests. It is published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 * @param move the id of the move's row in the order's history: an order may be asked to return more than once
 */
public record OrderReturnRequested(OrderId order, String number, UserId shopper, Instant at, UUID move) {

  public OrderReturnRequested {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(move, "move");
  }
}
