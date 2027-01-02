package com.polluxkart.order.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * An order as the shop keeps it, for the shopper's copy of their data.
 *
 * @param id what the other services call the order by, such as payment for its attempts. Never shown
 * @param number such as PK2612-00042
 * @param status where the goods are, such as PENDING_PAYMENT
 * @param paymentMethod ONLINE or CASH_ON_DELIVERY
 * @param total what the shopper pays, GST included
 * @param coupon the code of the coupon that the order took, or null
 * @param discount what the coupon took off the goods. Zero without one
 * @param deliverTo the address as it was when the order was placed
 * @param lines in the order of the cart
 * @param history each status that the order took, the first one when it was placed (#146)
 */
public record SavedOrder(
    OrderId id,
    String number,
    Instant placedAt,
    String status,
    String paymentMethod,
    Money total,
    @Nullable String coupon,
    Money discount,
    Address deliverTo,
    List<Line> lines,
    List<Step> history) {

  public SavedOrder {
    lines = List.copyOf(lines);
    history = List.copyOf(history);
  }

  /**
   * @param name of whoever takes the parcel
   * @param state such as UTTAR_PRADESH
   */
  public record Address(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      String state,
      String pincode) {}

  /**
   * @param product its name, such as "Galaxy A56"
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param unitPrice what one cost, GST included
   */
  public record Line(String product, String brand, String choices, int quantity, Money unitPrice) {}

  /**
   * One status that the order took.
   *
   * @param status such as PACKED
   * @param by SHOPPER, ADMIN or SYSTEM, the shop itself. Never which admin
   * @param note the few words of why that the mover wrote, or null
   * @param reason why an admin cancelled it, such as OUT_OF_STOCK (#153), or why its shopper asked to return it, such
   *     as DAMAGED (#151). Null for every other step
   * @param deliveredOn the day of India on which the courier delivered the parcel, as the shop recorded it, for a
   *     delivery (#455): {@code at} is when the shop recorded it. Null for every other step
   */
  public record Step(
      String status,
      Instant at,
      String by,
      @Nullable String note,
      @Nullable String reason,
      @Nullable LocalDate deliveredOn) {}
}
