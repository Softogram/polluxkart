package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that the order they cancelled is cancelled, and what becomes of its money (#137). It names the order,
 * its page and the amount that goes back, and nothing else of it: the order's page has the rest.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 * @param refund what goes back: every payment of the order that Razorpay took. Exactly when {@link Paid#ONLINE}
 */
public record OrderCancelledEmail(String number, String page, Paid paid, @Nullable Money refund) {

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
