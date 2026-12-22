package com.polluxkart.promotion.internal;

import static org.assertj.core.api.Assertions.assertThat;

import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponOutcome;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Whether a coupon may be used at a moment. Every moment is written out, so no test waits for a clock, and the edges
 * are midnight in India, 18:30 the day before in UTC.
 */
class CouponRulesTest {

  /** 1 December 2026, 00:00 in India. */
  private static final Instant FIRST_DAY = Instant.parse("2026-11-30T18:30:00Z");

  /** 1 January 2027, 00:00 in India: the first moment after the last day, 31 December. */
  private static final Instant AFTER_LAST_DAY = Instant.parse("2026-12-31T18:30:00Z");

  @Test
  void aCouponRunsFromMidnightOfItsFirstDayInIndiaUntilMidnightAfterItsLast() {
    Coupon december = coupon(CouponStatus.ACTIVE, null, 0, 1);

    assertThat(outcome(december, FIRST_DAY.minusNanos(1), 0)).isEqualTo(CouponOutcome.NOT_STARTED);
    assertThat(outcome(december, FIRST_DAY, 0)).isEqualTo(CouponOutcome.APPLIES);
    assertThat(outcome(december, AFTER_LAST_DAY.minusNanos(1), 0)).isEqualTo(CouponOutcome.APPLIES);
    assertThat(outcome(december, AFTER_LAST_DAY, 0)).isEqualTo(CouponOutcome.EXPIRED);
  }

  @Test
  void aCouponWithoutAnEndNeverExpires() {
    Coupon always = withEnd(coupon(CouponStatus.ACTIVE, null, 0, 1), null);

    assertThat(outcome(always, Instant.parse("2099-01-01T00:00:00Z"), 0)).isEqualTo(CouponOutcome.APPLIES);
  }

  @Test
  void theLastUseOfTheTotalLimitCanBeTakenAndNoneAfterIt() {
    assertThat(outcome(coupon(CouponStatus.ACTIVE, 5, 4, 1), FIRST_DAY, 0))
        .isEqualTo(CouponOutcome.APPLIES);
    assertThat(outcome(coupon(CouponStatus.ACTIVE, 5, 5, 1), FIRST_DAY, 0))
        .isEqualTo(CouponOutcome.USED_UP);
    assertThat(outcome(coupon(CouponStatus.ACTIVE, null, 1_000_000, 1), FIRST_DAY, 0))
        .as("no total limit")
        .isEqualTo(CouponOutcome.APPLIES);
  }

  @Test
  void aShopperUsesItAsOftenAsTheirLimitAndNoMore() {
    Coupon twice = coupon(CouponStatus.ACTIVE, null, 0, 2);

    assertThat(outcome(twice, FIRST_DAY, 1)).isEqualTo(CouponOutcome.APPLIES);
    assertThat(outcome(twice, FIRST_DAY, 2)).isEqualTo(CouponOutcome.ALREADY_USED);
  }

  /** When several rules fail, the shopper reads the first: a paused coupon says paused, whatever else holds. */
  @Test
  void theFirstRuleThatFailsIsTheReason() {
    Coupon everythingWrong = coupon(CouponStatus.PAUSED, 1, 1, 1);

    assertThat(outcome(everythingWrong, AFTER_LAST_DAY, 1)).isEqualTo(CouponOutcome.PAUSED);
    assertThat(outcome(coupon(CouponStatus.ACTIVE, 1, 1, 1), FIRST_DAY.minusSeconds(1), 1))
        .isEqualTo(CouponOutcome.NOT_STARTED);
    assertThat(outcome(coupon(CouponStatus.ACTIVE, 1, 1, 1), AFTER_LAST_DAY, 1))
        .isEqualTo(CouponOutcome.EXPIRED);
    assertThat(outcome(coupon(CouponStatus.ACTIVE, 1, 1, 1), FIRST_DAY, 1))
        .isEqualTo(CouponOutcome.USED_UP);
  }

