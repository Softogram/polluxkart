package com.polluxkart.identity.api;

import com.polluxkart.shared.IndianState;
import org.jspecify.annotations.Nullable;

/**
 * Where a parcel goes, as it was at that moment. An order keeps a copy of its own, because the shopper may
 * change or delete theirs at any time.
 *
 * @param name of whoever takes the parcel, who may be somebody else than the shopper
 * @param phone ten digits, without +91
 * @param line1 flat, house number and building
 * @param line2 street and area
 */
public record DeliveryAddress(
    String name,
    String phone,
    String line1,
    @Nullable String line2,
    @Nullable String landmark,
    String city,
    IndianState state,
    String pincode) {

  /** Nobody's home belongs into a log. */
  @Override
  public String toString() {
    return "[address]";
  }
}
