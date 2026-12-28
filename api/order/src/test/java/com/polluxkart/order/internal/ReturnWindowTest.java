package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.notification.api.OrderReturnRequestedEmail;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The return window (#151): days of India, from the day of delivery to the end of the last day. The ids are those of
 * docs/design/test/issue-151-returns.md.
 */
class ReturnWindowTest {

  /** A moment of India's clock. */
  private static Instant india(String at) {
    return LocalDateTime.parse(at).atZone(ReturnWindow.INDIA).toInstant();
  }

  /** U1: delivered on 2 January, a return may be asked for until the last second of 9 January, and not after it. */
  @Test
  void theWindowEndsWithItsLastDayOfIndia() {
    ReturnWindow window = ReturnWindow.of(india("2027-01-02T10:00:00"), 7);

    assertThat(window.lastDay()).isEqualTo(LocalDate.of(2027, 1, 9));
    assertThat(window.closesAt()).isEqualTo(Instant.parse("2027-01-09T18:30:00Z"));
    assertThat(window.isOpenAt(india("2027-01-02T10:00:00"))).as("at delivery").isTrue();
    assertThat(window.isOpenAt(india("2027-01-09T23:59:59.999999"))).as("the last moment").isTrue();
    assertThat(window.isOpenAt(india("2027-01-10T00:00:00"))).as("the next day").isFalse();
    assertThat(window.isOpenAt(india("2027-02-01T12:00:00"))).isFalse();
  }

  /**
   * U2: the day of delivery is the day in India, not in UTC. Midnight and half past in India are still the day before
   * in UTC, so a window counted in UTC would end a day early for them.
   */
  @ParameterizedTest
  @CsvSource({
    "2027-01-02T00:00:00, 2027-01-09",
    "2027-01-02T00:30:00, 2027-01-09",
    "2027-01-01T23:59:59, 2027-01-08",
    "2027-01-02T23:59:59, 2027-01-09",
    // A window that ends in the next year, and one over the end of February in a year with 29 days of it.
    "2027-12-28T15:00:00, 2028-01-04",
    "2028-02-25T09:00:00, 2028-03-03",
  })
  void theDayOfDeliveryIsTheDayInIndia(String deliveredAt, LocalDate lastDay) {
    ReturnWindow window = ReturnWindow.of(india(deliveredAt), 7);

    assertThat(window.lastDay()).isEqualTo(lastDay);
    assertThat(window.closesAt()).isEqualTo(lastDay.plusDays(1).atStartOfDay(ReturnWindow.INDIA).toInstant());
  }

  /** U3: the days come from the setting, at least one. */
  @Test
  void theDaysAreTheSettings() {
    Instant delivered = india("2027-01-02T10:00:00");

    assertThat(ReturnWindow.of(delivered, 1).lastDay()).isEqualTo(LocalDate.of(2027, 1, 3));
    assertThat(ReturnWindow.of(delivered, 30).lastDay()).isEqualTo(LocalDate.of(2027, 2, 1));
    assertThat(new ReturnSettings(7).windowOf(delivered)).isEqualTo(ReturnWindow.of(delivered, 7));
    assertThatThrownBy(() -> ReturnWindow.of(delivered, 0)).isInstanceOf(IllegalArgumentException.class);
  }

  /** U4: each of the owner's three reasons is told to the shopper as itself. */
  @Test
  void eachReasonIsToldAsItself() {
    assertThat(Arrays.stream(ReturnReason.values()).map(reason -> reason.toldAs().name()))
        .containsExactly("DAMAGED", "FAULTY", "WRONG_ITEM");
    assertThat(OrderReturnRequestedEmail.Why.values()).hasSameSizeAs(ReturnReason.values());
  }
}
