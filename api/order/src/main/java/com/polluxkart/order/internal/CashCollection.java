package com.polluxkart.order.internal;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The cash of an order paid in cash on delivery, recorded by an admin once the courier paid it to the shop (#150).
 * An order has one at most, and it never changes. The design:
 * docs/design/low-level/issue-150-mark-delivered-and-cash-collected.md.
 *
 * @param key the idempotency key of the admin's press, so that a repeat records nothing more
 * @param by the admin who recorded it
 * @param at when it was recorded
 */
public record CashCollection(OrderId order, UUID key, UserId by, Instant at) {

  /**
   * The statuses of an order that reached its shopper, so that the courier took its cash at the door: delivered, and
   * with a return asked for or accepted (#151). The database names the same ({@code
   * cash_collections_of_delivered_cash_orders}).
   */
  static final Set<OrderStatus> AT_ITS_SHOPPER =
      Set.of(OrderStatus.DELIVERED, OrderStatus.RETURN_REQUESTED, OrderStatus.RETURNED);

  public CashCollection {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(key, "key");
    Objects.requireNonNull(by, "by");
    Objects.requireNonNull(at, "at");
  }

  /**
   * Whether an admin may record the cash of an order now: it is paid in cash, its cash is not recorded, and it reached
   * its shopper. The one rule, for the admin's page and for the request alike.
   */
  public static boolean mayRecord(PaymentMethod method, PaymentStatus payment, OrderStatus status) {
    return method == PaymentMethod.CASH_ON_DELIVERY
        && payment == PaymentStatus.COD_PENDING
        && AT_ITS_SHOPPER.contains(status);
  }
}