  @Test
  void adminsSeeWhereACouponStandsForAShopperWhoNeverUsedIt() {
    assertThat(CouponRules.standing(coupon(CouponStatus.ACTIVE, 5, 0, 1), FIRST_DAY))
        .isEqualTo(CouponStanding.RUNNING);
    assertThat(CouponRules.standing(coupon(CouponStatus.PAUSED, 5, 0, 1), FIRST_DAY))
        .isEqualTo(CouponStanding.PAUSED);
    assertThat(CouponRules.standing(coupon(CouponStatus.ACTIVE, 5, 0, 1), FIRST_DAY.minusSeconds(1)))
        .isEqualTo(CouponStanding.NOT_STARTED);
    assertThat(CouponRules.standing(coupon(CouponStatus.ACTIVE, 5, 0, 1), AFTER_LAST_DAY))
        .isEqualTo(CouponStanding.ENDED);
    assertThat(CouponRules.standing(coupon(CouponStatus.ACTIVE, 5, 5, 1), FIRST_DAY))
        .isEqualTo(CouponStanding.USED_UP);
  }

  @Test
  void theDaysOfAFormAreTheMomentsOfTheCouponAndBack() {
    var draft =
        new CouponDraft(
            CouponKind.PERCENT,
            10,
            null,
            null,
            null,
            LocalDate.of(2026, 12, 1),
            LocalDate.of(2026, 12, 31),
            null,
            1);

    assertThat(draft.startsAt()).isEqualTo(FIRST_DAY);
    assertThat(draft.endsAt()).isEqualTo(AFTER_LAST_DAY);
    assertThat(CouponDraft.dayOf(FIRST_DAY)).isEqualTo(LocalDate.of(2026, 12, 1));
    assertThat(CouponDraft.lastDayBefore(AFTER_LAST_DAY)).isEqualTo(LocalDate.of(2026, 12, 31));
    assertThat(CouponDraft.lastDayBefore(null)).isNull();
  }

  /**
   * A use that the order being placed holds already, from a run that died, is left out: a repeat takes it over, and
   * must not be refused the last use, which it holds itself.
   */
  @Test
  void theUsesThatCountAreTheOnesGiven() {
    Coupon lastOneHeld = coupon(CouponStatus.ACTIVE, 5, 5, 1);

    assertThat(CouponRules.outcome(lastOneHeld, FIRST_DAY, 5, 1)).isEqualTo(CouponOutcome.USED_UP);
    assertThat(CouponRules.outcome(lastOneHeld, FIRST_DAY, 4, 0)).isEqualTo(CouponOutcome.APPLIES);
  }

  /** With the coupon's own count of uses. */
  private static CouponOutcome outcome(Coupon coupon, Instant now, int theirUses) {
    return CouponRules.outcome(coupon, now, coupon.uses(), theirUses);
  }

  private static Coupon coupon(CouponStatus status, @Nullable Integer totalLimit, int uses, int perShopper) {
    return new Coupon(
        UUID.randomUUID(),
        0,
        "SAVE10",
        CouponKind.PERCENT,
        10,
        null,
        null,
        null,
        FIRST_DAY,
        AFTER_LAST_DAY,
        totalLimit,
        perShopper,
        uses,
        status,
        FIRST_DAY);
  }

  private static Coupon withEnd(Coupon coupon, @Nullable Instant end) {
    return new Coupon(
        coupon.id(),
        coupon.version(),
        coupon.code(),
        coupon.kind(),
        coupon.percent(),
        coupon.amountPaise(),
        coupon.minimumOrderPaise(),
        coupon.maximumDiscountPaise(),
        coupon.startsAt(),
        end,
        coupon.totalLimit(),
        coupon.perShopperLimit(),
        coupon.uses(),
        coupon.status(),
        coupon.createdAt());
  }
}
