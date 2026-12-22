package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Money;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The fingerprint that tells a repeat of an attempt from another request with the same key. */
class PlaceOrderTest {

  private static final UUID HOME = UUID.fromString("0190a1b2-0000-7000-8000-000000000001");
  private static final UUID OFFICE = UUID.fromString("0190a1b2-0000-7000-8000-000000000002");
  private static final PlaceOrder ASKED = new PlaceOrder(HOME, PaymentMethod.ONLINE, new Money(8_999_700));

  @Test
  void theSameRequestHasTheSameFingerprint() {
    assertThat(new PlaceOrder(HOME, PaymentMethod.ONLINE, new Money(8_999_700)).fingerprint())
        .isEqualTo(ASKED.fingerprint())
        .matches("[0-9a-f]{64}");
  }

  @Test
  void anyOtherAddressWayToPayOrTotalHasAnother() {
    var others =
        List.of(
            new PlaceOrder(OFFICE, PaymentMethod.ONLINE, new Money(8_999_700)),
            new PlaceOrder(HOME, PaymentMethod.CASH_ON_DELIVERY, new Money(8_999_700)),
            new PlaceOrder(HOME, PaymentMethod.ONLINE, new Money(8_999_701)),
            new PlaceOrder(HOME, PaymentMethod.ONLINE, new Money(899_970)));

    assertThat(others).extracting(PlaceOrder::fingerprint).doesNotContain(ASKED.fingerprint()).doesNotHaveDuplicates();
  }
}
