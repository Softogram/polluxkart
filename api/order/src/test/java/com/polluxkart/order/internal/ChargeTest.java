package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A fee, such as the delivery fee, is taxed like the goods that it comes with: split across the lines by their
 * amounts, and each share at the rate of its line (#130, question 4). The amounts are worked out by hand in
 * docs/design/test/issue-131-checkout-quote-and-page.md.
 */
class ChargeTest {

  private static final PricedLine CASE = new PricedLine(new Money(299_900), new GstRate(1800));
  private static final PricedLine CABLE = new PricedLine(new Money(49_900), new GstRate(500));

  @Test
  void noFeeIsNoTax() {
    assertThat(Charge.of(Money.ZERO, List.of(CASE, CABLE), Supply.WITHIN_STATE)).isEqualTo(Charge.NONE);
    assertThat(Charge.of(Money.ZERO, List.of(), Supply.WITHIN_STATE)).isEqualTo(Charge.NONE);
  }

  @Test
  void aFeeWithOneLineTakesItsRate() {
    assertThat(Charge.of(new Money(4_900), List.of(CASE), Supply.WITHIN_STATE))
        .isEqualTo(charge(4_900, 4_153, 374, 373, 0));
  }

  @Test
  void aFeeWithTwoLinesIsSplitByTheirAmountsAndEachShareTakesItsLinesRate() {
    // Rs 49 splits into 42.01 at 18% and 6.99 at 5%: the last paisa goes to the larger remainder.
    assertThat(Charge.of(new Money(4_900), List.of(CASE, CABLE), Supply.WITHIN_STATE))
        .isEqualTo(charge(4_900, 3_560 + 666, 321 + 17, 320 + 16, 0));
    assertThat(Charge.of(new Money(4_900), List.of(CASE, CABLE), Supply.BETWEEN_STATES))
        .isEqualTo(charge(4_900, 4_226, 0, 0, 674));
  }

  @Test
  void aFeeWithoutGoodsIsRefused() {
    assertThatThrownBy(() -> Charge.of(new Money(4_900), List.of(), Supply.WITHIN_STATE))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aFeeWhosePartsDoNotAddUpCannotBeMade() {
    assertThatThrownBy(() -> charge(4_900, 4_153, 374, 374, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("4901");
  }

  private static Charge charge(long amount, long taxable, long cgst, long sgst, long igst) {
    return new Charge(new Money(amount), new Money(taxable), new Money(cgst), new Money(sgst), new Money(igst));
  }
}
