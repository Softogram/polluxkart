package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The rule of cash on delivery: the range of each part, and the law of Rs 2 lakh across the parts. The ids are those
 * of the test plan, docs/design/test/issue-134-cash-on-delivery.md.
 */
class CashRuleTest {

  /** R1: the edges of each part, with the others at a new shop's values where the law allows them. */
  @ParameterizedTest
  @CsvSource({
    "100,      2,  0",
    "9999999,  2,  0",
    "19999999, 1,  0",
    "50000,    1,  0",
    "50000,    10, 0",
    "5000000,  2,  100000",
  })
  void theEdgesOfEachPartAreAllowed(long mostTotal, int openOrders, long fee) {
    CashRule rule = rule(mostTotal, openOrders, fee);

    assertThat(rule.mostTotal()).isEqualTo(new Money(mostTotal));
    assertThat(rule.openOrdersMost()).isEqualTo(openOrders);
    assertThat(rule.fee()).isEqualTo(new Money(fee));
  }

  /** R2: one beyond each edge is refused, naming its part. */
  @ParameterizedTest
  @CsvSource({
    "99,       1,  0,      highest total",
    "20000000, 1,  0,      highest total",
    "50000,    0,  0,      open orders",
    "50000,    11, 0,      open orders",
    "5000000,  2,  100001, fee for cash",
  })
  void oneBeyondEachEdgeIsRefused(long mostTotal, int openOrders, long fee, String part) {
    assertThatThrownBy(() -> rule(mostTotal, openOrders, fee))
        .isInstanceOf(IllegalArgumentException.class)
        .isNotInstanceOf(CashRule.ReachesTheLaw.class)
        .hasMessageContaining(part);
  }

  @Test
  void aNegativeFeeIsNoMoney() {
    assertThatThrownBy(() -> rule(5_000_000, 2, -1)).isInstanceOf(IllegalArgumentException.class);
  }

  /** R3: what one shopper can owe in cash at once stays below Rs 2 lakh, to the paisa. */
  @ParameterizedTest
  @CsvSource({
    "9999999,  2,  true",
    "10000000, 2,  false",
    "1999999,  10, true",
    "2000000,  10, false",
    "19999999, 1,  true",
    "6666666,  3,  true",
    "6666667,  3,  false",
  })
  void theOpenOrdersTimesTheHighestTotalStayBelowTwoLakh(long mostTotal, int openOrders, boolean allowed) {
    if (allowed) {
      assertThatCode(() -> rule(mostTotal, openOrders, 0)).doesNotThrowAnyException();
    } else {
      assertThatThrownBy(() -> rule(mostTotal, openOrders, 0))
          .isInstanceOf(CashRule.ReachesTheLaw.class)
          .hasMessageContaining("20000000");
    }
  }

  /** R4: nothing on sale pays no fee. */
  @Test
  void theFeeIsForGoodsOnly() {
    CashRule rule = rule(5_000_000, 2, 4_900);

    assertThat(rule.feeFor(Money.ZERO)).isEqualTo(Money.ZERO);
    assertThat(rule.feeFor(new Money(1))).isEqualTo(new Money(4_900));
    assertThat(rule(5_000_000, 2, 0).feeFor(new Money(1))).isEqualTo(Money.ZERO);
  }

  @Test
  void aNewShopTakesTheRecommendedAnswers() {
    assertThat(CashRule.NEW_SHOP).isEqualTo(rule(5_000_000, 2, 0));
  }

  private static CashRule rule(long mostTotal, int openOrders, long fee) {
    return new CashRule(new Money(mostTotal), openOrders, new Money(fee));
  }
}
