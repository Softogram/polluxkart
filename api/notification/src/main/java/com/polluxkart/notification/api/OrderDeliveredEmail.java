package com.polluxkart.notification.api;

import java.time.Instant;
import java.util.Objects;

/**
 * Tells a shopper that their order reached them (#150), and what it held. It invites no review and offers no return
 * yet: those come with their own tickets (#160, #151).
 *
 * @param deliveredAt when an admin marked it delivered, written in India's time
 */
public record OrderDeliveredEmail(EmailedOrder order, Instant deliveredAt) {

  public OrderDeliveredEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(deliveredAt, "deliveredAt");
  }
}
