package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.ErrorCategory;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The days that an admin may give as the day of a delivery (#455): from the day on which the parcel left to today, both
 * days of India. The ids are those of docs/design/test/issue-455-day-of-delivery.md.
 */
class DeliveryDaysTest {

  /**
   * U1: a day of India, not of UTC. India is five and a half hours ahead, so from 18:30 UTC it is already the next day
   * there: a parcel that left at 18:31 UTC on 31 December left on 1 January, and a press at 18:29 UTC on 1 January is
   * still on 1 January.
   */
  @ParameterizedTest
  @CsvSource({
    "2026-12-31T18:29:59Z, 2026-12-31",
    "2026-12-31T18:30:00Z, 2027-01-01",
    "2026-12-31T18:31:00Z, 2027-01-01",
    "2027-01-01T18:29:59.999999Z, 2027-01-01",
    "2027-01-01T00:00:00Z, 2027-01-01",
  })
  void theDayOfAMomentIsItsDayInIndia(Instant moment, LocalDate day) {
    assertThat(DeliveryDays.dayOf(moment)).isEqualTo(day);
  }

  /** U1: both ends come from their own moments. */
  @Test
  void theDaysRunFromTheDayItLeftToToday() {
    DeliveryDays days = DeliveryDays.of(Instant.parse("2026-12-31T18:31:00Z"), Instant.parse("2027-01-03T18:29:00Z"));

    assertThat(days).isEqualTo(new DeliveryDays(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-03")));
  }

  /**
   * U2: a day before the parcel left is refused as such, a day after today as such, and every day from the first to the
   * last, both included, is a day of delivery.
   */
  @ParameterizedTest
  @CsvSource({
    "2026-12-31, DELIVERED_BEFORE_SHIPPING",
    "2026-01-02, DELIVERED_BEFORE_SHIPPING",
    "2027-01-01, ",
    "2027-01-02, ",
    "2027-01-03, ",
    "2027-01-04, DELIVERED_IN_THE_FUTURE",
    "2028-01-02, DELIVERED_IN_THE_FUTURE",
  })
  void aDayOutOfTheDaysIsRefusedWithItsOwnReason(LocalDate day, OrderErrorCode refusal) {
    DeliveryDays days = new DeliveryDays(LocalDate.parse("2027-01-01"), LocalDate.parse("2027-01-03"));

    assertThat(days.refusalOf(day).orElse(null)).isEqualTo(refusal);
  }

  /** U2: a parcel that left today may be delivered only today. */
  @Test
  void aParcelThatLeftTodayIsDeliveredToday() {
    Instant left = Instant.parse("2027-01-02T04:00:00Z");
    DeliveryDays days = DeliveryDays.of(left, left.plusSeconds(60));

    assertThat(days.earliest()).isEqualTo(days.latest()).isEqualTo(LocalDate.parse("2027-01-02"));
    assertThat(days.refusalOf(LocalDate.parse("2027-01-02"))).isEmpty();
    assertThat(days.refusalOf(LocalDate.parse("2027-01-01"))).contains(OrderErrorCode.DELIVERED_BEFORE_SHIPPING);
    assertThat(days.refusalOf(LocalDate.parse("2027-01-03"))).contains(OrderErrorCode.DELIVERED_IN_THE_FUTURE);
  }

  /** U3: both refusals are a wrong field of the request, 400, each with its own code and sentence. */
  @Test
  void bothRefusalsAreAWrongField() {
    assertThat(OrderErrorCode.DELIVERED_BEFORE_SHIPPING.category()).isEqualTo(ErrorCategory.INVALID_ARGUMENT);
    assertThat(OrderErrorCode.DELIVERED_IN_THE_FUTURE.category()).isEqualTo(ErrorCategory.INVALID_ARGUMENT);
    assertThat(OrderErrorCode.DELIVERED_BEFORE_SHIPPING.code()).isEqualTo("delivered_before_shipping");
    assertThat(OrderErrorCode.DELIVERED_IN_THE_FUTURE.code()).isEqualTo("delivered_in_the_future");
  }
}
