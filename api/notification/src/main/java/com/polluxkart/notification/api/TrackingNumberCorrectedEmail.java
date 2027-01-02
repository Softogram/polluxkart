package com.polluxkart.notification.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Tells a shopper the right tracking number of their parcel on its way, after an admin corrected a mistyped one
 * (#453): the courier, the right number and where to follow it. It never names the wrong number, which may be another
 * shopper's parcel. It attaches nothing.
 *
 * @param courier the courier's name
 * @param trackingNumber the right number
 * @param trackingLink the courier's page of the parcel, always https. Null for a courier without one: then the email
 *     says to ask the courier with the number
 * @param replacement whether the parcel is the replacement of a returned order (#435), not the order itself
 */
public record TrackingNumberCorrectedEmail(
    EmailedOrder order, String courier, String trackingNumber, @Nullable String trackingLink, boolean replacement) {

  public TrackingNumberCorrectedEmail {
    Objects.requireNonNull(order, "order");
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
    if (trackingLink != null && !trackingLink.startsWith("https://")) {
      throw new IllegalArgumentException("a tracking link begins with https://");
    }
  }
}
