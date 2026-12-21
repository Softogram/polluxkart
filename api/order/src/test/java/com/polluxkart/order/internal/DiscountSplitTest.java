package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * How a discount is split across the lines of an order before tax: in proportion, rounded down, and the
 * paise that are left one each to the largest remainders, the first line first between equals.
 */
class DiscountSplitTest {

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          # case                                                  | discount | lines           | shares
          the worked example: the left paisa goes to line 2       | 50000    | 299900 49900    | 42867 7133
          three equal lines, one paisa left goes to the first     | 100      | 100 100 100     | 34 33 33
          three equal lines, two paise left go to the first two   | 200      | 100 100 100     | 67 67 66
          equal remainders on unequal lines go by their order     | 3        | 2 5 2           | 1 2 0
          the largest remainder, not the largest line             | 7        | 1 2 3 4         | 1 1 2 3
          half a paisa each goes to the first                     | 1        | 1 1             | 1 0
          one line takes it all                                  | 500      | 1000            | 500
          as large as all the lines                               | 1100     | 1000 100        | 1000 100
          larger than all the lines is cut to them                | 5000     | 1000 100        | 1000 100
          larger than one line, smaller than the order            | 1000     | 100000 500      | 995 5
          no discount                                             | 0        | 100 200         | 0 0
          a line of nothing gets nothing                          | 100      | 0 300           | 0 100
          lines of nothing get nothing                            | 100      | 0 0             | 0 0
          """)
  void splitsADiscount(String name, long discount, String lines, String shares) {
    assertThat(TaxEngine.discountShares(new Money(discount), money(lines)))
        .isEqualTo(money(shares));
  }

  @Test
  void aDiscountOnNoLinesIsNothing() {
    assertThat(TaxEngine.discountShares(new Money(500), List.of())).isEmpty();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          # case                                               | amount | weights      | shares
          a fee in proportion to the lines                     | 5000   | 100 300      | 1250 3750
          a fee larger than the lines is not cut               | 5000   | 30           | 5000
          a fee larger than the lines, split by them           | 1000   | 1 2          | 333 667
          one paisa on four equal lines goes to the first      | 1      | 1 1 1 1      | 1 0 0 0
          """)
  void splitsAnyAmountWithoutCuttingIt(String name, long amount, String weights, String shares) {
    assertThat(TaxEngine.split(new Money(amount), money(weights))).isEqualTo(money(shares));
  }

  @Test
  void splitsNothingAcrossNothing() {
    assertThat(TaxEngine.split(Money.ZERO, List.of())).isEmpty();
    assertThat(TaxEngine.split(Money.ZERO, money("0 0"))).isEqualTo(money("0 0"));
  }

  @Test
  void refusesToSplitAnAmountAcrossLinesThatWeighNothing() {
    assertThatThrownBy(() -> TaxEngine.split(new Money(100), List.of()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("100");
    assertThatThrownBy(() -> TaxEngine.split(new Money(100), money("0 0")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void refusesNumbersTooLargeToMultiplyRatherThanWrappingRound() {
    // Rs 4 crore by Rs 4 crore is more than a long holds.
    assertThatThrownBy(() -> TaxEngine.split(new Money(4_000_000_000L), money("4000000000 1")))
        .isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(
            () ->
                TaxEngine.discountShares(
                    new Money(1), List.of(new Money(Long.MAX_VALUE), new Money(1))))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void theSameLinesAlwaysGetTheSameShares() {
    List<Money> lines = money("299900 49900 99900 1");
    List<Money> first = TaxEngine.discountShares(new Money(77_777), lines);

    for (int round = 0; round < 100; round++) {
      assertThat(TaxEngine.discountShares(new Money(77_777), lines)).isEqualTo(first);
    }
    assertThat(first.stream().mapToLong(Money::paise).sum()).isEqualTo(77_777);
  }

  private static List<Money> money(String paise) {
    return Arrays.stream(paise.trim().split("\\s+")).map(p -> new Money(Long.parseLong(p))).toList();
  }
}
