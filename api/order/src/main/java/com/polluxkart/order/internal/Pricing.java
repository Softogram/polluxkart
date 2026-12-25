package com.polluxkart.order.internal;

import com.polluxkart.cart.api.CartLine;
import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.identity.api.DeliveryAddress;
import com.polluxkart.inventory.api.Available;
import com.polluxkart.inventory.api.DeliveryEstimate;
import com.polluxkart.inventory.api.DeliveryOutcome;
import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Builds a quote from what the other services answered, with no database, no clock and no framework, so that every
 * rule of it is tested with plain numbers. Every amount comes from {@link TaxEngine}, and nothing here adds a tax or
 * rounds.
 */
final class Pricing {

  private Pricing() {}

  /**
   * @param cart the lines of the cart, the newest first
   * @param versions what catalog says of them now. A version that catalog does not know is left out, as the cart
   *     leaves it out
   * @param available how many units of each version on sale can be bought now
   * @param deliveryFee the rule of the delivery fee, which this applies to the goods
   * @param cashRule the rule of cash on delivery
   * @param openCashOrders how many orders paid in cash the shopper has on their way now
   * @param shop the state that the shop is registered in
   * @param coupon what promotion says of the code that the shopper typed. Null when they typed none
   */
  static Quote quote(
      DeliveryAddress address,
      List<CartLine> cart,
      List<CatalogVersion> versions,
      List<Available> available,
      DeliveryEstimate delivery,
      PaymentMethod paymentMethod,
      DeliveryFeeRule deliveryFee,
      CashRule cashRule,
      int openCashOrders,
      IndianState shop,
      @Nullable CouponCheck coupon) {
    Map<SkuId, CatalogVersion> known =
        versions.stream().collect(Collectors.toMap(CatalogVersion::sku, Function.identity()));
    Map<SkuId, Integer> units =
        available.stream().collect(Collectors.toMap(Available::sku, Available::units));
    IndianState placeOfSupply = delivery.state() != null ? delivery.state() : address.state();
    Supply supply = Supply.of(shop, placeOfSupply);

    // First the lines on sale with their prices, which the engine taxes together, then each line in its place.
    var found = new ArrayList<CatalogVersion>();
    var quantities = new ArrayList<Integer>();
    var priced = new ArrayList<PricedLine>();
    for (CartLine line : cart) {
      CatalogVersion version = known.get(line.sku());
      if (version == null) {
        continue;
      }
      found.add(version);
      quantities.add(line.quantity());
      if (version.onSale()) {
        priced.add(
            new PricedLine(
                version.price().times(line.quantity()),
                new GstRate(Objects.requireNonNull(version.gstRateBps(), "a version on sale has a rate"))));
      }
    }
    Money goods = priced.stream().map(PricedLine::amount).reduce(Money.ZERO, Money::plus);
    Quote.Coupon typed = couponOf(coupon, goods);
    // The discount comes off the goods only, and the engine splits it across the lines before their GST.
    CouponTerms terms = coupon == null ? null : coupon.terms();
    Money discount = terms != null && typed != null && typed.applies() ? terms.discountOn(goods) : Money.ZERO;
    TaxedOrder order = TaxEngine.order(priced, discount, supply);
    List<TaxedLine> taxed = order.lines();
    var lines = new ArrayList<Quote.Line>(found.size());
    int next = 0;
    for (int i = 0; i < found.size(); i++) {
      CatalogVersion version = found.get(i);
      int quantity = quantities.get(i);
      if (!version.onSale()) {
        lines.add(new Quote.Line(version, quantity, Quote.Stock.NOT_ON_SALE, null));
        continue;
      }
      lines.add(
          new Quote.Line(
              version, quantity, stockOf(units.getOrDefault(version.sku(), 0), quantity), taxed.get(next++)));
    }

    // What the shopper pays for the goods, after any discount, decides the fee.
    Charge delivered = Charge.of(deliveryFee.feeFor(order.net()), priced, supply);
    Money cashFee = cashRule.feeFor(order.net());
    Quote.Cash cash =
        new Quote.Cash(
            cashRefusals(
                delivery.cashOnDelivery(),
                // What the courier would collect.
                order.net().plus(delivered.amount()).plus(cashFee),
                openCashOrders,
                cashRule),
            cashFee,
            cashRule.mostTotal(),
            cashRule.openOrdersMost(),
            openCashOrders);
    boolean inCash = paymentMethod == PaymentMethod.CASH_ON_DELIVERY;
    Set<Quote.Problem> problems = EnumSet.noneOf(Quote.Problem.class);
    if (lines.isEmpty()) {
      problems.add(Quote.Problem.EMPTY_CART);
    }
    if (lines.stream().anyMatch(line -> line.stock() != Quote.Stock.IN_STOCK)) {
      problems.add(Quote.Problem.LINES_TO_CHANGE);
    }
    if (delivery.outcome() == DeliveryOutcome.UNKNOWN_PINCODE) {
      problems.add(Quote.Problem.UNKNOWN_PINCODE);
    }
    if (delivery.state() != null && delivery.state() != address.state()) {
      problems.add(Quote.Problem.STATE_DOES_NOT_FIT);
    }
    if (delivery.outcome() == DeliveryOutcome.NOT_DELIVERED
        || delivery.outcome() == DeliveryOutcome.NOT_DECIDED) {
      problems.add(Quote.Problem.NOT_DELIVERED);
    }
    if (inCash) {
      problems.addAll(cash.refusals());
    }
    if (typed != null && !typed.applies()) {
      problems.add(Quote.Problem.COUPON_REFUSED);
    }
    return new Quote(
        address,
        delivery,
        shop,
        placeOfSupply,
        supply,
        lines,
        typed,
        delivered,
        deliveryFee.freeFromToTell(),
        paymentMethod,
        // Taxed like the goods, as the delivery fee is.
        inCash ? Charge.of(cashFee, priced, supply) : Charge.NONE,
        cash,
        List.copyOf(problems));
  }

