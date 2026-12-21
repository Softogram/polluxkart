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
 */
public record ShownCart(List<Line> lines, int units, Money subtotal) {

  public static final ShownCart EMPTY = new ShownCart(List.of(), 0, Money.ZERO);

  /**
   * @param version what catalog says of it now
   * @param amount its price times the quantity. Null when it is not on sale, because nobody can buy it
   */
  public record Line(CatalogVersion version, int quantity, @Nullable Money amount) {}
}
