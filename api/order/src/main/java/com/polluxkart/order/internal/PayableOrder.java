package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * An order as its payment needs it (#139).
 *
 * @param total what the payment must have taken, exactly
 * @param reservation the units that the order holds
 */
public record PayableOrder(OrderStatus status, Money total, ReservationId reservation) {

  public PayableOrder {
    Objects.requireNonNull(status, "status");
    Objects.requireNonNull(total, "total");
    Objects.requireNonNull(reservation, "reservation");
  }
}
