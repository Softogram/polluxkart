package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Order numbers: PK, the year and month in India, and a running number of five digits at least. */
class OrderNumberTest {

  @Test
  void theMonthIsIndiasMonth() {
    assertThat(OrderNumber.of(Instant.parse("2026-12-31T18:29:59Z"), 42)).isEqualTo("PK2612-00042");
    assertThat(OrderNumber.of(Instant.parse("2026-12-31T18:30:00Z"), 43)).isEqualTo("PK2701-00043");
  }

  @Test
  void theRunningNumberHasFiveDigitsAtLeastAndNeverLosesOne() {
    Instant now = Instant.parse("2026-12-22T09:30:00Z");

    assertThat(OrderNumber.of(now, 1)).isEqualTo("PK2612-00001");
    assertThat(OrderNumber.of(now, 99_999)).isEqualTo("PK2612-99999");
    assertThat(OrderNumber.of(now, 100_000)).isEqualTo("PK2612-100000");
    assertThat(OrderNumber.of(now, 12_345_678)).isEqualTo("PK2612-12345678").matches("^PK[0-9]{4}-[0-9]{5,}$");
  }

  @Test
  void thereIsNoRunningNumberBelowOne() {
    assertThatThrownBy(() -> OrderNumber.of(Instant.parse("2026-12-22T09:30:00Z"), 0))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
