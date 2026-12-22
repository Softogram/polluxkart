package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order as the shopper is shown it, on its page and in its emails: everything as it was saved when it was placed,
 * and where it stands now. Nothing here is read from catalog or identity, and every amount is the order's own.
 *
 * @param number such as PK2612-00042
 * @param lines in the order of the cart
 * @param units how many things the lines hold together
 * @param goods the lines before any discount
 * @param cashFee what paying in cash added, GST included. Zero for none
 * @param total what the shopper pays: the goods less the discount, the delivery fee and the fee for cash
 * @param fewestDays from the order to the door, as the checkout promised
 */
public record ShownOrder(
    OrderId id,
    String number,
    UserId shopper,
    Instant placedAt,
    OrderStatus status,
    PaymentMethod paymentMethod,
    List<Line> lines,
    int units,
    Money goods,
    Money discount,
    Money deliveryFee,
    Money cashFee,
    Money total,
    Supply supply,
    Money cgst,
    Money sgst,
    Money igst,
    Address deliverTo,
    int fewestDays,
    int mostDays) {

  public ShownOrder {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(number, "number");
    lines = List.copyOf(lines);
    Objects.requireNonNull(deliverTo, "deliverTo");
  }

  /** The same order with these lines. */
  public ShownOrder with(List<Line> lines) {
    return new ShownOrder(
        id, number, shopper, placedAt, status, paymentMethod, lines, units, goods, discount, deliveryFee, cashFee, total,
        supply, cgst, sgst, igst, deliverTo, fewestDays, mostDays);
  }

  /** The page of the order, which asks for the sign-in. */
  public String page() {
    return "/orders/" + number + "/confirmation";
  }

  /**
   * One line as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the one that the checkout showed, whose files never change. Null for none
   * @param unitPrice what one cost, GST included
   * @param amount the price times the quantity
   */
  public record Line(
      String name,
      String brand,
      String choices,
      @Nullable CatalogPicture picture,
      int quantity,
      Money unitPrice,
      Money amount) {}

  /**
   * Where the parcel goes, as it was when the order was placed.
   *
   * @param name of whoever takes the parcel
   * @param district where the directory puts the pincode
   */
  public record Address(
      String name,
      String phone,
      String line1,
      @Nullable String line2,
      @Nullable String landmark,
      String city,
      IndianState state,
      String pincode,
      String district) {

    @Override
    public String toString() {
      return "[address]";
    }
  }
}
