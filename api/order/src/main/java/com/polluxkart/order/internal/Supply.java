package com.polluxkart.order.internal;

import com.polluxkart.shared.IndianState;
import java.util.Objects;

/**
 * Which GST a sale carries, from the shop's state and the place of supply, the state of the delivery
 * address.
 *
 * <p>Inside the shop's own state, GST is split into CGST (the central half) and SGST (the state half).
 * To any other state, also a union territory, it is one IGST (integrated).
 */
public enum Supply {
  WITHIN_STATE,
  BETWEEN_STATES;

  /**
   * The supply from a shop in {@code shop} to an address in {@code placeOfSupply}.
   *
   * @throws IllegalArgumentException when the shop is in a union territory that charges UTGST, so that no
   *     invoice ever prints SGST where UTGST is due
   */
  public static Supply of(IndianState shop, IndianState placeOfSupply) {
    Objects.requireNonNull(shop, "the shop's state");
    Objects.requireNonNull(placeOfSupply, "the place of supply");
    if (shop.chargesUtgst()) {
      throw new IllegalArgumentException(
          "a shop in "
              + shop
              + " charges UTGST in place of SGST, which is not built: the shop's state is wrong, or UTGST"
              + " needs building");
    }
    return shop == placeOfSupply ? WITHIN_STATE : BETWEEN_STATES;
  }
}
