package com.polluxkart.catalog.internal;

import com.polluxkart.shared.Money;

/**
 * @param amount what a shopper pays, with all taxes
 * @param mrp the highest price that the law allows, which stands beside it
 */
public record Price(Money amount, Money mrp) {

  /** Rounded down, so that we never promise more than it is. */
  public int discountPercent() {
    return Math.toIntExact(mrp.minus(amount).paise() * 100 / mrp.paise());
  }
}
