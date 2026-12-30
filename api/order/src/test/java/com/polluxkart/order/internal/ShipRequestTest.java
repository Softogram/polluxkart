package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import com.polluxkart.shipping.api.CourierId;
import com.polluxkart.shipping.api.Parcel;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** What makes a press ask for the same parcel (#149, #431). The ids are those of docs/design/test/issue-431-e-way-bills.md. */
class ShipRequestTest {

  private static final CourierId COURIER = new CourierId(UUID.randomUUID());

  /** U3: the same courier, tracking number and e-way bill number, with none on both the same. */
  @Test
  void theSameParcelHasTheSameEwayBill() {
    ShipRequest with = request("431000000001");
    assertThat(with.sameParcel(new Parcel(COURIER, "AWB1"), "431000000001")).isTrue();
    assertThat(with.sameParcel(new Parcel(COURIER, "AWB1"), "431000000002")).isFalse();
    assertThat(with.sameParcel(new Parcel(COURIER, "AWB1"), null)).isFalse();
    assertThat(with.sameParcel(new Parcel(COURIER, "AWB2"), "431000000001")).isFalse();
    assertThat(with.sameParcel(new Parcel(new CourierId(UUID.randomUUID()), "AWB1"), "431000000001")).isFalse();

    ShipRequest without = request(null);
    assertThat(without.sameParcel(new Parcel(COURIER, "AWB1"), null)).isTrue();
    assertThat(without.sameParcel(new Parcel(COURIER, "AWB1"), "431000000001")).isFalse();
  }

  private static ShipRequest request(@Nullable String ewayBill) {
    return new ShipRequest(
        new OrderId(UUID.randomUUID()),
        UUID.randomUUID(),
        COURIER,
        "AWB1",
        ewayBill,
        new UserId(UUID.randomUUID()),
        Instant.parse("2026-12-30T10:00:00Z"));
  }
}
