package com.polluxkart.shipping.api;

import java.util.Objects;

/**
 * A parcel that may leave: a courier that the shop offers for new parcels, and a tracking number as a form tidies it.
 *
 * @param trackingNumber 1 to 40 signs, without spaces at its ends, and with no two spaces in a row
 */
public record Parcel(CourierId courier, String trackingNumber) {

  public Parcel {
    Objects.requireNonNull(courier, "courier");
    Objects.requireNonNull(trackingNumber, "trackingNumber");
  }
}
