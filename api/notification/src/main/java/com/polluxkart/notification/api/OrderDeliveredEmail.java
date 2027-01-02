package com.polluxkart.notification.api;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Tells a shopper that their order reached them (#150), and what it held. It invites no review and offers no return
 * yet: those come with their own tickets (#160, #151).
 *
 * @param deliveredOn the day of India on which the courier delivered it, as an admin gave it (#455)
 */
public record OrderDeliveredEmail(EmailedOrder order, LocalDate deliveredOn) {

  public OrderDeliveredEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(deliveredOn, "deliveredOn");
  }
}
