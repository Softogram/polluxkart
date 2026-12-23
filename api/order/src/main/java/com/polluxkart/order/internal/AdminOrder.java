package com.polluxkart.order.internal;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order as an admin is shown it (#147): everything that its shopper sees, and also the coupon's code, and who made
 * each move of its history with its note.
 *
 * @param order as its shopper is shown it, with the same history as {@code history}, without who made each move
 * @param coupon the code that the shopper typed, as the coupon has it. Null for none
 * @param history every move, the oldest first, beginning with the status that the order was placed in
 */
public record AdminOrder(ShownOrder order, @Nullable String coupon, List<Step> history) {

  public AdminOrder {
    Objects.requireNonNull(order, "order");
    history = List.copyOf(history);
  }

  /**
   * One move of the order.
   *
   * @param from null for the first row, the status that the order was placed in
   * @param by the shopper, an admin, or the shop
   * @param note what the mover wrote. Null for none
   */
  public record Step(
      @Nullable OrderStatus from, OrderStatus to, Mover by, @Nullable String note, Instant at) {

    /** The same move, as the shopper's page tells of it: without who made it and the note. */
    public ShownOrder.Step shown() {
      return new ShownOrder.Step(from, to, at);
    }
  }
}
