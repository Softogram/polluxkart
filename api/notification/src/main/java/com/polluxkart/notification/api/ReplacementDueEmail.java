package com.polluxkart.notification.api;

import java.util.Objects;

/**
 * Tells a shopper that the shop has their returned order back, accepted its return, and sends them the same item again
 * at no charge, as they chose (#403). Nothing is refunded, and the next email comes when the replacement is on its
 * way (#435).
 */
public record ReplacementDueEmail(EmailedOrder order) {

  public ReplacementDueEmail {
    Objects.requireNonNull(order, "order");
  }
}
