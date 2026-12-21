package com.polluxkart.inventory.api;

import com.polluxkart.shared.IndianState;
import org.jspecify.annotations.Nullable;

/**
 * How long delivery to one pincode takes, and whether the shopper may pay in cash there, or why the shop
 * cannot say. The page of a product and checkout get the same answer, so they can never disagree.
 *
 * @param district where the pincode is, such as "Lucknow". Only an unknown pincode has none
 * @param state where the pincode is. Only an unknown pincode has none
 * @param fewestDays from the order to the door, only when the outcome is {@link DeliveryOutcome#IN_DAYS}
 * @param mostDays never fewer than fewestDays
 * @param cashOnDelivery whether the shopper may pay the courier in cash, because admins switched it on for the
 *     area of this pincode. Only with {@link DeliveryOutcome#IN_DAYS}. Checkout has limits of its own on top
 */
public record DeliveryEstimate(
    DeliveryOutcome outcome,
    @Nullable String district,
    @Nullable IndianState state,
    @Nullable Integer fewestDays,
    @Nullable Integer mostDays,
    boolean cashOnDelivery) {

  public DeliveryEstimate {
    boolean known = outcome != DeliveryOutcome.UNKNOWN_PINCODE;
    if (known ? district == null || state == null : district != null || state != null) {
      throw new IllegalArgumentException("only a known pincode has a district and a state");
    }
    boolean inDays = outcome == DeliveryOutcome.IN_DAYS;
    if (inDays
        ? fewestDays == null || mostDays == null || fewestDays < 1 || fewestDays > mostDays
        : fewestDays != null || mostDays != null) {
      throw new IllegalArgumentException("days come with IN_DAYS, and the fewest first");
    }
    if (cashOnDelivery && !inDays) {
      throw new IllegalArgumentException("cash on delivery only where the shop delivers in days");
    }
  }

  public static DeliveryEstimate unknown() {
    return new DeliveryEstimate(DeliveryOutcome.UNKNOWN_PINCODE, null, null, null, null, false);
  }
}
