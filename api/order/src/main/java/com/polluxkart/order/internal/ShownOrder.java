package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order as the shopper is shown it, on its page and in its emails: everything as it was saved when it was placed,
 * and where it stands now. Nothing here is read from catalog or identity, and every amount is the order's own.
 *
 * @param number such as PK2612-00042
 * @param paymentStatus where the money is, as the order's row has it now
 * @param lines in the order of the cart
 * @param units how many things the lines hold together
 * @param goods the lines before any discount
 * @param cashFee what paying in cash added, GST included. Zero for none
 * @param total what the shopper pays: the goods less the discount, the delivery fee and the fee for cash
 * @param fewestDays from the order to the door, as the checkout promised
 * @param history every move of the order, the oldest first, beginning with the status that it was placed in
 */
public record ShownOrder(
    OrderId id,
    String number,
    UserId shopper,
    Instant placedAt,
    OrderStatus status,
    PaymentMethod paymentMethod,
    PaymentStatus paymentStatus,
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
    int mostDays,
    List<Step> history) {

  public ShownOrder {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(number, "number");
    lines = List.copyOf(lines);
    Objects.requireNonNull(deliverTo, "deliverTo");
    history = List.copyOf(history);
  }

  /** The same order with these lines and this history. */
  public ShownOrder with(List<Line> lines, List<Step> history) {
    return new ShownOrder(
        id, number, shopper, placedAt, status, paymentMethod, paymentStatus, lines, units, goods, discount, deliveryFee,
        cashFee, total, supply, cgst, sgst, igst, deliverTo, fewestDays, mostDays, history);
  }

  /** The order's own page in the shopper's account, which asks for the sign-in (#136). */
  public String page() {
    return pageOf(number);
  }

  /** The page of the order with this number. */
  public static String pageOf(String number) {
    return "/account/orders/" + number;
  }

  /**
   * One move of the order. It names no mover and holds no note: those are for the shop.
   *
   * @param from null for the first row, the status that the order was placed in
   * @param at when it moved: for a delivery, the moment that an admin recorded it
   * @param deliveredOn the day of India on which the courier delivered the parcel, for a delivery (#455). Null for
   *     every other move
   */
  public record Step(@Nullable OrderStatus from, OrderStatus to, Instant at, @Nullable LocalDate deliveredOn) {}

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
