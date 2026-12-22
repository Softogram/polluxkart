package com.polluxkart.promotion.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.shared.Money;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What a coupon takes off: worked out here only, to the paisa, and never so much that a total falls below Rs 1. */
class CouponTermsTest {

  /** A share is rounded down, so the shop never gives a paisa more than the percent says. */
  @ParameterizedTest
  @CsvSource({
    // goods, percent, discount
    "99900, 10, 9990",
    "99999, 10, 9999",
    "33333, 15, 4999",
    "101, 90, 1",
    "100, 50, 0",
    "11899900, 90, 10709910"
  })
  void aPercentIsAShareOfTheGoodsRoundedDown(long goods, int percent, long discount) {
    var terms = new CouponTerms(CouponKind.PERCENT, percent, null, null, null);

    assertThat(terms.discountOn(new Money(goods))).isEqualTo(new Money(discount));
  }

  @Test
  void aPercentNeverTakesOffMoreThanItsMaximum() {
    var upTo500 = new CouponTerms(CouponKind.PERCENT, 20, null, null, new Money(50_000));

    assertThat(upTo500.discountOn(new Money(249_900))).isEqualTo(new Money(49_980));
    assertThat(upTo500.discountOn(new Money(250_000))).isEqualTo(new Money(50_000));
    assertThat(upTo500.discountOn(new Money(5_900_000))).isEqualTo(new Money(50_000));
  }

  /** A fixed amount is the same on every order that it fits, and leaves one rupee of smaller goods to pay. */
  @ParameterizedTest
  @CsvSource({"5900000, 50000", "50100, 50000", "50000, 49900", "100, 0", "1, 0"})
  void aFixedAmountLeavesOneRupeeOfTheGoods(long goods, long discount) {
    var fiveHundred = new CouponTerms(CouponKind.FIXED, null, new Money(50_000), null, null);

    assertThat(fiveHundred.discountOn(new Money(goods))).isEqualTo(new Money(discount));
  }

  @Test
  void nothingIsTakenOffNothing() {
    assertThat(new CouponTerms(CouponKind.PERCENT, 50, null, null, null).discountOn(Money.ZERO)).isEqualTo(Money.ZERO);
    assertThat(new CouponTerms(CouponKind.FIXED, null, new Money(100), null, null).discountOn(Money.ZERO))
        .isEqualTo(Money.ZERO);
  }

  @Test
  void theGoodsReachTheMinimumAtExactlyItsValue() {
    var from1000 = new CouponTerms(CouponKind.FIXED, null, new Money(10_000), new Money(100_000), null);
    var noMinimum = new CouponTerms(CouponKind.FIXED, null, new Money(10_000), null, null);

    assertThat(from1000.reaches(new Money(100_000))).isTrue();
    assertThat(from1000.reaches(new Money(99_999))).isFalse();
    assertThat(noMinimum.reaches(Money.ZERO)).isTrue();
  }

  @Test
  void aValueThatDoesNotFitItsKindIsRefused() {
    assertThatThrownBy(() -> new CouponTerms(CouponKind.PERCENT, null, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.PERCENT, 0, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.PERCENT, 91, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.PERCENT, 10, new Money(100), null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.FIXED, null, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.FIXED, null, Money.ZERO, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.FIXED, 10, new Money(100), null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponTerms(CouponKind.FIXED, null, new Money(100), null, new Money(100)))
        .as("a fixed amount is its own maximum")
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** The code that a shopper types is the code that the shop keeps, whatever its letters and spaces. */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {"save10|SAVE10", " Save 10 |SAVE10", "s a v e\t1 0|SAVE10", "DIWALI2026|DIWALI2026"})
  void aTypedCodeIsKeptInCapitalsWithoutSpaces(String typed, String kept) {
    assertThat(PromotionApi.tidy(typed)).isEqualTo(kept);
  }

  @Test
  void aCheckHasTermsExactlyWhenTheCouponApplies() {
    var terms = new CouponTerms(CouponKind.PERCENT, 10, null, null, null);

    assertThat(CouponCheck.applies("SAVE10", terms).terms()).isEqualTo(terms);
    assertThatThrownBy(() -> new CouponCheck("SAVE10", CouponOutcome.APPLIES, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CouponCheck("SAVE10", CouponOutcome.EXPIRED, terms))
        .as("a refused coupon tells nothing of what it takes off")
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aRedemptionHasAReasonExactlyWhenItIsRefused() {
    assertThat(Redemption.refused(CouponOutcome.USED_UP).refusal()).isEqualTo(CouponOutcome.USED_UP);
    assertThatThrownBy(() -> new Redemption(RedemptionOutcome.REFUSED, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Redemption(RedemptionOutcome.REDEEMED, CouponOutcome.USED_UP))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Redemption.refused(CouponOutcome.APPLIES)).isInstanceOf(IllegalArgumentException.class);
  }
}
