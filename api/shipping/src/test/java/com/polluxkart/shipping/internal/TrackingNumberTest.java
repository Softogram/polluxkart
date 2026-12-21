package com.polluxkart.shipping.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.ServiceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TrackingNumberTest {

  @Test
  void whatWasNotMeantIsTakenAway() {
    assertThat(TrackingNumber.of("  EE123456789IN \n").value()).isEqualTo("EE123456789IN");
    assertThat(TrackingNumber.of("PK/2026   12").value()).isEqualTo("PK/2026 12");
  }

  @Test
  void fortySignsAreEnough() {
    assertThat(TrackingNumber.of("1".repeat(40)).value()).hasSize(40);
    assertThat(TrackingNumber.of("ट".repeat(40)).value()).hasSize(40);
    // Java counts this sign as two.
    assertThat(TrackingNumber.of("📦".repeat(40)).value()).hasSize(80);
    assertRefused("1".repeat(41));
    assertRefused("ट".repeat(41));
    assertRefused("📦".repeat(41));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "   ", "\n"})
  void aNumberHasASign(String typed) {
    assertRefused(typed);
  }

  /** Whoever makes one without a form, such as #149, cannot give it what a form would have taken away. */
  @ParameterizedTest
  @ValueSource(strings = {"", " 12", "12 ", "1  2", "1\t2", "1\n2"})
  void aNumberIsAlwaysTidy(String value) {
    assertThatThrownBy(() -> new TrackingNumber(value)).isInstanceOf(ServiceException.class);
  }

  private static void assertRefused(String typed) {
    assertThatThrownBy(() -> TrackingNumber.of(typed))
        .isInstanceOf(ServiceException.class)
        .extracting(e -> ((ServiceException) e).errorCode())
        .isEqualTo(ShippingErrorCode.TRACKING_NUMBER_INVALID);
  }
}
