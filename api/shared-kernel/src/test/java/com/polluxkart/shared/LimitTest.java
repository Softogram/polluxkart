package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LimitTest {

  @Test
  void acceptsANumberInAPeriod() {
    assertThat(new Limit("sign_in", 10, Duration.ofMinutes(15)).times()).isEqualTo(10);
  }

  @ParameterizedTest
  @CsvSource({"'', 10, PT1M", "sign_in, 0, PT1M", "sign_in, 10, PT0S"})
  void refusesOneThatLimitsNothing(String name, int times, Duration per) {
    assertThatThrownBy(() -> new Limit(name, times, per))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
