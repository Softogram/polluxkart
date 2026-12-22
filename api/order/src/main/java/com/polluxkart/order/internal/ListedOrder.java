package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order in the shopper's list of their orders (#136): enough to know it again, as it was saved.
 *
 * @param number such as PK2612-00042
 * @param units how many things the lines hold together
 * @param total what the shopper pays, GST included
 * @param lines how many lines the order has, each of one version
 * @param first the first line, in the order of the cart
 */
public record ListedOrder(
    String number, Instant placedAt, OrderStatus status, int units, Money total, int lines, First first) {

  public ListedOrder {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(first, "first");
  }

  /**
   * The first line as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the one that the checkout showed. Null for none
   */
  public record First(String name, String brand, String choices, @Nullable CatalogPicture picture) {}

  /**
   * One page of a shopper's orders.
   *
   * @param total how many orders the shopper has in all, from the same reading as the page
   */
  public record Page(List<ListedOrder> items, long total) {

    public Page {
      items = List.copyOf(items);
    }
  }
}
