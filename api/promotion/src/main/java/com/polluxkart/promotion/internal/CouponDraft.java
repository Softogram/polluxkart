package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.ServiceException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What an admin chooses for a coupon, besides its code. The days are days in India: a coupon starts at midnight of
 * its first day there, and ends at midnight after its last one.
 *
 * @param endsOn the last day on which it can be used. Null for no end
 * @param totalLimit how many orders may use it at all. Null for no limit
 */
public record CouponDraft(
    CouponKind kind,
    @Nullable Integer percent,
    @Nullable Long amountPaise,
    @Nullable Long minimumOrderPaise,
    @Nullable Long maximumDiscountPaise,
    LocalDate startsOn,
    @Nullable LocalDate endsOn,
    @Nullable Integer totalLimit,
    int perShopperLimit) {

  /** Where the days of a coupon begin and end. */
  public static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

  /**
   * Refuses what the form's own limits cannot see: a value that does not fit the kind, and an end before the start.
   * The ranges of each number are the form's, and the database's too.
   */
  public CouponDraft {
    Objects.requireNonNull(kind, "kind");
    Objects.requireNonNull(startsOn, "startsOn");
    try {
      new CouponTerms(kind, percent, moneyOf(amountPaise), moneyOf(minimumOrderPaise), moneyOf(maximumDiscountPaise));
    } catch (IllegalArgumentException wrong) {
      throw new ServiceException(PromotionErrorCode.COUPON_VALUE_INVALID, wrong.getMessage(), wrong);
    }
    if (endsOn != null && endsOn.isBefore(startsOn)) {
      throw new ServiceException(
          PromotionErrorCode.COUPON_DATES_INVALID, "a coupon ends on " + endsOn + ", before " + startsOn);
    }
  }

  /** The draft of a coupon as it is, to compare a form with. */
  static CouponDraft of(Coupon coupon) {
    return new CouponDraft(
        coupon.kind(),
        coupon.percent(),
        coupon.amountPaise(),
        coupon.minimumOrderPaise(),
        coupon.maximumDiscountPaise(),
        dayOf(coupon.startsAt()),
        lastDayBefore(coupon.endsAt()),
        coupon.totalLimit(),
        coupon.perShopperLimit());
  }

  public Instant startsAt() {
    return startsOn.atStartOfDay(INDIA).toInstant();
  }

  public @Nullable Instant endsAt() {
    return endsOn == null ? null : endsOn.plusDays(1).atStartOfDay(INDIA).toInstant();
  }

  static LocalDate dayOf(Instant moment) {
    return LocalDate.ofInstant(moment, INDIA);
  }

  /** The last day on which a coupon that ends at this moment can be used. */
  static @Nullable LocalDate lastDayBefore(@Nullable Instant end) {
    return end == null ? null : dayOf(end.minusNanos(1));
  }

  private static @Nullable Money moneyOf(@Nullable Long paise) {
    return paise == null ? null : new Money(paise);
  }
}
