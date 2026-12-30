package com.polluxkart.notification.api;

import java.time.Instant;
import java.util.Objects;

/**
 * Tells a shopper that the replacement of their order reached them (#435).
 *
 * @param deliveredAt when an admin marked it delivered, which the email writes as people in India read it
 */
public record ReplacedEmail(EmailedOrder order, Instant deliveredAt) {

  public ReplacedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(deliveredAt, "deliveredAt");
  }
}
