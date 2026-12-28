package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * An admin declined the return of an order, which is delivered again. The reason, which its shopper reads, is the note
 * of its move. It is published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 * @param move the id of the move's row in the order's history: an order's return may be declined more than once
 */
public record OrderReturnDeclined(OrderId order, String number, UserId shopper, Instant at, UUID move) {

  public OrderReturnDeclined {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(move, "move");
  }
}
