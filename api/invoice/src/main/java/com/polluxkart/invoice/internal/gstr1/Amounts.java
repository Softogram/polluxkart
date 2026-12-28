package com.polluxkart.invoice.internal.gstr1;

/**
 * Sums of stored amounts in paise. Unlike {@code Money} they can be below zero, because a credit note takes away.
 *
 * @param value GST included
 * @param taxable without GST
 */
public record Amounts(long value, long taxable, long igst, long cgst, long sgst) {

  static final Amounts NOTHING = new Amounts(0, 0, 0, 0, 0);

  Amounts plus(Amounts other) {
    return new Amounts(
        Math.addExact(value, other.value),
        Math.addExact(taxable, other.taxable),
        Math.addExact(igst, other.igst),
        Math.addExact(cgst, other.cgst),
        Math.addExact(sgst, other.sgst));
  }

  Amounts negated() {
    return new Amounts(
        Math.negateExact(value),
        Math.negateExact(taxable),
        Math.negateExact(igst),
        Math.negateExact(cgst),
        Math.negateExact(sgst));
  }
}
