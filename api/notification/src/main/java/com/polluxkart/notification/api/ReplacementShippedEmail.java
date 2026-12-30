package com.polluxkart.notification.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper that the replacement of their order left the shop with a courier (#435): where to follow the parcel,
 * and the number of its delivery challan, which they download on the order's page. Nothing is to be paid. It attaches
 * nothing.
 *
 * @param courier the courier's name
 * @param trackingNumber the number that the courier gave the parcel
 * @param trackingLink the courier's page of the parcel, always https. Null for a courier without one: then the email
 *     says to ask the courier with the number
 * @param challanNumber such as DC/26-27/000001
 */
public record ReplacementShippedEmail(
    EmailedOrder order, String courier, String trackingNumber, @Nullable String trackingLink, String challanNumber) {

  public ReplacementShippedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
    Objects.requireNonNull(challanNumber, "challanNumber");
    if (trackingLink != null && !trackingLink.startsWith("https://")) {
      throw new IllegalArgumentException("a tracking link begins with https://");
    }
  }
}
