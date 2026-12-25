package com.polluxkart.order.internal;

import com.polluxkart.invoice.api.IssueInvoice;
import com.polluxkart.shared.IndianState;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What the invoice of a shipped order is asked for (#149): everything as the order stored it when it was placed, and
 * nothing worked out again but the parts of each fee by GST rate. The order kept each fee with its value and taxes, and
 * the invoice prints it as one line for each rate of the goods (#155), so the fee is split again exactly as the quote
 * split it ({@link Charge#partsOf}), and the parts must add up to what was kept, to the paisa.
 */
public final class ShippingInvoice {

  private ShippingInvoice() {}

  /**
   * An order as it was placed.
   *
   * @param placedAt when the shopper placed it
   * @param payment how the shopper pays it
   * @param lines in the order of the cart
   * @param buyerState the state of the delivery address
   * @param delivery the delivery fee with the GST inside it, as the order kept it
   * @param cashFee the fee for cash, nothing for an order paid online
   */
  public record Stored(
      String number,
      Instant placedAt,
      PaymentMethod payment,
      String deliverTo,
      String line1,
      @Nullable String line2,
      String city,
      IndianState buyerState,
      String pincode,
      IndianState shop,
      IndianState placeOfSupply,
      List<Line> lines,
      Money discount,
      Money total,
      Money taxable,
      Money cgst,
      Money sgst,
      Money igst,
      Charge delivery,
      Charge cashFee) {

    public Stored {
      lines = List.copyOf(lines);
    }
  }

  /** A line of goods as it was sold. */
  public record Line(
      String name,
      String brand,
      String choices,
      String hsnCode,
      GstRate rate,
      Money unitPrice,
      int quantity,
      Money amount,
      Money discount,
      Money taxable,
      Money cgst,
      Money sgst,
      Money igst) {}

  /**
   * The invoice of the order.
   *
   * @throws IllegalStateException when a fee kept with the order does not split into its parts by rate as the quote
   *     split it. That is a mistake in the code, and no invoice should carry a guess
   */
  static IssueInvoice of(OrderId order, Stored stored) {
    Objects.requireNonNull(order, "order");
    Supply supply = Supply.of(stored.shop(), stored.placeOfSupply());
    List<PricedLine> priced =
        stored.lines().stream().map(line -> new PricedLine(line.amount(), line.rate())).toList();
    var lines = new ArrayList<IssueInvoice.Line>();
    for (Line line : stored.lines()) {
      lines.add(
          new IssueInvoice.Line(
              IssueInvoice.Kind.GOODS,
              new IssueInvoice.Product(line.name(), line.brand(), line.choices(), line.hsnCode()),
              line.rate().basisPoints(),
              line.unitPrice(),
              line.quantity(),
              line.amount(),
              line.discount(),
              line.taxable(),
              line.cgst(),
              line.sgst(),
              line.igst()));
    }
    lines.addAll(feeLines(IssueInvoice.Kind.DELIVERY_FEE, stored.delivery(), priced, supply, stored.number()));
    lines.addAll(feeLines(IssueInvoice.Kind.CASH_FEE, stored.cashFee(), priced, supply, stored.number()));
    try {
      return new IssueInvoice(
          order,
          stored.number(),
          stored.placedAt(),
          switch (stored.payment()) {
            case ONLINE -> IssueInvoice.Payment.ONLINE;
            case CASH_ON_DELIVERY -> IssueInvoice.Payment.CASH_ON_DELIVERY;
          },
          new IssueInvoice.Buyer(
              stored.deliverTo(),
              stored.line1(),
              stored.line2(),
              stored.city(),
              stored.buyerState(),
              stored.pincode()),
          stored.shop(),
          stored.placeOfSupply(),
          lines,
          stored.discount(),
          stored.total(),
          stored.taxable(),
          stored.cgst(),
          stored.sgst(),
          stored.igst());
    } catch (IllegalArgumentException wrong) {
      throw new IllegalStateException("order " + stored.number() + " does not add up to an invoice", wrong);
    }
  }

  /** A fee as one line for each GST rate of the goods, in the order that the rates first come; none of nothing. */
  private static List<IssueInvoice.Line> feeLines(
      IssueInvoice.Kind kind, Charge kept, List<PricedLine> priced, Supply supply, String number) {
    if (kept.amount().equals(Money.ZERO)) {
      return List.of();
    }
    Map<GstRate, Charge> byRate = new LinkedHashMap<>();
    List<TaxedLine> parts = Charge.partsOf(kept.amount(), priced, supply);
    for (TaxedLine part : parts) {
      byRate.merge(part.rate(), charge(part), ShippingInvoice::plus);
    }
    Charge together = byRate.values().stream().reduce(Charge.NONE, ShippingInvoice::plus);
    if (!together.equals(kept)) {
      throw new IllegalStateException(
          "the " + kind + " of order " + number + " does not split by rate into what the order kept");
    }
    var lines = new ArrayList<IssueInvoice.Line>();
    byRate.forEach(
        (rate, part) -> {
          if (!part.amount().equals(Money.ZERO)) {
            lines.add(
                new IssueInvoice.Line(
                    kind,
                    null,
                    rate.basisPoints(),
                    part.amount(),
                    1,
                    part.amount(),
                    Money.ZERO,
                    part.taxable(),
                    part.cgst(),
                    part.sgst(),
                    part.igst()));
          }
        });
    return lines;
  }

  private static Charge charge(TaxedLine part) {
    return new Charge(part.amount(), part.taxable(), part.cgst(), part.sgst(), part.igst());
  }

  private static Charge plus(Charge one, Charge other) {
    return new Charge(
        one.amount().plus(other.amount()),
        one.taxable().plus(other.taxable()),
        one.cgst().plus(other.cgst()),
        one.sgst().plus(other.sgst()),
        one.igst().plus(other.igst()));
  }
}
