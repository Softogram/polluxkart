package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that the courier could not deliver their order and brought it back to the shop (#152), what becomes
 * of their money, and that they may order again.
 *
 * @param inCash whether it was to be paid in cash on delivery, so there is nothing to pay and nothing goes back
 * @param refund what goes back to the account or card that paid it, the whole amount that the shop kept. Null for an
 *     order in cash, and for one of which nothing was taken
 */
public record OrderSentBackEmail(EmailedOrder order, boolean inCash, @Nullable Money refund) {

  public OrderSentBackEmail {
    Objects.requireNonNull(order, "order");
    if (inCash && refund != null) {
      throw new IllegalArgumentException("an order in cash has nothing to refund");
    }
    if (refund != null && refund.paise() <= 0) {
      throw new IllegalArgumentException("a refund gives back something, not " + refund.paise() + " paise");
    }
  }
}
