package com.polluxkart.cart.api;

import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.Objects;

/**
 * A line that another service asks the cart to hold, such as a line of a past order that its shopper buys again
 * (#356).
 *
 * @param quantity 1 to 10, how many the cart is to hold of it at least
 * @param priceSeen the price of one that the shopper saw it at, such as what they paid in the order. The cart only
 *     remembers it, to say when today's price differs; it is never charged
 */
public record WantedLine(SkuId sku, int quantity, Money priceSeen) {

  public WantedLine {
    Objects.requireNonNull(sku, "sku");
    Objects.requireNonNull(priceSeen, "priceSeen");
  }
}
