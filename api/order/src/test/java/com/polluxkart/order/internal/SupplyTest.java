package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.IndianState;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Which GST a sale carries, from the shop's state and the state of the delivery address. */
class SupplyTest {

  /** Union territories without a legislature of their own, section 2(114) of the CGST Act. */
  private static final Set<IndianState> WITH_UTGST =
      EnumSet.of(
          IndianState.ANDAMAN_AND_NICOBAR_ISLANDS,
          IndianState.LAKSHADWEEP,
          IndianState.DADRA_AND_NAGAR_HAVELI_AND_DAMAN_AND_DIU,
          IndianState.LADAKH,
          IndianState.CHANDIGARH);

  @Test
  void aShopInUttarPradeshSplitsGstOnlyInsideUttarPradesh() {
    for (IndianState address : IndianState.values()) {
      assertThat(Supply.of(IndianState.UTTAR_PRADESH, address))
          .as("a sale from Uttar Pradesh to %s", address)
          .isEqualTo(
              address == IndianState.UTTAR_PRADESH
                  ? Supply.WITHIN_STATE
                  : Supply.BETWEEN_STATES);
    }
  }

  @Test
  void aSaleToAUnionTerritoryIsBetweenStates() {
    assertThat(Supply.of(IndianState.UTTAR_PRADESH, IndianState.CHANDIGARH))
        .isEqualTo(Supply.BETWEEN_STATES);
    assertThat(Supply.of(IndianState.UTTAR_PRADESH, IndianState.DELHI))
        .isEqualTo(Supply.BETWEEN_STATES);
  }

  @ParameterizedTest
  @EnumSource(IndianState.class)
  void refusesAShopOnlyWhereUtgstReplacesSgst(IndianState shop) {
    if (WITH_UTGST.contains(shop)) {
      assertThatThrownBy(() -> Supply.of(shop, IndianState.UTTAR_PRADESH))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining(shop.name())
          .hasMessageContaining("UTGST");
      assertThatThrownBy(() -> Supply.of(shop, shop)).isInstanceOf(IllegalArgumentException.class);
    } else {
      // Delhi, Puducherry and Jammu and Kashmir have legislatures, and charge SGST like a state.
      assertThat(Supply.of(shop, shop)).isEqualTo(Supply.WITHIN_STATE);
      assertThat(Supply.of(shop, shop == IndianState.GOA ? IndianState.KERALA : IndianState.GOA))
          .isEqualTo(Supply.BETWEEN_STATES);
    }
  }

  @Test
  void refusesToGuessAState() {
    assertThatThrownBy(() -> Supply.of(null, IndianState.UTTAR_PRADESH))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> Supply.of(IndianState.UTTAR_PRADESH, null))
        .isInstanceOf(NullPointerException.class);
  }
}
