package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.api.CouponOutcome;
import java.time.Instant;

/**
 * Whether a shopper may use a coupon at a moment, with no database and no clock, so that each rule is tested with
 * plain values. The quote and the redemption both ask it, the second under the coupon's lock.
 */
final class CouponRules {

  private CouponRules() {}

  /**
   * The first rule that does not hold, in a fixed order, or {@link CouponOutcome#APPLIES}. The minimum order is not
   * here: it depends on the goods, which {@code CouponTerms.reaches} checks.
   *
   * @param uses the coupon's uses that count against it: held or used, never given back
   * @param theirUses those of the shopper
   */
  static CouponOutcome outcome(Coupon coupon, Instant now, int uses, int theirUses) {
    if (coupon.status() == CouponStatus.PAUSED) {
      return CouponOutcome.PAUSED;
    }
    if (now.isBefore(coupon.startsAt())) {
      return CouponOutcome.NOT_STARTED;
    }
    if (coupon.endsAt() != null && !now.isBefore(coupon.endsAt())) {
      return CouponOutcome.EXPIRED;
    }
    if (coupon.totalLimit() != null && uses >= coupon.totalLimit()) {
      return CouponOutcome.USED_UP;
    }
    if (theirUses >= coupon.perShopperLimit()) {
      return CouponOutcome.ALREADY_USED;
    }
    return CouponOutcome.APPLIES;
  }

  /** Where a coupon stands for admins, by the same rules as for a shopper who never used it. */
  static CouponStanding standing(Coupon coupon, Instant now) {
    return switch (outcome(coupon, now, coupon.uses(), 0)) {
      case PAUSED -> CouponStanding.PAUSED;
      case NOT_STARTED -> CouponStanding.NOT_STARTED;
      case EXPIRED -> CouponStanding.ENDED;
      case USED_UP -> CouponStanding.USED_UP;
      // A shopper limit of at least one lets a shopper who never used it use it.
      default -> CouponStanding.RUNNING;
    };
  }
}
