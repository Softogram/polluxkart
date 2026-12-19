package com.polluxkart.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class TypedIdTest {

  private static final UUID VALUE = UUID.fromString("0198c5a0-0000-7000-8000-000000000001");

  @Test
  void idsWithTheSameValueAreEqualOnlyWithinTheirOwnType() {
    assertThat(new SkuId(VALUE)).isEqualTo(new SkuId(VALUE));
    assertThat((Object) new SkuId(VALUE)).isNotEqualTo(new OrderId(VALUE));
    assertThat((Object) new OrderId(VALUE)).isNotEqualTo(new UserId(VALUE));
    // Passing one id where another is expected does not compile, which a running test cannot show:
    // SkuId wrong = new OrderId(VALUE);
  }

  @Test
  void anIdAlwaysHasAValue() {
    assertThatNullPointerException().isThrownBy(() -> new UserId(null));
    assertThatNullPointerException().isThrownBy(() -> new SkuId(null));
    assertThatNullPointerException().isThrownBy(() -> new OrderId(null));
  }
}
