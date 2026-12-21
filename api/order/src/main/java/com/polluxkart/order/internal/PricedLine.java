package com.polluxkart.order.internal;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * One line of an order before tax: the unit price times the quantity, GST included, and its GST rate.
 *
 * <p>The tax is worked out on the whole line, never on one unit and then multiplied, because a rounding
 * would then be multiplied too.
 */
public record PricedLine(Money amount, GstRate rate) {

  public PricedLine {
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(rate, "rate");
  }
}
