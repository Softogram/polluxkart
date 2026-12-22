package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;

/**
 * An order was cancelled: by the shop, when its payment failed or ran out, by its shopper, or by an admin. It is
 * published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 * @param from the status that it left: PENDING_PAYMENT, CONFIRMED or PACKED
 */
public record OrderCancelled(OrderId order, String number, UserId shopper, Instant at, String from) {

  public OrderCancelled {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(from, "from");
  }
}
