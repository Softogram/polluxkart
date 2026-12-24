package com.polluxkart.order.internal;

import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.OrderId;
import java.util.Objects;

/**
 * The time to pay an order ran out without its money, and the order is cancelled (#142). Published in the transaction
 * that cancels it, so that the stock goes back and the shopper is told also after a crash. Only the order service
 * listens.
 *
 * @param reservation the units that the order held
 * @param startedPaying whether the order had any attempt to pay it, also one that Razorpay never created
 */
public record PaymentRanOut(OrderId order, ReservationId reservation, boolean startedPaying) {

  public PaymentRanOut {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(reservation, "reservation");
  }
}
