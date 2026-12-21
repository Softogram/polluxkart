package com.polluxkart.cart.internal;

import com.polluxkart.catalog.api.CatalogVersion;
import com.polluxkart.shared.Money;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A cart as the shopper sees it: today's prices, and every sum worked out here, so no page does arithmetic on
 * money.
 *
 * @param lines the newest first
 * @param units how many things the lines on sale hold together
 * @param subtotal the sum of the lines on sale
 * @param leftOut how many versions did not fit when a guest cart joined this one, until the next change of the cart
 */
public record ShownCart(List<Line> lines, int units, Money subtotal, int leftOut) {

  public static final ShownCart EMPTY = new ShownCart(List.of(), 0, Money.ZERO, 0);

  /**
   * @param version what catalog says of it now
   * @param amount its price times the quantity. Null when it is not on sale, because nobody can buy it
   * @param mergedQuantity how many both carts held of it together when a guest cart joined this one, until the
   *     shopper changes the line. Null when only one of them held it
   */
  public record Line(
      CatalogVersion version, int quantity, @Nullable Money amount, @Nullable Integer mergedQuantity) {}
}
