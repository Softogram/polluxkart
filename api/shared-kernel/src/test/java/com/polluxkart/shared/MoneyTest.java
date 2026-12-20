package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class MoneyTest {

  @Test
  void addsAndMultipliesExactly() {
    // 0.1 + 0.2 is the classic sum that floating point gets wrong.
    assertThat(Money.ofRupees(new BigDecimal("0.10")).plus(Money.ofRupees(new BigDecimal("0.20"))))
        .isEqualTo(new Money(30));
    assertThat(new Money(99_900).times(3)).isEqualTo(new Money(299_700));
    assertThat(new Money(99_900).times(0)).isEqualTo(Money.ZERO);
  }

  @Test
  void readsRupeesAsPaise() {
    assertThat(Money.ofRupees(new BigDecimal("118000"))).isEqualTo(new Money(11_800_000));
    assertThat(Money.ofRupees(new BigDecimal("999.5"))).isEqualTo(new Money(99_950));
  }

  @Test
  void refusesAFractionOfAPaisaInsteadOfRounding() {
    assertThatThrownBy(() -> Money.ofRupees(new BigDecimal("10.005")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("10.005");
  }

  @Test
  void refusesANegativeAmount() {
    assertThatThrownBy(() -> new Money(-1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("-1");
    assertThatThrownBy(() -> new Money(100).minus(new Money(101)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("-1");
    assertThatThrownBy(() -> new Money(100).times(-1)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void acceptsZero() {
    assertThat(new Money(0)).isEqualTo(Money.ZERO);
    assertThat(new Money(100).minus(new Money(100))).isEqualTo(Money.ZERO);
  }

  @Test
  void refusesToOverflowInsteadOfWrappingAround() {
    assertThatThrownBy(() -> new Money(Long.MAX_VALUE).plus(new Money(1)))
        .isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> new Money(Long.MAX_VALUE).times(2))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void ordersByAmount() {
    assertThat(new Money(1)).isLessThan(new Money(2));
  }
}
