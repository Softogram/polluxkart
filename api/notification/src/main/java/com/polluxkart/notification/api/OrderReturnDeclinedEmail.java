package com.polluxkart.notification.api;

import java.util.Objects;

/**
 * Tells a shopper that the shop could not accept the return of their order (#151), and why, in the admin's own words.
 *
 * @param reason what the admin wrote for the shopper: the note of the move that declined the return
 */
public record OrderReturnDeclinedEmail(EmailedOrder order, String reason) {

  public OrderReturnDeclinedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(reason, "reason");
    if (reason.isBlank()) {
      throw new IllegalArgumentException("a declined return says why");
    }
  }
}
