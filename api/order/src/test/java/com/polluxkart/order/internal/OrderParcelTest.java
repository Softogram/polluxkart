package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

/** U1 of #453: which parcel is on its way in each status, and so which one an admin may correct. */
class OrderParcelTest {

  @Test
  void theSalesParcelWhileShippedAndTheReplacementsWhileThatIsShipped() {
    assertThat(OrderParcel.onItsWay(OrderStatus.SHIPPED)).isEqualTo(OrderParcel.SALE);
    assertThat(OrderParcel.onItsWay(OrderStatus.REPLACEMENT_SHIPPED)).isEqualTo(OrderParcel.REPLACEMENT);
    var others = EnumSet.complementOf(EnumSet.of(OrderStatus.SHIPPED, OrderStatus.REPLACEMENT_SHIPPED));
    assertThat(others).hasSize(OrderStatus.values().length - 2);
    assertThat(Arrays.stream(OrderStatus.values()).filter(others::contains).map(OrderParcel::onItsWay))
        .as("delivered, come back, or not left yet")
        .containsOnlyNulls();
  }
}
