package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The rule of the delivery fee, which every shopper's order goes through: its edge at the value from which delivery
 * is free, exactly at it, one paisa below and one paisa above, and the edges of what an admin may set.
 */
class DeliveryFeeRuleTest {

  /** Rs 49, and free from Rs 500. */
  private static final DeliveryFeeRule SMALL_ORDERS_PAY = rule(4_900, 50_000L);

  @ParameterizedTest(name = "goods of {0} paise pay {1}")
  @CsvSource({
    // Nothing to deliver costs nothing.
    "0,          0",
    "1,          4900",
    // One paisa below the value pays, the value itself and one paisa above it do not.
    "49999,      4900",
    "50000,      0",
    "50001,      0",
    // Rs 10 crore.
    "1000000000, 0",
  })
  void belowTheValueAnOrderPaysTheFeeAndFromItDeliveryIsFree(long goods, long fee) {
    assertThat(SMALL_ORDERS_PAY.feeFor(new Money(goods))).isEqualTo(new Money(fee));
  }

  @ParameterizedTest(name = "goods of {0} paise pay {1}")
  @CsvSource({"0, 0", "1, 4900", "50000, 4900", "1000000000, 4900"})
  void withoutAValueEveryOrderPaysTheFee(long goods, long fee) {
    assertThat(rule(4_900, null).feeFor(new Money(goods))).isEqualTo(new Money(fee));
  }

  @ParameterizedTest(name = "goods of {0} paise")
  @CsvSource({"0", "1", "49999", "50000", "1000000000"})
  void withAFeeOfNothingDeliveryIsAlwaysFree(long goods) {
    assertThat(rule(0, null).feeFor(new Money(goods))).isEqualTo(Money.ZERO);
    assertThat(rule(0, 50_000L).feeFor(new Money(goods))).isEqualTo(Money.ZERO);
    assertThat(DeliveryFeeRule.FREE.feeFor(new Money(goods))).isEqualTo(Money.ZERO);
  }

  @Test
  void aNewShopDeliversFreeWithoutAValue() {
    assertThat(DeliveryFeeRule.FREE).isEqualTo(rule(0, null));
  }

  @Test
  void theEdgesOfWhatAnAdminMaySetAreTaken() {
    assertThat(rule(0, 1L).freeFrom()).isEqualTo(new Money(1));
    assertThat(rule(1_000_000, 100_000_000L).fee()).isEqualTo(new Money(1_000_000));
    assertThat(DeliveryFeeRule.MOST_FEE_PAISE).isEqualTo(1_000_000);
    assertThat(DeliveryFeeRule.MOST_FREE_FROM_PAISE).isEqualTo(100_000_000);
  }

  @Test
  void aRuleOutsideThoseEdgesIsRefused() {
    assertThatThrownBy(() -> rule(1_000_001, null)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> rule(4_900, 0L)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> rule(4_900, 100_000_001L)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DeliveryFeeRule(null, null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> SMALL_ORDERS_PAY.feeFor(null)).isInstanceOf(NullPointerException.class);
  }

  /** Free delivery for every order has nothing to be free from, so the shopper is told no value. */
  @Test
  void theValueIsToldOnlyWhenDeliveryCostsSomething() {
    assertThat(SMALL_ORDERS_PAY.freeFromToTell()).isEqualTo(new Money(50_000));
    assertThat(rule(4_900, null).freeFromToTell()).isNull();
    assertThat(rule(0, 50_000L).freeFromToTell()).isNull();
  }

  private static DeliveryFeeRule rule(long fee, Long freeFrom) {
    return new DeliveryFeeRule(new Money(fee), freeFrom == null ? null : new Money(freeFrom));
  }
}
