package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * One line of an order with its GST, as an order line will store it and the invoice will print it.
 *
 * <p>Every amount is in paise and includes GST. What the shopper pays for the line is {@link #net()}: the
 * amount less the line's share of a discount. That net is the taxable value plus the tax, to the paisa,
 * and the tax is either CGST and SGST or IGST, never both. The same two rules stand on the planned table
 * {@code order_items} as checks, so a line that breaks them can neither be made here nor saved there.
 *
 * @param amount the unit price times the quantity, GST included, before any discount
 * @param discount this line's share of an order's discount
 * @param rate the GST rate of the line
 * @param taxable the value of the goods without GST
 * @param cgst the central half of a sale inside the shop's state
 * @param sgst the state half of a sale inside the shop's state
 * @param igst the GST of a sale to another state
 */
public record TaxedLine(
    Money amount,
    Money discount,
    GstRate rate,
    Money taxable,
    Money cgst,
    Money sgst,
    Money igst) {

  public TaxedLine {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(discount, "discount");
    Objects.requireNonNull(rate, "rate");
    Objects.requireNonNull(taxable, "taxable");
    Objects.requireNonNull(cgst, "cgst");
    Objects.requireNonNull(sgst, "sgst");
    Objects.requireNonNull(igst, "igst");
    if (discount.compareTo(amount) > 0) {
      throw new IllegalArgumentException(
          "a discount of " + discount.paise() + " paise is more than the line, " + amount.paise());
    }
    long parts = taxable.plus(cgst).plus(sgst).plus(igst).paise();
    long net = amount.paise() - discount.paise();
    if (parts != net) {
      throw new IllegalArgumentException(
          "taxable value and tax make " + parts + " paise, but the shopper pays " + net);
    }
    if (!igst.equals(Money.ZERO) && !(cgst.equals(Money.ZERO) && sgst.equals(Money.ZERO))) {
      throw new IllegalArgumentException("a line carries IGST, or CGST and SGST, never both");
    }
  }

  /** What the shopper pays for the line: the amount less its discount, GST included. */
  public Money net() {
    return amount.minus(discount);
  }

  /** All the GST of the line. */
  public Money tax() {
    return cgst.plus(sgst).plus(igst);
  }
}
