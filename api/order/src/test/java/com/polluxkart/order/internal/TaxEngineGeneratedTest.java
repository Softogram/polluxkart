package com.polluxkart.order.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.shared.Money;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * The rules of the engine over many generated inputs, from a fixed seed so that every run checks the same
 * numbers. The engine works in whole numbers. The test works its answers out another way, with Java's
 * exact decimals and big integers, so a mistake in the engine cannot hide in the test as well.
 */
class TaxEngineGeneratedTest {

  private static final long SEED = 130;

  @Test
  void everyRateRoundsToTheNearestPaisaAndAddsUpToThePrice() {
    SplittableRandom random = new SplittableRandom(SEED);
    int checked = 0;
    for (int rate = 0; rate <= GstRate.HIGHEST; rate++) {
      List<Long> amounts = new ArrayList<>();
      for (long small = 0; small <= 30; small++) {
        amounts.add(small);
      }
      for (int i = 0; i < 30; i++) {
        amounts.add(random.nextLong(1, 10_000_000L)); // up to Rs 1 lakh
      }
      for (int i = 0; i < 10; i++) {
        amounts.add(random.nextLong(1, 1_000_000_000_000L)); // up to Rs 1,000 crore
      }
      for (long amount : amounts) {
        check(amount, rate);
        checked++;
      }
    }
    assertThat(checked).isEqualTo(4001 * 71);
  }

  private static void check(long amount, int rate) {
    GstRate gstRate = new GstRate(rate);
    TaxedLine within = TaxEngine.line(new Money(amount), gstRate, Supply.WITHIN_STATE);
    TaxedLine between = TaxEngine.line(new Money(amount), gstRate, Supply.BETWEEN_STATES);
    long nearest =
        BigDecimal.valueOf(amount)
            .multiply(BigDecimal.valueOf(10_000))
            .divide(BigDecimal.valueOf(10_000L + rate), 0, RoundingMode.HALF_UP)
            .longValueExact();
    String which = amount + " paise at " + rate + " basis points";

    assertThat(within.taxable().paise()).as("taxable value of %s", which).isEqualTo(nearest);
    assertThat(between.taxable()).as("taxable value of %s", which).isEqualTo(within.taxable());
    assertThat(within.taxable().plus(within.tax()).paise())
        .as("goods and tax of %s", which)
        .isEqualTo(amount);
    assertThat(between.taxable().plus(between.tax()).paise())
        .as("goods and tax of %s", which)
        .isEqualTo(amount);
    assertThat(within.cgst().paise() - within.sgst().paise())
        .as("CGST less SGST of %s: equal halves, or the odd paisa in CGST", which)
        .isBetween(0L, 1L);
    assertThat(within.igst()).as("IGST inside the state, %s", which).isEqualTo(Money.ZERO);
    assertThat(between.igst()).as("IGST to another state, %s", which).isEqualTo(within.tax());
    assertThat(between.cgst().plus(between.sgst()))
        .as("CGST and SGST to another state, %s", which)
        .isEqualTo(Money.ZERO);
  }

