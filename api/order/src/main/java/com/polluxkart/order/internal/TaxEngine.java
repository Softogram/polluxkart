package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * The GST tax engine: numbers in, numbers out, with no database, no clock and no framework.
 *
 * <p>Prices include GST, so the tax is worked out from inside a price and never added on top. Every amount
 * is a whole number of paise, every step is whole-number arithmetic, and a number too large for it is
 * refused ({@link ArithmeticException}) rather than wrapped round to a wrong one.
 *
 * <p>The rules, until the owner and a chartered accountant confirm them (delegated choice, 2026-12-21,
 * docs/platform/decisions.md, "The GST engine"):
 *
 * <ol>
 *   <li>Taxable value = line amount x 10000 / (10000 + rate in basis points), rounded to the nearest paisa,
 *       and exactly half a paisa goes up.
 *   <li>Tax = line amount - taxable value, so the two always add up to what the shopper pays.
 *   <li>Inside the shop's state the tax splits into CGST and SGST, and an odd paisa goes to CGST. To
 *       another state it is all IGST.
 *   <li>A discount is split across the lines in proportion to their amounts before tax, and is never more
 *       than the lines.
 * </ol>
 *
 * <p>Design: docs/design/low-level/issue-130-gst-tax-engine.md.
 */
public final class TaxEngine {

  private static final long BASIS = 10_000L;

  private TaxEngine() {}

  /** The GST inside one line that has no discount. */
  public static TaxedLine line(Money amount, GstRate rate, Supply supply) {
    return line(amount, Money.ZERO, rate, supply);
  }

  /**
   * The GST inside one line, on what the shopper pays for it: its amount less its share of a discount.
   *
   * @throws IllegalArgumentException when the discount is more than the line
   */
  public static TaxedLine line(Money amount, Money discount, GstRate rate, Supply supply) {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(discount, "discount");
    Objects.requireNonNull(rate, "rate");
    Objects.requireNonNull(supply, "supply");
    if (discount.compareTo(amount) > 0) {
      throw new IllegalArgumentException(
          "a discount of " + discount.paise() + " paise is more than the line, " + amount.paise());
    }
    long net = amount.paise() - discount.paise();
    long divisor = BASIS + rate.basisPoints();
    // net x 10000 / divisor, plus one half, rounded down: the nearest paisa, and a half goes up.
    long taxable = Math.addExact(Math.multiplyExact(net, 2 * BASIS), divisor) / (2 * divisor);
    long tax = net - taxable;
    return switch (supply) {
      case BETWEEN_STATES ->
          new TaxedLine(
              amount, discount, rate, new Money(taxable), Money.ZERO, Money.ZERO, new Money(tax));
      case WITHIN_STATE -> {
        long sgst = tax / 2;
        yield new TaxedLine(
            amount,
            discount,
            rate,
            new Money(taxable),
            new Money(tax - sgst),
            new Money(sgst),
            Money.ZERO);
      }
    };
  }

  /**
   * The GST of a whole order: the discount is split across every line first, and each line is then taxed
   * on what is left of it.
   */
  public static TaxedOrder order(List<PricedLine> lines, Money discount, Supply supply) {
    Objects.requireNonNull(supply, "supply");
    List<Money> shares =
        discountShares(discount, lines.stream().map(PricedLine::amount).toList());
    List<TaxedLine> taxed = new ArrayList<>(lines.size());
    for (int i = 0; i < lines.size(); i++) {
      PricedLine line = lines.get(i);
      taxed.add(line(line.amount(), shares.get(i), line.rate(), supply));
    }
    return new TaxedOrder(supply, taxed);
  }

  /**
   * Each line's share of a discount: {@link #split} of the discount across the lines' amounts. A discount
   * larger than all the lines together is cut to their sum, so no line ever falls below zero.
   */
  public static List<Money> discountShares(Money discount, List<Money> lineAmounts) {
    Objects.requireNonNull(discount, "discount");
    Money lines = lineAmounts.stream().reduce(Money.ZERO, Money::plus);
    return split(discount.compareTo(lines) > 0 ? lines : discount, lineAmounts);
  }

  /**
   * Splits an amount across lines in proportion to their weights, to the paisa, by the largest remainder.
   *
   * <p>Each line first gets {@code amount x weight / sum of weights}, rounded down. The paise that are left,
   * always fewer than the lines, go one each to the lines that lost the most in that rounding, and between
   * two that lost the same, to the one that comes first. So the shares always add up to the amount, and
   * the same lines always get the same shares.
   *
   * @throws IllegalArgumentException when there is an amount to split but no weight to split it by
   */
  public static List<Money> split(Money amount, List<Money> weights) {
    Objects.requireNonNull(amount, "amount");
    List<Money> by = List.copyOf(weights);
    long whole = by.stream().reduce(Money.ZERO, Money::plus).paise();
    if (whole == 0) {
      if (amount.paise() != 0) {
        throw new IllegalArgumentException(
            amount.paise() + " paise cannot be split across lines that weigh nothing");
      }
      return by.stream().map(line -> Money.ZERO).toList();
    }
    long[] shares = new long[by.size()];
    long[] remainders = new long[by.size()];
    long given = 0;
    for (int i = 0; i < by.size(); i++) {
      long product = Math.multiplyExact(amount.paise(), by.get(i).paise());
      shares[i] = product / whole;
      remainders[i] = product % whole;
      given += shares[i];
    }
    long left = amount.paise() - given;
    IntStream.range(0, by.size())
        .boxed()
        .sorted(
            Comparator.comparingLong((Integer i) -> remainders[i])
                .reversed()
                .thenComparingInt(i -> i))
        .limit(left)
        .forEach(i -> shares[i]++);
    return IntStream.range(0, by.size()).mapToObj(i -> new Money(shares[i])).toList();
  }
}
