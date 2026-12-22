package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.internal.persistence.Redemptions;
import java.time.Clock;
import java.time.Duration;

/** The real sweeper of coupons, run once as if this much more time had gone by. */
public final class CouponSweeper {

  private CouponSweeper() {}

  /** Returns how many uses it gave back. */
  public static int runLater(Redemptions redemptions, Duration later) {
    return new HeldUseExpiry(redemptions, Clock.offset(Clock.systemUTC(), later)).run();
  }
}
