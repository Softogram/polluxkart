package com.polluxkart.invoice.api;

import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * What the invoice of an order says about it, as the order stores it. Every amount is copied and none is worked out:
 * the rules here only refuse amounts that do not add up.
 *
 * @param orderNumber such as PK2612-00042
 * @param orderedAt when the shopper placed the order
 * @param payment how they pay
 * @param shop the state that the order's GST was worked out from. The invoice is refused when it is not the shop's any
 *     more
 * @param placeOfSupply where the goods went, which decides between CGST with SGST and IGST
 * @param lines the goods in the order of the order, and then the fees
 * @param discount what the lines' discounts are together
 * @param total what the buyer pays, GST included
 * @param taxable the value inside the total, without GST
 */
public record IssueInvoice(
    OrderId order,
    String orderNumber,
    Instant orderedAt,
    Payment payment,
    Buyer buyer,
    IndianState shop,
    IndianState placeOfSupply,
    List<Line> lines,
    Money discount,
    Money total,
    Money taxable,
    Money cgst,
    Money sgst,
    Money igst) {

  public IssueInvoice {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(orderNumber, "orderNumber");
    Objects.requireNonNull(orderedAt, "orderedAt");
    Objects.requireNonNull(payment, "payment");
    Objects.requireNonNull(buyer, "buyer");
    Objects.requireNonNull(shop, "shop");
    Objects.requireNonNull(placeOfSupply, "placeOfSupply");
    lines = List.copyOf(lines);
    if (lines.stream().noneMatch(line -> line.kind() == Kind.GOODS)) {
      throw new IllegalArgumentException("an invoice has a line of goods");
    }
    adds("discount", discount, lines, Line::discount);
    adds("total", total, lines, Line::total);
    adds("taxable value", taxable, lines, Line::taxable);
    adds("CGST", cgst, lines, Line::cgst);
    adds("SGST", sgst, lines, Line::sgst);
    adds("IGST", igst, lines, Line::igst);
    boolean fits = shop == placeOfSupply ? isNothing(igst) : isNothing(cgst) && isNothing(sgst);
    if (!fits) {
      throw new IllegalArgumentException("inside one state the GST is CGST and SGST, and between two it is IGST");
    }
  }

  private static void adds(String what, Money stored, List<Line> lines, Function<Line, Money> part) {
    if (!lines.stream().map(part).reduce(Money.ZERO, Money::plus).equals(stored)) {
      throw new IllegalArgumentException("the " + what + " is not that of the lines together");
    }
  }

  private static boolean isNothing(Money amount) {
    return amount.equals(Money.ZERO);
  }

  /** How an order is paid. */
  public enum Payment {
    /** Before it was packed. */
    ONLINE,
    /** To the courier, at the door. */
    CASH_ON_DELIVERY
  }

  /** What a line is for. */
  public enum Kind {
    GOODS,
    /** What the delivery costs. */
    DELIVERY_FEE,
    /** What it costs to pay in cash at the door. */
    CASH_FEE
  }

  /**
   * One line, with one GST rate. The order taxes a fee at the rates of its goods, so a fee over goods of two rates is
   * two lines.
   *
   * @param product what was sold. Null exactly for a fee
   * @param gstRateBps in hundredths of a percent, so 1800 is 18%
   * @param unitPrice what one costs, GST included. For a fee, its amount
   * @param quantity 1 for a fee
   * @param amount the price times the quantity
   * @param discount the line's share of the coupon. Nothing for a fee
   * @param taxable the value of what is left after the discount, without GST
   */
  public record Line(
      Kind kind,
      @Nullable Product product,
      int gstRateBps,
      Money unitPrice,
      int quantity,
      Money amount,
      Money discount,
      Money taxable,
      Money cgst,
      Money sgst,
      Money igst) {

    public Line {
      Objects.requireNonNull(kind, "kind");
      if ((kind == Kind.GOODS) != (product != null)) {
        throw new IllegalArgumentException("goods name their product, and a fee has none");
      }
      if (kind != Kind.GOODS && (quantity != 1 || !isNothing(discount))) {
        throw new IllegalArgumentException("a fee is one amount without a discount");
      }
      if (unitPrice.paise() <= 0 || quantity <= 0) {
        throw new IllegalArgumentException("a line is worth something: leave a fee of nothing out");
      }
      if (!unitPrice.times(quantity).equals(amount)) {
        throw new IllegalArgumentException("the amount is not the price times the quantity");
      }
      if (!taxable.plus(cgst).plus(sgst).plus(igst).equals(amount.minus(discount))) {
        throw new IllegalArgumentException("the value and the GST are not the amount without the discount");
      }
    }

    /** What the buyer pays for the line, GST included. */
    Money total() {
      return amount.minus(discount);
    }
  }

  /**
   * A product as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param hsnCode the tax office's number for the kind of goods, of 4, 6 or 8 digits
   */
  public record Product(String name, String brand, String choices, String hsnCode) {}

  /**
   * Whom the goods went to, from the address of the order.
   *
   * @param line1 flat, house number and building
   * @param line2 street and area
   */
  public record Buyer(
      String name, String line1, @Nullable String line2, String city, IndianState state, String pincode) {

    /** Nobody's home belongs into a log. */
    @Override
    public String toString() {
      return "[buyer]";
    }
  }
}
