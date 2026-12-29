package com.polluxkart.invoice.internal.gstr1;

import java.time.Instant;

/**
 * An issued delivery challan with what GSTR-1 wants of it (#434): only its number, for table 13. It sends goods again
 * for a replacement, which is no sale, so it stands in no table of sales. It names no person and no product.
 *
 * @param gstin the one under which the shop sent the goods
 * @param running its place in the numbers of its financial year
 * @param value the taxable value of the goods in paise. Nobody pays it, and no GST is charged on it
 */
public record Challan(String gstin, String number, long running, Instant issuedAt, long value) implements Numbered {

  @Override
  public Nature nature() {
    return Nature.DELIVERY_CHALLANS;
  }
}
