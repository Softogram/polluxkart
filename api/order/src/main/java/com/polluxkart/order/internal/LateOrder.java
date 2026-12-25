package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * An order as a late payment of it needs it (#144).
 *
 * @param reservation the units that the order holds, or held before they went back
 * @param coupon whether a coupon took part of its price
 * @param cancelledBy who made the move that cancelled it last. None for an order that was never cancelled
 */
public record LateOrder(
    OrderStatus status,
    PaymentMethod method,
    PaymentStatus payment,
    Money total,
    ReservationId reservation,
    boolean coupon,
    Mover.@Nullable Kind cancelledBy) {

  public LateOrder {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(method, "method");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(total, "total");
    Objects.requireNonNull(reservation, "reservation");
  }
}
