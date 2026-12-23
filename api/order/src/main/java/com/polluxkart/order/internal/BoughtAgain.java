package com.polluxkart.order.internal;

import com.polluxkart.cart.api.PutLine;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.SkuId;
import java.util.List;

/**
 * What "Buy again" did with each line of a past order (#356): which went into the shopper's cart, and why the others
 * did not. It holds no price, because the cart shows today's.
 *
 * @param lines every line of the order, in the order of the order
 */
public record BoughtAgain(List<Line> lines) {

  public BoughtAgain {
    lines = List.copyOf(lines);
  }

  /**
   * One line of the order, named as it was sold, because its product may have changed or gone since.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param quantity as many as the order held
   * @param fewerInStock whether the cart now holds more of it than can be bought just now
   */
  public record Line(
      String name, String brand, String choices, int quantity, PutLine.Outcome outcome, boolean fewerInStock) {}

  /**
   * A line as the order sold it, which the cart is asked to hold again.
   *
   * @param unitPrice what one cost, GST included: the price that the shopper saw it at
   */
  public record Sold(SkuId sku, int quantity, Money unitPrice, String name, String brand, String choices) {}

  /** How many lines of the order the cart holds now. */
  public int inCart() {
    return (int) lines.stream().filter(line -> line.outcome().inCart()).count();
  }

  /** How many lines of the order could not go into the cart. */
  public int leftOut() {
    return lines.size() - inCart();
  }
}
