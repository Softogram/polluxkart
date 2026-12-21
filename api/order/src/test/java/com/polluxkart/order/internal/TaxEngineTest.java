package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The rules of docs/design/low-level/issue-130-gst-tax-engine.md, with every worked example of
 * docs/design/high-level/data-model.md and of the skill polluxkart-commerce as a row. Every amount is
 * whole paise, compared exactly.
 */
class TaxEngineTest {

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      textBlock =
          """
          # case                                          | amount   | rate | supply         | taxable  | cgst   | sgst   | igst
          A: Rs 1,18,000 at 18%, inside Uttar Pradesh     | 11800000 | 1800 | WITHIN_STATE   | 10000000 | 900000 | 900000 | 0
          A: Rs 1,18,000 at 18%, to another state         | 11800000 | 1800 | BETWEEN_STATES | 10000000 | 0      | 0      | 1800000
          B: Rs 999 at 18%, the odd paisa goes to CGST    | 99900    | 1800 | WITHIN_STATE   | 84661    | 7620   | 7619   | 0
          B: Rs 999 at 18%, to another state              | 99900    | 1800 | BETWEEN_STATES | 84661    | 0      | 0      | 15239
          Rs 499 at 5%, 0.81 of a paisa rounds up         | 49900    | 500  | WITHIN_STATE   | 47524    | 1188   | 1188   | 0
          Rs 1,400 at 40%                                 | 140000   | 4000 | WITHIN_STATE   | 100000   | 20000  | 20000  | 0
          Rs 1,400 at 40%, to another state               | 140000   | 4000 | BETWEEN_STATES | 100000   | 0      | 0      | 40000
          a rate of 0 has no tax                          | 99900    | 0    | WITHIN_STATE   | 99900    | 0      | 0      | 0
          a rate of 0 has no tax, to another state        | 99900    | 0    | BETWEEN_STATES | 99900    | 0      | 0      | 0
          1 paisa at 18% is all goods                     | 1        | 1800 | WITHIN_STATE   | 1        | 0      | 0      | 0
          1 paisa at 40% is all goods                     | 1        | 4000 | BETWEEN_STATES | 1        | 0      | 0      | 0
          2 paise at 18%                                  | 2        | 1800 | WITHIN_STATE   | 2        | 0      | 0      | 0
          nothing                                         | 0        | 1800 | WITHIN_STATE   | 0        | 0      | 0      | 0
          Re 1 at 18%, 84.75 rounds up                    | 100      | 1800 | WITHIN_STATE   | 85       | 8      | 7      | 0
          17 paise at 18%, 14.41 rounds down              | 17       | 1800 | WITHIN_STATE   | 14       | 2      | 1      | 0
          exactly half a paisa goes up, 14 paise at 12%   | 14       | 1200 | WITHIN_STATE   | 13       | 1      | 0      | 0
          exactly half a paisa goes up, 16 paise at 28%   | 16       | 2800 | BETWEEN_STATES | 13       | 0      | 0      | 3
          exactly half a paisa goes up, Rs 999.18 at 12%  | 99918    | 1200 | WITHIN_STATE   | 89213    | 5353   | 5352   | 0
          the largest amount at 18%                       | 461168601842738 | 1800 | WITHIN_STATE | 390820849019269 | 35173876411735 | 35173876411734 | 0
          """)
  void taxesALine(
      String name,
      long amount,
      int rate,
      Supply supply,
      long taxable,
      long cgst,
      long sgst,
      long igst) {
    TaxedLine line = TaxEngine.line(new Money(amount), new GstRate(rate), supply);

    assertThat(line.taxable().paise()).as("taxable value").isEqualTo(taxable);
    assertThat(line.cgst().paise()).as("CGST").isEqualTo(cgst);
    assertThat(line.sgst().paise()).as("SGST").isEqualTo(sgst);
    assertThat(line.igst().paise()).as("IGST").isEqualTo(igst);
    assertThat(line.taxable().plus(line.tax()))
        .as("the goods and the tax make what the shopper pays, to the paisa")
        .isEqualTo(new Money(amount));
    assertThat(line.amount()).isEqualTo(new Money(amount));
    assertThat(line.discount()).isEqualTo(Money.ZERO);
    assertThat(line.rate()).isEqualTo(new GstRate(rate));
  }

  @Test
  void anOrderSharesItsCouponBeforeTax() {
    // The worked example of the skill polluxkart-commerce, section 4.
    TaxedOrder order =
        TaxEngine.order(
            List.of(
                new PricedLine(new Money(299_900), new GstRate(1800)),
                new PricedLine(new Money(49_900), new GstRate(500))),
            new Money(50_000),
            Supply.WITHIN_STATE);

    TaxedLine cable = order.lines().get(0);
    assertThat(cable.discount()).isEqualTo(new Money(42_867));
    assertThat(cable.net()).isEqualTo(new Money(257_033));
    assertThat(cable.taxable()).isEqualTo(new Money(217_825));
    assertThat(cable.cgst()).isEqualTo(new Money(19_604));
    assertThat(cable.sgst()).isEqualTo(new Money(19_604));
    assertThat(cable.igst()).isEqualTo(Money.ZERO);

    TaxedLine charger = order.lines().get(1);
    assertThat(charger.discount())
        .as("the paisa that is left goes to the larger remainder, line 2")
        .isEqualTo(new Money(7_133));
    assertThat(charger.net()).isEqualTo(new Money(42_767));
    assertThat(charger.taxable()).isEqualTo(new Money(40_730));
    assertThat(charger.cgst()).isEqualTo(new Money(1_019));
    assertThat(charger.sgst()).isEqualTo(new Money(1_018));

    assertThat(order.amount()).isEqualTo(new Money(349_800));
    assertThat(order.discount()).isEqualTo(new Money(50_000));
    assertThat(order.net()).as("Rs 3,498 less Rs 500").isEqualTo(new Money(299_800));
    assertThat(order.taxable()).isEqualTo(new Money(258_555));
    assertThat(order.tax()).isEqualTo(new Money(41_245));
    assertThat(order.cgst()).isEqualTo(new Money(20_623));
    assertThat(order.sgst()).isEqualTo(new Money(20_622));
    assertThat(order.igst()).isEqualTo(Money.ZERO);
    assertThat(order.supply()).isEqualTo(Supply.WITHIN_STATE);
  }

  @Test
  void theSameOrderToAnotherStateIsAllIgst() {
    TaxedOrder order =
        TaxEngine.order(
            List.of(
                new PricedLine(new Money(299_900), new GstRate(1800)),
                new PricedLine(new Money(49_900), new GstRate(500))),
            new Money(50_000),
            Supply.BETWEEN_STATES);

    assertThat(order.lines()).extracting(line -> line.igst().paise()).containsExactly(39_208L, 2_037L);
    assertThat(order.lines())
        .extracting(line -> line.taxable().paise())
        .containsExactly(217_825L, 40_730L);
    assertThat(order.igst()).isEqualTo(new Money(41_245));
    assertThat(order.cgst()).isEqualTo(Money.ZERO);
    assertThat(order.sgst()).isEqualTo(Money.ZERO);
    assertThat(order.taxable().plus(order.tax())).isEqualTo(new Money(299_800));
  }

  @Test
  void anOrderWithoutADiscountTaxesEachLineAsItIs() {
    TaxedOrder order =
        TaxEngine.order(
            List.of(
                new PricedLine(new Money(11_800_000), new GstRate(1800)),
                new PricedLine(new Money(99_900), new GstRate(1800)),
                new PricedLine(new Money(99_900), new GstRate(0))),
            Money.ZERO,
            Supply.WITHIN_STATE);

    assertThat(order.lines())
        .containsExactly(
            TaxEngine.line(new Money(11_800_000), new GstRate(1800), Supply.WITHIN_STATE),
            TaxEngine.line(new Money(99_900), new GstRate(1800), Supply.WITHIN_STATE),
            TaxEngine.line(new Money(99_900), new GstRate(0), Supply.WITHIN_STATE));
    assertThat(order.taxable()).isEqualTo(new Money(10_000_000 + 84_661 + 99_900));
    assertThat(order.cgst()).isEqualTo(new Money(900_000 + 7_620));
    assertThat(order.sgst()).isEqualTo(new Money(900_000 + 7_619));
  }

  @Test
  void anOrderTaxesTwoLinesOfOneProductApartFromEachOther() {
    // Two lines of Rs 999 at 18% each keep their own odd paisa: the tax is never worked out on a sum of
    // lines, so a line on the invoice reads the same as the same line alone.
    TaxedOrder order =
        TaxEngine.order(
            List.of(
                new PricedLine(new Money(99_900), new GstRate(1800)),
                new PricedLine(new Money(99_900), new GstRate(1800))),
            Money.ZERO,
            Supply.WITHIN_STATE);

    assertThat(order.cgst()).isEqualTo(new Money(2 * 7_620));
    assertThat(order.sgst()).isEqualTo(new Money(2 * 7_619));
  }

  @Test
  void aDiscountLargerThanTheOrderIsCutToTheOrder() {
    TaxedOrder order =
        TaxEngine.order(
            List.of(
                new PricedLine(new Money(1_000), new GstRate(1800)),
                new PricedLine(new Money(100), new GstRate(500))),
            new Money(5_000),
            Supply.WITHIN_STATE);

    assertThat(order.discount()).isEqualTo(new Money(1_100));
    assertThat(order.net()).isEqualTo(Money.ZERO);
    assertThat(order.tax()).isEqualTo(Money.ZERO);
    assertThat(order.lines()).allSatisfy(line -> assertThat(line.net()).isEqualTo(Money.ZERO));
  }

  @Test
  void anEmptyOrderHasNothing() {
    TaxedOrder order = TaxEngine.order(List.of(), new Money(500), Supply.BETWEEN_STATES);

    assertThat(order.lines()).isEmpty();
    assertThat(order.discount()).isEqualTo(Money.ZERO);
    assertThat(order.net()).isEqualTo(Money.ZERO);
    assertThat(order.tax()).isEqualTo(Money.ZERO);
  }

  @Test
  void aLineIsTaxedOnWhatIsLeftAfterItsDiscount() {
    TaxedLine line =
        TaxEngine.line(new Money(299_900), new Money(42_867), new GstRate(1800), Supply.WITHIN_STATE);

    assertThat(line)
        .isEqualTo(
            new TaxedLine(
                new Money(299_900),
                new Money(42_867),
                new GstRate(1800),
                new Money(217_825),
                new Money(19_604),
                new Money(19_604),
                Money.ZERO));
  }

  @Test
  void aDiscountAsLargeAsTheLineLeavesNothingToTax() {
    TaxedLine line =
        TaxEngine.line(new Money(99_900), new Money(99_900), new GstRate(1800), Supply.WITHIN_STATE);

    assertThat(line.net()).isEqualTo(Money.ZERO);
    assertThat(line.taxable()).isEqualTo(Money.ZERO);
    assertThat(line.tax()).isEqualTo(Money.ZERO);
  }

  @Test
  void refusesADiscountLargerThanTheLine() {
    assertThatThrownBy(
            () ->
                TaxEngine.line(
                    new Money(99_900), new Money(99_901), new GstRate(1800), Supply.WITHIN_STATE))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("99901")
        .hasMessageContaining("99900");
  }

  @ParameterizedTest
  @EnumSource(Supply.class)
  void refusesAnAmountTooLargeToWorkOutRatherThanWrappingRound(Supply supply) {
    long divisor = 10_000 + 1800;
    long largest = (Long.MAX_VALUE - divisor) / 20_000;

    assertThat(TaxEngine.line(new Money(largest), new GstRate(1800), supply).taxable().paise())
        .isPositive();
    assertThatThrownBy(() -> TaxEngine.line(new Money(largest + 1), new GstRate(1800), supply))
        .isInstanceOf(ArithmeticException.class);
    assertThatThrownBy(() -> TaxEngine.line(new Money(Long.MAX_VALUE), new GstRate(0), supply))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void refusesAnOrderTooLargeToAddUp() {
    List<PricedLine> lines =
        List.of(
            new PricedLine(new Money(Long.MAX_VALUE / 2 + 1), new GstRate(0)),
            new PricedLine(new Money(Long.MAX_VALUE / 2 + 1), new GstRate(0)));

    assertThatThrownBy(() -> TaxEngine.order(lines, Money.ZERO, Supply.WITHIN_STATE))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void anOrderOfRs3CroreWithADiscountAsLargeStillWorks() {
    // The split multiplies a discount by a line, so this is the size where an order may begin to be
    // refused: Rs 3 crore by Rs 3 crore still fits into a long.
    Money threeCrore = new Money(3_000_000_000L);
    TaxedOrder order =
        TaxEngine.order(
            List.of(new PricedLine(threeCrore, new GstRate(1800))), threeCrore, Supply.WITHIN_STATE);

    assertThat(order.discount()).isEqualTo(threeCrore);
    assertThat(order.net()).isEqualTo(Money.ZERO);
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 4001, Integer.MIN_VALUE, Integer.MAX_VALUE})
  void refusesARateThatTheCatalogRefusesToo(int basisPoints) {
    assertThatThrownBy(() -> new GstRate(basisPoints))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(String.valueOf(basisPoints));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 500, 1800, 4000})
  void acceptsEveryRateThatTheCatalogAccepts(int basisPoints) {
    assertThat(new GstRate(basisPoints).basisPoints()).isEqualTo(basisPoints);
  }

  @Test
  void refusesToWorkWithoutItsNumbers() {
    GstRate rate = new GstRate(1800);
    Money money = new Money(100);
    assertThatThrownBy(() -> TaxEngine.line(null, rate, Supply.WITHIN_STATE))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> TaxEngine.line(money, null, Supply.WITHIN_STATE))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> TaxEngine.line(money, rate, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> TaxEngine.line(money, null, rate, Supply.WITHIN_STATE))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> TaxEngine.order(List.of(), Money.ZERO, null))
        .isInstanceOf(NullPointerException.class);
  }
}
