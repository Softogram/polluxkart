package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An order was cancelled: by the shop, when its payment failed or ran out, by its shopper, or by an admin. It is
 * published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved
 * @param from the status that it left: PENDING_PAYMENT, CONFIRMED or PACKED
 * @param move the id of the move's row in the order's history, from which a listener makes its keys (#137)
 * @param by who cancelled it: SHOPPER, ADMIN, or SYSTEM for the shop itself
 */
public record OrderCancelled(
    OrderId order, String number, UserId shopper, Instant at, String from, UUID move, String by) {

  /** The movers, as the order's history names them. */
  public static final Set<String> MOVERS = Set.of("SHOPPER", "ADMIN", "SYSTEM");

  public OrderCancelled {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(move, "move");
    if (!MOVERS.contains(by)) {
      throw new IllegalArgumentException("no mover " + by);
    }
  }

  /** The shopper cancelled their own order (#137). */
  public boolean byTheShopper() {
    return "SHOPPER".equals(by);
  }

  /** The shop cancelled it itself, because its payment failed or ran out (#142). Not a person's cancel. */
  public boolean byTheShop() {
    return "SYSTEM".equals(by);
  }
}
