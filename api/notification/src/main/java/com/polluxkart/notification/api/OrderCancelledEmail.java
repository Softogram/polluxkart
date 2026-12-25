package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that their order is cancelled, by them (#137) or by the shop (#153), and what becomes of its money.
 * It names the order, its page, why the shop cancelled it and the amount that goes back, and nothing else of it: the
 * order's page has the rest.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 * @param refund what goes back: every payment of the order that Razorpay took. Exactly when {@link Paid#ONLINE}
 * @param why what the shopper is told of why the shop cancelled it. Null when the shopper cancelled it themselves
 */
public record OrderCancelledEmail(String number, String page, Paid paid, @Nullable Money refund, @Nullable Why why) {

  /** The shopper's own cancel. */
  public OrderCancelledEmail(String number, String page, Paid paid, @Nullable Money refund) {
    this(number, page, paid, refund, null);
  }

  /** Why the shop cancelled it, in the words that a shopper is told. Never the admin's own note. */
  public enum Why {
    /** The item is out of stock, or the one that the shop has is damaged. */
    OUT_OF_STOCK,
    /** The shopper asked the shop to cancel it. */
    YOU_ASKED,
    /** No courier can deliver to its address. */
    ADDRESS_NOT_REACHABLE,
    /** The shop could not confirm the order. */
    COULD_NOT_CONFIRM,
    /** No reason that the shop says. */
    OTHER
  }

  /** How the order was paid when it was cancelled. */
  public enum Paid {
    /** Online, and Razorpay took the money: its refund has started. */
    ONLINE,
    /** Online, and no money was taken yet. */
    NOT_YET,
    /** In cash on delivery, which nobody paid yet. */
    IN_CASH
  }

  public OrderCancelledEmail {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(page, "page");
    Objects.requireNonNull(paid, "paid");
    if ((paid == Paid.ONLINE) != (refund != null)) {
      throw new IllegalArgumentException("an amount goes back exactly for an order paid online");
    }
  }
}
