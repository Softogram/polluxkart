package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.inventory.api.ReservationId;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.SkuId;
import com.polluxkart.shared.UserId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * An order as it is saved: a copy of everything that the quote said when the shopper pressed "Place order", so that
 * no later change of a product, a price, a picture or an address reaches it. Nothing here is worked out anew; every
 * amount is the quote's, and so the tax engine's.
 *
 * @param reservation the stock that inventory holds for it
 * @param lines in the order of the cart, the newest first, each with its position from 1
 * @param coupon the code of the coupon whose discount the lines share. Null for an order without one
 * @param cashFee the fee for paying in cash, with its GST. {@link Charge#NONE} for an order paid online
 * @param district where the directory puts the pincode
 * @param fewestDays from the order to the door, as the checkout promised
 */
public record NewOrder(
    OrderId id,
    UserId shopper,
    ReservationId reservation,
    OrderStatus status,
    PaymentMethod paymentMethod,
    PaymentStatus paymentStatus,
    List<Line> lines,
    @Nullable String coupon,
    Charge deliveryFee,
    Charge cashFee,
    Supply supply,
    IndianState placeOfSupply,
    IndianState shop,
    DeliveryAddress address,
    String district,
    int fewestDays,
    int mostDays,
    Instant placedAt) {

  /**
   * One line as it was sold.
   *
   * @param picture the picture that the checkout showed, whose files never change. Null for none
   * @param taxed its amount, its share of the discount, its taxable value and its GST
   */
  public record Line(
      int position,
      SkuId sku,
      String slug,
      String name,
      String brand,
      String choices,
      @Nullable CatalogPicture picture,
      String hsnCode,
      GstRate rate,
      Money mrp,
      Money unitPrice,
      int quantity,
      TaxedLine taxed) {

    public Line {
      Objects.requireNonNull(sku, "sku");
      Objects.requireNonNull(hsnCode, "hsnCode");
      Objects.requireNonNull(taxed, "taxed");
    }
  }

  public NewOrder {
    lines = List.copyOf(lines);
    if (lines.isEmpty()) {
      throw new IllegalArgumentException("an order has at least one line");
    }
  }

  /**
   * The order of a quote that can be placed.
   *
   * @throws IllegalArgumentException for a quote that cannot be placed, which the caller has refused before
   */
  public static NewOrder of(
      OrderId id, UserId shopper, Quote quote, ReservationId reservation, IndianState shop, Instant placedAt) {
    if (!quote.canBePlaced()) {
      throw new IllegalArgumentException("a quote with problems " + quote.problems() + " cannot be placed");
    }
    var lines = new ArrayList<Line>(quote.lines().size());
    for (Quote.Line line : quote.lines()) {
      CatalogVersion version = line.version();
      TaxedLine taxed = Objects.requireNonNull(line.taxed(), "a quote that can be placed has every line on sale");
      lines.add(
          new Line(
              lines.size() + 1,
              version.sku(),
              version.slug(),
              version.name(),
              version.brand(),
              version.choices(),
              version.picture(),
              Objects.requireNonNull(version.hsnCode(), "a version on sale has an HSN code"),
              taxed.rate(),
              version.mrp(),
              version.price(),
              line.quantity(),
              taxed));
    }
    boolean cash = quote.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY;
    var delivery = quote.delivery();
    Quote.Coupon coupon = quote.coupon();
    return new NewOrder(
        id,
        shopper,
        reservation,
        cash ? OrderStatus.CONFIRMED : OrderStatus.PENDING_PAYMENT,
        quote.paymentMethod(),
        cash ? PaymentStatus.COD_PENDING : PaymentStatus.AWAITING,
        lines,
        coupon == null ? null : coupon.code(),
        quote.deliveryFee(),
        quote.cashFee(),
        quote.supply(),
        quote.placeOfSupply(),
        shop,
        quote.address(),
        Objects.requireNonNull(delivery.district(), "a quote that can be placed knows the pincode"),
        Objects.requireNonNull(delivery.fewestDays(), "a quote that can be placed is delivered in days"),
        Objects.requireNonNull(delivery.mostDays(), "a quote that can be placed is delivered in days"),
        placedAt);
  }

  public int units() {
    return lines.stream().mapToInt(Line::quantity).sum();
  }

  /** The lines at their prices, before any discount. */
  public Money goods() {
    return lines.stream().map(line -> line.taxed().amount()).reduce(Money.ZERO, Money::plus);
  }

  public Money discount() {
    return lines.stream().map(line -> line.taxed().discount()).reduce(Money.ZERO, Money::plus);
  }

  /** What the shopper pays: the goods less the discount, the delivery fee and any fee for cash. */
  public Money total() {
    return goods().minus(discount()).plus(deliveryFee.amount()).plus(cashFee.amount());
  }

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

  private Money ofLines(Function<TaxedLine, Money> part) {
    return lines.stream().map(line -> part.apply(line.taxed())).reduce(Money.ZERO, Money::plus);
  }

  /** Each version once, for inventory and for the cart. */
  public List<SkuId> skus() {
    return lines.stream().map(Line::sku).toList();
  }
}
