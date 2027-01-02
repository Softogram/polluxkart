package com.polluxkart.order.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * An order reached the shopper. It is not published again when an admin declines a return, so a delivery counts once. It is published in the transaction of the move, so it exists exactly when the move does.
 *
 * @param number such as PK2612-00042
 * @param at when the order moved: the moment that an admin pressed "Mark as delivered"
 * @param deliveredOn the day of India on which the courier delivered it, as the admin gave it (#455), which the return
 *     window counts from. Never before the day the parcel left, and never after the day of {@code at}
 */
public record OrderDelivered(OrderId order, String number, UserId shopper, Instant at, LocalDate deliveredOn) {

  public OrderDelivered {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(shopper, "shopper");
    Objects.requireNonNull(at, "at");
    Objects.requireNonNull(deliveredOn, "deliveredOn");
  }
}
