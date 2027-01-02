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
 * The return window (#151): days of India, from the day of delivery that the admin gave (#455) to the end of the last
 * day. The ids are those of docs/design/test/issue-151-returns.md and issue-455-day-of-delivery.md.
 */
class ReturnWindowTest {

  /** A moment of India's clock. */
  private static Instant india(String at) {
    return LocalDateTime.parse(at).atZone(ReturnWindow.INDIA).toInstant();
  }

  /** U1: delivered on 2 January, a return may be asked for until the last second of 9 January, and not after it. */
  @Test
  void theWindowEndsWithItsLastDayOfIndia() {
    ReturnWindow window = ReturnWindow.of(LocalDate.parse("2027-01-02"), 7);

    assertThat(window.lastDay()).isEqualTo(LocalDate.of(2027, 1, 9));
    assertThat(window.closesAt()).isEqualTo(Instant.parse("2027-01-09T18:30:00Z"));
    assertThat(window.isOpenAt(india("2027-01-02T10:00:00"))).as("at delivery").isTrue();
    assertThat(window.isOpenAt(india("2027-01-09T23:59:59.999999"))).as("the last moment").isTrue();
    assertThat(window.isOpenAt(india("2027-01-10T00:00:00"))).as("the next day").isFalse();
    assertThat(window.isOpenAt(india("2027-02-01T12:00:00"))).isFalse();
  }

  /**
   * U2: the window counts days of the calendar from the day of delivery, and closes at the first moment of the next day
   * in India, not in UTC. Since #455 the day is the one that the admin gave, which no zone moves: the day in India of a
   * moment is {@link DeliveryDays#dayOf}'s (U1 of #455). This is U6 of #455.
   */
  @ParameterizedTest
  @CsvSource({
    "2027-01-02, 2027-01-09",
    "2027-01-01, 2027-01-08",
    // A window that ends in the next year, and one over the end of February in a year with 29 days of it.
    "2027-12-28, 2028-01-04",
    "2028-02-25, 2028-03-03",
  })
  void theWindowCountsDaysFromTheDayOfDelivery(LocalDate deliveredOn, LocalDate lastDay) {
    ReturnWindow window = ReturnWindow.of(deliveredOn, 7);

    assertThat(window.lastDay()).isEqualTo(lastDay);
    assertThat(window.closesAt()).isEqualTo(lastDay.plusDays(1).atStartOfDay(ReturnWindow.INDIA).toInstant());
    assertThat(window.closesAt().toString()).endsWith("T18:30:00Z");
  }

  /** U3: the days come from the setting, at least one. */
  @Test
  void theDaysAreTheSettings() {
    LocalDate delivered = LocalDate.parse("2027-01-02");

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
