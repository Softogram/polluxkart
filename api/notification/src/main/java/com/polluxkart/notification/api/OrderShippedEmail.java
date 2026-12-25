package com.polluxkart.notification.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that their order left the shop with a courier (#149): where to follow the parcel, the number of its
 * GST invoice, which they download on the order's page, and what the order holds. It attaches nothing.
 *
 * @param courier the courier's name
 * @param trackingNumber the number that the courier gave the parcel
 * @param trackingLink the courier's page of the parcel, always https. Null for a courier without one: then the email
 *     says to ask the courier with the number
 * @param invoiceNumber such as PK/26-27/000123
 * @param inCash whether the courier collects the total at the door
 */
public record OrderShippedEmail(
    EmailedOrder order,
    String courier,
    String trackingNumber,
    @Nullable String trackingLink,
    String invoiceNumber,
    boolean inCash) {

  public OrderShippedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
    Objects.requireNonNull(invoiceNumber, "invoiceNumber");
    if (trackingLink != null && !trackingLink.startsWith("https://")) {
      throw new IllegalArgumentException("a tracking link begins with https://");
    }
  }
}
