package com.polluxkart.order.internal;

import com.polluxkart.shared.IndianState;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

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
   * Union territories without a legislature of their own (section 2(114) of the CGST Act). A sale inside
   * one of them charges UTGST in place of SGST, which the engine does not build: the shop is registered in
   * Uttar Pradesh (owner decision, 2026-09-17).
   */
  private static final Set<IndianState> UNION_TERRITORIES_WITH_UTGST =
      EnumSet.of(
          IndianState.ANDAMAN_AND_NICOBAR_ISLANDS,
          IndianState.LAKSHADWEEP,
          IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU,
          IndianState.LADAKH,
          IndianState.CHANDIGARH);

  /**
   * The supply from a shop in {@code shop} to an address in {@code placeOfSupply}.
   *
   * @throws IllegalArgumentException when the shop is in a union territory that charges UTGST, so that no
   *     invoice ever prints SGST where UTGST is due
   */
  public static Supply of(IndianState shop, IndianState placeOfSupply) {
    Objects.requireNonNull(shop, "the shop's state");
    Objects.requireNonNull(placeOfSupply, "the place of supply");
    if (UNION_TERRITORIES_WITH_UTGST.contains(shop)) {
      throw new IllegalArgumentException(
          "a shop in "
              + shop
              + " charges UTGST in place of SGST, which is not built: the shop's state is wrong, or UTGST"
              + " needs building");
    }
    return shop == placeOfSupply ? WITHIN_STATE : BETWEEN_STATES;
  }
}
