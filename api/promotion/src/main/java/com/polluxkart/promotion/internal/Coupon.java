package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.shared.Money;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One coupon as the shop keeps it. Every amount is in paise, GST included.
 *
 * @param code in capitals, and never changes
 * @param endsAt the first moment at which it can no longer be used. Null for no end
 * @param totalLimit how many orders may use it at all. Null for no limit
 * @param uses held for orders being placed, or used by orders, never given back ones
 */
public record Coupon(
    UUID id,
    long version,
    String code,
    CouponKind kind,
    @Nullable Integer percent,
    @Nullable Long amountPaise,
    @Nullable Long minimumOrderPaise,
    @Nullable Long maximumDiscountPaise,
    Instant startsAt,
    @Nullable Instant endsAt,
    @Nullable Integer totalLimit,
    int perShopperLimit,
    int uses,
    CouponStatus status,
    Instant createdAt) {

  public CouponTerms terms() {
    return new CouponTerms(
        kind, percent, moneyOf(amountPaise), moneyOf(minimumOrderPaise), moneyOf(maximumDiscountPaise));
  }

  private static @Nullable Money moneyOf(@Nullable Long paise) {
    return paise == null ? null : new Money(paise);
  }
}
