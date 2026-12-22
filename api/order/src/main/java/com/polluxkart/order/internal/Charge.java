package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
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
    Objects.requireNonNull(fee, "fee");
    Objects.requireNonNull(supply, "supply");
    List<Money> shares = TaxEngine.split(fee, lines.stream().map(PricedLine::amount).toList());
    Money taxable = Money.ZERO;
    Money cgst = Money.ZERO;
    Money sgst = Money.ZERO;
    Money igst = Money.ZERO;
    for (int i = 0; i < lines.size(); i++) {
      TaxedLine share = TaxEngine.line(shares.get(i), lines.get(i).rate(), supply);
      taxable = taxable.plus(share.taxable());
      cgst = cgst.plus(share.cgst());
      sgst = sgst.plus(share.sgst());
      igst = igst.plus(share.igst());
    }
    return new Charge(fee, taxable, cgst, sgst, igst);
  }

  public Money tax() {
    return cgst.plus(sgst).plus(igst);
  }
}
