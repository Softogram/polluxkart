package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A taxed line and a taxed order keep the rules that the planned table {@code order_items} checks, so a
 * line that would break them can never be made, by the engine or by hand.
 */
class TaxedLineTest {

  private static final GstRate EIGHTEEN = new GstRate(1800);

  @Test
  void aLineAddsUpToWhatTheShopperPays() {
    TaxedLine line =
        new TaxedLine(
            new Money(99_900),
            new Money(900),
            EIGHTEEN,
            new Money(83_898),
            new Money(7_551),
            new Money(7_551),
            Money.ZERO);

    assertThat(line.net()).isEqualTo(new Money(99_000));
    assertThat(line.tax()).isEqualTo(new Money(15_102));
  }

  @Test
  void refusesALineWhosePartsDoNotAddUp() {
    assertThatThrownBy(
            () ->
                new TaxedLine(
                    new Money(99_900),
                    Money.ZERO,
                    EIGHTEEN,
                    new Money(84_661),
                    new Money(7_620),
                    new Money(7_620),
                    Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("99901")
        .hasMessageContaining("99900");
  }

  @Test
  void refusesALineWithBothKindsOfGst() {
    assertThatThrownBy(
            () ->
                new TaxedLine(
                    new Money(99_900),
                    Money.ZERO,
                    EIGHTEEN,
                    new Money(84_661),
                    new Money(7_620),
                    Money.ZERO,
                    new Money(7_619)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("never both");
  }

  @Test
  void refusesADiscountLargerThanTheLine() {
    assertThatThrownBy(
            () ->
                new TaxedLine(
                    new Money(100),
                    new Money(101),
                    EIGHTEEN,
                    Money.ZERO,
                    Money.ZERO,
                    Money.ZERO,
                    Money.ZERO))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("101");
  }

  @Test
  void refusesALineWithoutItsParts() {
    assertThatThrownBy(
            () ->
                new TaxedLine(
                    new Money(100), Money.ZERO, EIGHTEEN, null, Money.ZERO, Money.ZERO, Money.ZERO))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void anOrderRefusesALineOfTheOtherKindOfSale() {
    TaxedLine inside = TaxEngine.line(new Money(99_900), EIGHTEEN, Supply.WITHIN_STATE);
    TaxedLine outside = TaxEngine.line(new Money(99_900), EIGHTEEN, Supply.BETWEEN_STATES);

    assertThatThrownBy(() -> new TaxedOrder(Supply.BETWEEN_STATES, List.of(outside, inside)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("BETWEEN_STATES");
    assertThatThrownBy(() -> new TaxedOrder(Supply.WITHIN_STATE, List.of(inside, outside)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("WITHIN_STATE");
  }

  @Test
  void aLineWithoutTaxFitsEitherKindOfSale() {
    TaxedLine free = TaxEngine.line(new Money(99_900), new GstRate(0), Supply.WITHIN_STATE);

    assertThat(new TaxedOrder(Supply.BETWEEN_STATES, List.of(free)).net())
        .isEqualTo(new Money(99_900));
    assertThat(new TaxedOrder(Supply.WITHIN_STATE, List.of(free)).net())
        .isEqualTo(new Money(99_900));
  }

  @Test
  void anOrderKeepsItsOwnCopyOfTheLines() {
    List<TaxedLine> lines = new ArrayList<>();
    lines.add(TaxEngine.line(new Money(99_900), EIGHTEEN, Supply.WITHIN_STATE));
    TaxedOrder order = new TaxedOrder(Supply.WITHIN_STATE, lines);

    lines.add(TaxEngine.line(new Money(100), EIGHTEEN, Supply.WITHIN_STATE));

    assertThat(order.lines()).hasSize(1);
    assertThat(order.net()).isEqualTo(new Money(99_900));
  }
}
