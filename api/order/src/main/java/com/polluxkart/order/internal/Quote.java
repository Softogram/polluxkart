package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * Every amount of a checkout, worked out from today's data: each line with its GST, the delivery fee, and the
 * total, which is only ever a sum of those. The website shows it as it is, and placing an order (#133) works it out
 * once more and stores its lines.
 *
 * <p>A quote is always given, also when the order cannot be placed as it stands: then {@link #problems} says why,
 * and the page says what to change. So a shopper always sees what they chose and what it costs.
 *
 * @param address a copy of the shopper's address, as an order keeps it
 * @param delivery what inventory says about delivery to its pincode
 * @param shop the state where the shop was registered when this was worked out, which {@code supply} follows
 * @param placeOfSupply the state that the GST follows: the one that the directory knows for the pincode, or the
 *     address's own when the directory does not know the pincode
 * @param lines in the order of the cart, the newest first
 * @param coupon the code that the shopper typed, with whether it works. Null when they typed none
 * @param deliveryFee the delivery fee with its GST, as the rule of the delivery fee gives it for these goods
 * @param freeDeliveryFrom the value of goods from which delivery is free, to tell the shopper. Null when there is
 *     none, and when delivery is free for every order
 * @param cashFee the fee for paying in cash with its GST, when the shopper chose cash. {@link Charge#NONE} for online
 *     payment
 * @param cash whether this order may be paid in cash, and the rule of cash, for whichever way to pay was chosen
 * @param problems what stops the order, in a fixed order. Empty when it can be placed
 */
public record Quote(
    DeliveryAddress address,
    DeliveryEstimate delivery,
    IndianState shop,
    IndianState placeOfSupply,
    Supply supply,
    List<Line> lines,
    @Nullable Coupon coupon,
    Charge deliveryFee,
    @Nullable Money freeDeliveryFrom,
    PaymentMethod paymentMethod,
    Charge cashFee,
    Cash cash,
    List<Problem> problems) {

  /** What stops an order. Each one has its own sentence on the page. */
  public enum Problem {
    /** The cart holds nothing. */
    EMPTY_CART,
    /** A line cannot be ordered as it is: its {@link Line#stock()} says why. */
    LINES_TO_CHANGE,
    /** The directory does not know the pincode of the address. */
    UNKNOWN_PINCODE,
    /** The directory puts the pincode in another state than the address says, and GST follows the state. */
    STATE_DOES_NOT_FIT,
    /** The shop does not deliver to the pincode, or admins have not decided yet whether it does. */
    NOT_DELIVERED,
    /** Cash on delivery was chosen, and the shop does not offer it at this address. */
    CASH_NOT_OFFERED,
    /** Cash on delivery was chosen, and the total with the fee for cash is above the highest total in cash (#134). */
    CASH_ABOVE_LIMIT,
    /** Cash on delivery was chosen, and the shopper has the most of open cash orders already (#134). */
    CASH_ORDERS_AT_LIMIT,
    /** The coupon that the shopper typed does not work: {@link Coupon#outcome()} says why. */
    COUPON_REFUSED;

    /** A rule of cash on delivery, which paying online lifts. */
    public boolean ofCash() {
      return switch (this) {
        case CASH_NOT_OFFERED, CASH_ABOVE_LIMIT, CASH_ORDERS_AT_LIMIT -> true;
        case EMPTY_CART, LINES_TO_CHANGE, UNKNOWN_PINCODE, STATE_DOES_NOT_FIT, NOT_DELIVERED, COUPON_REFUSED ->
            false;
      };
    }
  }

  /**
   * A code that the shopper typed, and whether it works. What it takes off is each line's {@link TaxedLine#discount()},
   * which {@link #discount()} adds up.
   *
   * @param code as the shop keeps it, in capitals and without spaces
   * @param outcome {@link CouponOutcome#APPLIES} when it takes something off this order
   * @param minimumOrder what the goods must come to, when that is why it does not work. Null otherwise
   */
  public record Coupon(String code, CouponOutcome outcome, @Nullable Money minimumOrder) {

    public Coupon {
      Objects.requireNonNull(code, "code");
      Objects.requireNonNull(outcome, "outcome");
      if ((outcome == CouponOutcome.BELOW_MINIMUM) != (minimumOrder != null)) {
        throw new IllegalArgumentException("the minimum order is told exactly when the goods are below it");
      }
    }

    public boolean applies() {
      return outcome == CouponOutcome.APPLIES;
    }
  }

  /**
   * Whether this order may be paid in cash, told also when the shopper chose to pay online, so that the page can say
   * why not before they choose.
   *
   * @param refusals each rule of cash that does not hold, in the order of {@link Problem}: {@link
   *     Problem#CASH_NOT_OFFERED} alone where the area does not offer cash, else either limit or both. Empty when the
   *     order may be paid in cash
   * @param fee what paying in cash adds to this order, GST included, also when online payment was chosen
   * @param mostTotal the highest total in cash, to name it
   * @param openOrdersMost the most of open cash orders of one shopper, to name it
   * @param openOrders how many orders in cash this shopper has on their way now, to say it. It may be above the most
   *     after an admin lowered it
   */
  public record Cash(List<Problem> refusals, Money fee, Money mostTotal, int openOrdersMost, int openOrders) {

    public Cash {
      refusals = List.copyOf(refusals);
      Objects.requireNonNull(fee, "fee");
      Objects.requireNonNull(mostTotal, "mostTotal");
    }

    /** Every rule of cash holds. */
    public boolean allowed() {
      return refusals.isEmpty();
    }
  }

  /** Whether a line can be ordered as it is, in words that never say how many units there are. */
  public enum Stock {
    IN_STOCK,
    /** At least one can be bought now, but fewer than the line holds. */
    SHORT_OF_STOCK,
    OUT_OF_STOCK,
    /** Nobody can buy it now, so it has no price. */
    NOT_ON_SALE
  }

  /**
   * One line of the cart.
   *
   * @param taxed its amount and GST at today's price. Null for a line that is not on sale, which counts in no sum
   */
  public record Line(CatalogVersion version, int quantity, Stock stock, @Nullable TaxedLine taxed) {

    public Line {
      Objects.requireNonNull(version, "version");
      Objects.requireNonNull(stock, "stock");
      if ((stock == Stock.NOT_ON_SALE) != (taxed == null)) {
        throw new IllegalArgumentException("a line has a price exactly when it is on sale");
      }
    }
  }

  public Quote {
    Objects.requireNonNull(address, "address");
    Objects.requireNonNull(delivery, "delivery");
    Objects.requireNonNull(shop, "shop");
    Objects.requireNonNull(placeOfSupply, "placeOfSupply");
    Objects.requireNonNull(supply, "supply");
    Objects.requireNonNull(deliveryFee, "deliveryFee");
    Objects.requireNonNull(paymentMethod, "paymentMethod");
    Objects.requireNonNull(cashFee, "cashFee");
    Objects.requireNonNull(cash, "cash");
    if (paymentMethod == PaymentMethod.ONLINE && !cashFee.amount().equals(Money.ZERO)) {
      throw new IllegalArgumentException("an order paid online pays no fee for cash");
    }
    lines = List.copyOf(lines);
    problems = List.copyOf(problems);
  }

  /** Nothing stops the order. */
  public boolean canBePlaced() {
    return problems.isEmpty();
  }

  /** How many things the lines on sale hold together. */
  public int units() {
    return lines.stream().filter(line -> line.taxed() != null).mapToInt(Line::quantity).sum();
  }

  /** The lines on sale at today's prices, GST included, before any discount. */
  public Money goods() {
    return ofLines(TaxedLine::amount);
  }

  /** What the coupon takes off the goods, never the delivery fee. Zero without a coupon that applies. */
  public Money discount() {
    return ofLines(TaxedLine::discount);
  }

  /** What the shopper pays: the goods less the discount, the delivery fee and any fee for cash, GST included. */
  public Money total() {
    return ofLines(TaxedLine::net).plus(deliveryFee.amount()).plus(cashFee.amount());
  }

  /** The value of the goods and the fees without GST. */
  public Money taxable() {
    return ofLines(TaxedLine::taxable).plus(deliveryFee.taxable()).plus(cashFee.taxable());
  }

  public Money cgst() {
    return ofLines(TaxedLine::cgst).plus(deliveryFee.cgst()).plus(cashFee.cgst());
  }

  public Money sgst() {
    return ofLines(TaxedLine::sgst).plus(deliveryFee.sgst()).plus(cashFee.sgst());
  }

  public Money igst() {
    return ofLines(TaxedLine::igst).plus(deliveryFee.igst()).plus(cashFee.igst());
  }

  /** All the GST inside the total. */
  public Money tax() {
    return cgst().plus(sgst()).plus(igst());
  }

  private Money ofLines(Function<TaxedLine, Money> part) {
    return lines.stream()
        .map(Line::taxed)
        .filter(Objects::nonNull)
        .map(part)
        .reduce(Money.ZERO, Money::plus);
  }
}
