package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * The lines of one order with their GST, and the order's sums, which are only ever sums of the lines.
 *
 * <p>So an order's tax can never differ from the tax on its lines, and the invoice, which prints the lines,
 * always adds up to the order.
 */
public record TaxedOrder(Supply supply, List<TaxedLine> lines) {

  public TaxedOrder {
    Objects.requireNonNull(supply, "supply");
    lines = List.copyOf(lines);
    for (TaxedLine line : lines) {
      boolean fits =
          switch (supply) {
            case WITHIN_STATE -> line.igst().equals(Money.ZERO);
            case BETWEEN_STATES -> line.cgst().equals(Money.ZERO) && line.sgst().equals(Money.ZERO);
          };
      if (!fits) {
        throw new IllegalArgumentException("a line of a sale " + supply + " carries the wrong GST");
      }
    }
  }

  /** The lines' amounts before the discount, GST included. */
  public Money amount() {
    return sum(TaxedLine::amount);
  }

  /** The discount that the lines share. */
  public Money discount() {
    return sum(TaxedLine::discount);
  }

  /** What the shopper pays for the goods: the amount less the discount, GST included. */
  public Money net() {
    return sum(TaxedLine::net);
  }

  public Money taxable() {
    return sum(TaxedLine::taxable);
  }

  public Money cgst() {
    return sum(TaxedLine::cgst);
  }

  public Money sgst() {
    return sum(TaxedLine::sgst);
  }

  public Money igst() {
    return sum(TaxedLine::igst);
  }

  /** All the GST of the order. */
  public Money tax() {
    return sum(TaxedLine::tax);
  }

  private Money sum(Function<TaxedLine, Money> part) {
    return lines.stream().map(part).reduce(Money.ZERO, Money::plus);
  }
}
