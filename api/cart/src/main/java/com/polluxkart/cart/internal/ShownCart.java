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
 * @param subtotal the sum of the lines on sale, also of those that are out of stock: it follows the prices, not the
 *     stock
 * @param leftOut how many versions did not fit when a guest cart joined this one, until the next change of the cart
 */
public record ShownCart(List<Line> lines, int units, Money subtotal, int leftOut) {

  public static final ShownCart EMPTY = new ShownCart(List.of(), 0, Money.ZERO, 0);

  /** Which way today's price moved from the one that the shopper chose a line at. */
  public enum PriceChange {
    UP,
    DOWN
  }

  /** Whether a line can be ordered as it is, in words that never say how many units there are. */
  public enum Stock {
    /** At least as many as the line holds can be bought now. */
    IN_STOCK,
    /** At least one can be bought now, but fewer than the line holds. */
    SHORT_OF_STOCK,
    /** Nothing can be bought now. */
    OUT_OF_STOCK,
    /** Inventory did not answer, so nobody can say. */
    NOT_CHECKED;

    /** From the units that inventory says can be bought now, which go no further than here. */
    static Stock of(int available, int quantity) {
      if (available < 1) {
        return OUT_OF_STOCK;
      }
      return available < quantity ? SHORT_OF_STOCK : IN_STOCK;
    }
  }

  /**
   * @param version what catalog says of it now
   * @param amount its price times the quantity. Null when it is not on sale, because nobody can buy it
   * @param mergedQuantity how many both carts held of it together when a guest cart joined this one, until the
   *     shopper changes the line. Null when only one of them held it
   * @param priceSeen the price of one that the shopper last chose it at. Null when the cart does not know it, and
   *     for a line that is not on sale, which has no price to compare
   * @param stock whether it can be ordered as it is. Null when it is not on sale
   */
  public record Line(
      CatalogVersion version,
      int quantity,
      @Nullable Money amount,
      @Nullable Integer mergedQuantity,
      @Nullable Money priceSeen,
      @Nullable Stock stock) {

    /** Up or down from the price seen, or null when there is no other price to tell of. */
    public @Nullable PriceChange priceChange() {
      if (priceSeen == null) {
        return null;
      }
      int compared = version.price().compareTo(priceSeen);
      if (compared == 0) {
        return null;
      }
      return compared > 0 ? PriceChange.UP : PriceChange.DOWN;
    }
  }
}
