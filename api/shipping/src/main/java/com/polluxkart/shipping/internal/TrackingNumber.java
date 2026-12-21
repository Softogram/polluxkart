package com.polluxkart.shipping.internal;

import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.Tidy;
import org.jspecify.annotations.Nullable;

/**
 * The number that a courier gives a parcel, also called the AWB (air waybill). Any sign may be in it, because
 * a tracking link encodes it.
 */
public record TrackingNumber(String value) {

  static final int LONGEST = 40;

  public TrackingNumber {
    if (value == null
        || !value.equals(Tidy.text(value))
        || value.codePointCount(0, value.length()) > LONGEST) {
      throw new ServiceException(
          ShippingErrorCode.TRACKING_NUMBER_INVALID, "a tracking number is 1 to 40 tidy signs");
    }
  }

  /** As a form does: spaces at the ends and invisible signs go, and several spaces become one. */
  public static TrackingNumber of(@Nullable String typed) {
    String tidy = Tidy.text(typed);
    return new TrackingNumber(tidy == null ? "" : tidy);
  }
}
