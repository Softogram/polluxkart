package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;

/**
 * Tells a shopper that a payment of theirs reached the shop when its order could no longer take it, and that its
 * refund has started (#144). One email for each such payment. It names the order, its page, the amount and why, and
 * nothing else of it: the order's page has the rest.
 *
 * @param number such as PK2612-00042
 * @param page the page of the order, such as /account/orders/PK2612-00042, which asks for the sign-in
 * @param amount the whole payment, which goes back
 */
public record LatePaymentEmail(String number, String page, Money amount, Why why) {

  /** Why the payment goes back. */
  public enum Why {
    /** It came after the time to pay ran out, and the order's items were no longer in stock. */
    OUT_OF_STOCK,
    /** It came after the time to pay ran out, and the cancel gave the order's coupon back. */
    COUPON_GIVEN_BACK,
    /** It came after the order was cancelled. */
    CANCELLED_FIRST,
    /** Another payment paid the order already. */
    PAID_ALREADY
  }

  public LatePaymentEmail {
    Objects.requireNonNull(number, "number");
    Objects.requireNonNull(page, "page");
    Objects.requireNonNull(amount, "amount");
    Objects.requireNonNull(why, "why");
  }
}