  /**
   * The coupon as the quote shows it: what promotion said, and below its minimum order when the goods do not reach
   * it. Null without a code.
   */
  static Quote.@Nullable Coupon couponOf(@Nullable CouponCheck coupon, Money goods) {
    if (coupon == null) {
      return null;
    }
    CouponTerms terms = coupon.terms();
    if (terms != null && !terms.reaches(goods)) {
      return new Quote.Coupon(coupon.code(), CouponOutcome.BELOW_MINIMUM, terms.minimumOrder());
    }
    return new Quote.Coupon(coupon.code(), coupon.outcome(), null);
  }

  /**
   * The rules of cash that do not hold, in the order of the problems. Where the area does not offer cash, the limits
   * are not looked at, because no change of the cart could help.
   *
   * @param total what the courier would collect: the goods after any discount, the delivery fee and the fee for cash
   */
  static List<Quote.Problem> cashRefusals(boolean offeredHere, Money total, int openCashOrders, CashRule rule) {
    if (!offeredHere) {
      return List.of(Quote.Problem.CASH_NOT_OFFERED);
    }
    var refusals = new ArrayList<Quote.Problem>(2);
    if (total.compareTo(rule.mostTotal()) > 0) {
      refusals.add(Quote.Problem.CASH_ABOVE_LIMIT);
    }
    if (openCashOrders >= rule.openOrdersMost()) {
      refusals.add(Quote.Problem.CASH_ORDERS_AT_LIMIT);
    }
    return refusals;
  }

  /** From the units that inventory says can be bought now, which a shopper never sees. */
  static Quote.Stock stockOf(int available, int quantity) {
    if (available < 1) {
      return Quote.Stock.OUT_OF_STOCK;
    }
    return available < quantity ? Quote.Stock.SHORT_OF_STOCK : Quote.Stock.IN_STOCK;
  }
}
