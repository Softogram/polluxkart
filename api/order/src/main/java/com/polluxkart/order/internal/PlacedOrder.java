package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.Objects;

/**
 * An order that is saved, as the shopper is told of it. Every repeat of the attempt that placed it gets the same, read
 * from the order, whose amounts never change.
 *
 * @param number such as PK2612-00042, which the shopper and the shop call it by
 */
public record PlacedOrder(
    OrderId id, String number, OrderStatus status, PaymentMethod paymentMethod, Money total, Instant placedAt) {

  public PlacedOrder {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(paymentMethod, "paymentMethod");
    Objects.requireNonNull(total, "total");
    Objects.requireNonNull(placedAt, "placedAt");
  }
}
