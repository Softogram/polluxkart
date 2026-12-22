package com.polluxkart.promotion.api;

import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Whether a shopper may use a code now.
 *
 * @param code as the shop keeps it, in capitals and without spaces, also when no coupon has it
 * @param terms what it takes off, exactly when it {@link CouponOutcome#APPLIES}
 */
public record CouponCheck(String code, CouponOutcome outcome, @Nullable CouponTerms terms) {

  public CouponCheck {
    Objects.requireNonNull(code, "code");
    Objects.requireNonNull(outcome, "outcome");
    if ((outcome == CouponOutcome.APPLIES) != (terms != null)) {
      throw new IllegalArgumentException("a coupon has its terms exactly when it applies");
    }
  }

  public static CouponCheck applies(String code, CouponTerms terms) {
    return new CouponCheck(code, CouponOutcome.APPLIES, terms);
  }

  public static CouponCheck refused(String code, CouponOutcome why) {
    return new CouponCheck(code, why, null);
  }
}
