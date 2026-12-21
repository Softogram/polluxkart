package com.polluxkart.shipping.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManualShippingProviderTest {

  private final ShippingProvider provider = new ManualShippingProvider();

  @Test
  void aCourierWithATrackingPageGivesALink() {
    var courier =
        new Courier(
            UUID.randomUUID(),
            3,
            "Swift Parcels",
            "https://courier.example/track?awb={number}",
            CourierStatus.OFFERED);

    assertThat(provider.tracking(courier, new TrackingNumber("AB 12/3")))
        .isEqualTo(
            new Tracking(
                "Swift Parcels", "AB 12/3", "https://courier.example/track?awb=AB%2012%2F3"));
  }

  @Test
  void aCourierWithoutOneGivesTheNameAndTheNumber() {
    var courier = new Courier(UUID.randomUUID(), 0, "Town Post", null, CourierStatus.OFFERED);

    assertThat(provider.tracking(courier, new TrackingNumber("EE123456789IN")))
        .isEqualTo(new Tracking("Town Post", "EE123456789IN", null));
  }

  @Test
  void aHiddenCourierKeepsItsLinks() {
    var courier =
        new Courier(
            UUID.randomUUID(), 1, "Old Courier", "https://courier.example/{number}", CourierStatus.HIDDEN);

    assertThat(provider.tracking(courier, new TrackingNumber("42")).link())
        .isEqualTo("https://courier.example/42");
  }
}
