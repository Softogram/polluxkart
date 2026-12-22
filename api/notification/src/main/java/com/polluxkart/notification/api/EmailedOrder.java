package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * An order as an email tells of it. Every amount is the order's own, as it was placed, GST included, so the email
 * adds nothing up. It holds nothing of any other order.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /orders/PK2612-00042/confirmation, which asks for the sign-in
 * @param lines in the order of the cart
 * @param units how many things the lines hold together
 * @param goods the lines before any discount
 * @param discount what a coupon took off. Zero for none
 * @param deliveryFee zero when delivery is free
 * @param cashFee what paying in cash added. Zero for none, and for an order paid online
 * @param total what the shopper pays
 * @param withinState whether the GST is CGST and SGST, inside the shop's own state, or IGST, to another state
 * @param fewestDays from the order to the door, as the checkout promised
 */
public record EmailedOrder(
    String number,
    String page,
    List<Line> lines,
    int units,
    Money goods,
    Money discount,
    Money deliveryFee,
    Money cashFee,
    Money total,
    boolean withinState,
    Money cgst,
    Money sgst,
    Money igst,
    Address deliverTo,
    int fewestDays,
    int mostDays) {

  public EmailedOrder {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(page, "page");
    lines = List.copyOf(lines);
    Objects.requireNonNull(deliverTo, "deliverTo");
  }

  /**
   * One line as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param unitPrice what one cost
   * @param amount the price times the quantity
   */
  public record Line(String brand, String name, String choices, int quantity, Money unitPrice, Money amount) {}

  /**
   * Where the parcel goes, as it was when the order was placed.
   *
   * @param name of whoever takes the parcel
   * @param phone ten digits
   * @param state in words, such as "Uttar Pradesh"
   */
  public record Address(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      String pincode,
      String state) {

    @Override
    public String toString() {
      return "[address]";
    }
  }

  @Override
  public String toString() {
    return "[order " + number + "]";
  }
}
