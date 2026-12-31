package com.polluxkart.order.internal;

import com.polluxkart.catalog.api.CatalogPicture;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * One order in the list of every order for admins (#147): enough to find it again, and no person. Whoever packs it
 * opens its page, which names them.
 *
 * @param number such as PK2612-00042
 * @param units how many things the lines hold together
 * @param total what the shopper pays, GST included
 * @param lines how many lines the order has, each of one version
 * @param first the first line, in the order of the cart
 */
public record AdminListedOrder(
    String number,
    Instant placedAt,
    OrderStatus status,
    PaymentMethod paymentMethod,
    PaymentStatus paymentStatus,
    int units,
    Money total,
    int lines,
    First first) {

  public AdminListedOrder {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(first, "first");
  }

  /**
   * The first line as it was sold.
   *
   * @param choices such as "Black, 128 GB". Empty for a product with one version
   * @param picture the version's first picture when the order was placed, or none when it had none (#424)
   */
  public record First(String name, String brand, String choices, @Nullable CatalogPicture picture) {}

  /**
   * One page of the orders that match.
   *
   * @param total how many orders match in all, from the same reading as the page
   */
  public record Page(List<AdminListedOrder> items, long total) {

    public Page {
      items = List.copyOf(items);
    }
  }
}
