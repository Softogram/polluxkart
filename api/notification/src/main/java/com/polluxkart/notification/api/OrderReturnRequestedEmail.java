package com.polluxkart.notification.api;

import java.util.Objects;

/**
 * Tells a shopper that the shop recorded their request to return a delivered order (#151), why, and that the shop
 * arranges the way back at its own cost.
 *
 * @param why the reason that the shopper gave, in the words that the email uses
 */
public record OrderReturnRequestedEmail(EmailedOrder order, Why why) {

  public OrderReturnRequestedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(why, "why");
  }

  /** Why the shopper asked: the owner's three reasons for a return (#169). */
  public enum Why {
    /** It arrived damaged. */
    DAMAGED,
    /** It does not work as it should. */
    FAULTY,
    /** It is not what the shopper ordered. */
    WRONG_ITEM
  }
}
