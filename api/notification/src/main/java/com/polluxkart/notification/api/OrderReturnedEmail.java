package com.polluxkart.notification.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that the shop has their returned order back and accepted its return (#401), and what becomes of
 * their money.
 *
 * @param inCash whether it was paid in cash on delivery, so the shop pays the cash back to a UPI ID or bank account of
 *     theirs (#402) instead of refunding a payment
 * @param refund what goes back: for an order in cash, the cash that the courier collected, which is always something;
 *     for one paid online, what goes back to the account or card that paid it, the whole amount that the shop kept, or
 *     null when nothing was kept
 */
public record OrderReturnedEmail(EmailedOrder order, boolean inCash, @Nullable Money refund) {

  public OrderReturnedEmail {
    Objects.requireNonNull(order, "order");
    if (inCash && refund == null) {
      throw new IllegalArgumentException("an order in cash names the cash that goes back");
    }
    if (refund != null && refund.paise() <= 0) {
      throw new IllegalArgumentException("a refund gives back something, not " + refund.paise() + " paise");
    }
  }
}