  @Test
  void everyDiscountSplitKeepsItsRules() {
    SplittableRandom random = new SplittableRandom(SEED);
    for (int round = 0; round < 20_000; round++) {
      int count = random.nextInt(1, 13);
      List<Money> lines = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        // Some lines of nothing, some of a few paise, most up to Rs 10 lakh.
        int kind = random.nextInt(10);
        long paise =
            kind == 0 ? 0 : kind == 1 ? random.nextLong(1, 10) : random.nextLong(1, 100_000_000L);
        lines.add(new Money(paise));
      }
      long whole = lines.stream().mapToLong(Money::paise).sum();
      long discount = random.nextLong(0, whole + whole / 5 + 2);

      checkSplit(new Money(discount), lines, TaxEngine.discountShares(new Money(discount), lines));
    }
  }

  private static void checkSplit(Money discount, List<Money> lines, List<Money> shares) {
    BigInteger whole =
        BigInteger.valueOf(lines.stream().mapToLong(Money::paise).sum());
    long cut = Math.min(discount.paise(), whole.longValueExact());
    String which = discount.paise() + " paise across " + lines;

    assertThat(shares).as("one share per line of %s", which).hasSameSizeAs(lines);
    assertThat(shares.stream().mapToLong(Money::paise).sum())
        .as("the shares of %s add up to the discount, cut to the lines", which)
        .isEqualTo(cut);
    if (whole.signum() == 0) {
      assertThat(shares).allSatisfy(share -> assertThat(share).isEqualTo(Money.ZERO));
      return;
    }
    BigInteger[] remainders = new BigInteger[lines.size()];
    boolean[] extra = new boolean[lines.size()];
    for (int i = 0; i < lines.size(); i++) {
      BigInteger[] exact =
          BigInteger.valueOf(cut).multiply(BigInteger.valueOf(lines.get(i).paise())).divideAndRemainder(whole);
      long floor = exact[0].longValueExact();
      long share = shares.get(i).paise();
      assertThat(share - floor)
          .as("line %d of %s is its share rounded down, or one paisa more", i + 1, which)
          .isBetween(0L, 1L);
      assertThat(shares.get(i))
          .as("line %d of %s keeps its share within the line", i + 1, which)
          .isLessThanOrEqualTo(lines.get(i));
      remainders[i] = exact[1];
      extra[i] = share > floor;
    }
    for (int i = 0; i < lines.size(); i++) {
      for (int j = 0; j < lines.size(); j++) {
        if (extra[i] && !extra[j]) {
          int compared = remainders[i].compareTo(remainders[j]);
          assertThat(compared > 0 || (compared == 0 && i < j))
              .as(
                  "line %d of %s got a left paisa before line %d, so its remainder is larger, or equal"
                      + " and it comes first",
                  i + 1, which, j + 1)
              .isTrue();
        }
      }
    }
  }

  @Test
  void everyOrderAddsUpToItsLines() {
    SplittableRandom random = new SplittableRandom(SEED);
    int[] rates = {0, 25, 300, 500, 1200, 1800, 2800, 4000};
    for (int round = 0; round < 5_000; round++) {
      int count = random.nextInt(1, 11);
      List<PricedLine> lines = new ArrayList<>();
      for (int i = 0; i < count; i++) {
        lines.add(
            new PricedLine(
                new Money(random.nextLong(1, 100_000_000L)),
                new GstRate(rates[random.nextInt(rates.length)])));
      }
      long amount = lines.stream().mapToLong(line -> line.amount().paise()).sum();
      long discount = random.nextInt(4) == 0 ? 0 : random.nextLong(0, amount + 1);
      Supply supply = random.nextBoolean() ? Supply.WITHIN_STATE : Supply.BETWEEN_STATES;

      TaxedOrder order = TaxEngine.order(lines, new Money(discount), supply);

      assertThat(order.amount().paise()).isEqualTo(amount);
      assertThat(order.discount().paise()).isEqualTo(discount);
      assertThat(order.net().paise()).isEqualTo(amount - discount);
      assertThat(order.taxable().plus(order.tax())).isEqualTo(order.net());
      assertThat(order.cgst().plus(order.sgst()).plus(order.igst())).isEqualTo(order.tax());
      for (int i = 0; i < count; i++) {
        TaxedLine taxed = order.lines().get(i);
        assertThat(taxed.amount()).isEqualTo(lines.get(i).amount());
        assertThat(taxed.rate()).isEqualTo(lines.get(i).rate());
        assertThat(taxed)
            .as("a line of an order is taxed as the same line alone, with its share")
            .isEqualTo(TaxEngine.line(taxed.amount(), taxed.discount(), taxed.rate(), supply));
      }
    }
  }
}
