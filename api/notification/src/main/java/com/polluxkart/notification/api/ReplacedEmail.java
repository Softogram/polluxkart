package com.polluxkart.notification.api;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Tells a shopper that the replacement of their order reached them (#435).
 *
 * @param deliveredOn the day of India on which the courier delivered it, as an admin gave it (#455)
 */
public record ReplacedEmail(EmailedOrder order, LocalDate deliveredOn) {

  public ReplacedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(deliveredOn, "deliveredOn");
  }
}
