package com.polluxkart.promotion.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * The answer to {@link PromotionApi#redeem}.
 *
 * @param refusal why the coupon cannot be used, exactly when it was {@link RedemptionOutcome#REFUSED}
 */
public record Redemption(RedemptionOutcome outcome, @Nullable CouponOutcome refusal) {

  public Redemption {
    Objects.requireNonNull(outcome, "outcome");
    if ((outcome == RedemptionOutcome.REFUSED) != (refusal != null)) {
      throw new IllegalArgumentException("a refusal says why, and nothing else does");
    }
    if (refusal == CouponOutcome.APPLIES) {
      throw new IllegalArgumentException("a coupon that applies is no refusal");
    }
  }

  public static Redemption of(RedemptionOutcome outcome) {
    return new Redemption(outcome, null);
  }

  public static Redemption refused(CouponOutcome why) {
    return new Redemption(RedemptionOutcome.REFUSED, why);
  }
}
