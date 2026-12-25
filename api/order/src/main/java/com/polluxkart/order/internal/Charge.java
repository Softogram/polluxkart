package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A fee on top of the goods, such as the delivery fee, with the GST inside it. Like a price, a fee includes GST,
 * so the shopper pays exactly the amount shown.
 *
 * @param amount what the shopper pays for it, GST included
 * @param taxable its value without GST
 */
public record Charge(Money amount, Money taxable, Money cgst, Money sgst, Money igst) {

  /** No fee at all. */
  public static final Charge NONE = new Charge(Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO, Money.ZERO);

  public Charge {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(taxable, "taxable");
    Objects.requireNonNull(cgst, "cgst");
    Objects.requireNonNull(sgst, "sgst");
    Objects.requireNonNull(igst, "igst");
    long parts = taxable.plus(cgst).plus(sgst).plus(igst).paise();
    if (parts != amount.paise()) {
      throw new IllegalArgumentException(
          "taxable value and tax make " + parts + " paise, but the fee is " + amount.paise());
    }
  }

  /**
   * A fee taxed like the goods that it comes with: split across the lines in proportion to their amounts, and each
   * share taxed at the rate of its line. That is the recommendation on #130, question 4, until a chartered
   * accountant answers (delegated choice, 2026-12-21, docs/platform/decisions.md, "The GST engine").
   *
   * @param lines the lines whose goods the fee comes with
   * @throws IllegalArgumentException for a fee above zero without a line to carry it
   */
  public static Charge of(Money fee, List<PricedLine> lines, Supply supply) {
    Money taxable = Money.ZERO;
    Money cgst = Money.ZERO;
    Money sgst = Money.ZERO;
    Money igst = Money.ZERO;
    for (TaxedLine share : partsOf(fee, lines, supply)) {
      taxable = taxable.plus(share.taxable());
      cgst = cgst.plus(share.cgst());
      sgst = sgst.plus(share.sgst());
      igst = igst.plus(share.igst());
    }
    return new Charge(fee, taxable, cgst, sgst, igst);
  }

  /**
   * The parts of a fee that {@link #of} adds up: one for each line, in the order of the lines, each its share of the
   * fee taxed at the line's rate. The invoice prints a fee as one line for each rate (#149), and these are its parts.
   *
   * @throws IllegalArgumentException for a fee above zero without a line to carry it
   */
  public static List<TaxedLine> partsOf(Money fee, List<PricedLine> lines, Supply supply) {
    Objects.requireNonNull(fee, "fee");
    Objects.requireNonNull(supply, "supply");
    List<Money> shares = TaxEngine.split(fee, lines.stream().map(PricedLine::amount).toList());
    var parts = new ArrayList<TaxedLine>(lines.size());
    for (int i = 0; i < lines.size(); i++) {
      parts.add(TaxEngine.line(shares.get(i), lines.get(i).rate(), supply));
    }
    return List.copyOf(parts);
  }

  public Money tax() {
    return cgst.plus(sgst).plus(igst);
  }
}
