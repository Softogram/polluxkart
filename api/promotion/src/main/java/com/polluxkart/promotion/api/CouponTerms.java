package com.polluxkart.promotion.api;

import com.polluxkart.shared.Money;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * What a coupon takes off, and from which order. Every amount is in paise, GST included, as the shopper pays it.
 *
 * <p>The discount is worked out here and nowhere else, from the goods of the order alone, never from the delivery
 * fee (delegated choice, 2026-12-22, docs/platform/decisions.md, "Coupons"). The quote and the redemption both ask
 * {@link #discountOn}, so they cannot differ for the same goods.
 *
 * @param percent the share of the goods for {@link CouponKind#PERCENT}, from 1 to 90. Null for a fixed one
 * @param amount what {@link CouponKind#FIXED} takes off. Null for a percent one
 * @param minimumOrder the goods must come to this much or more. Null for no minimum
 * @param maximumDiscount the most that a percent coupon takes off one order. Null for no such limit, and always for a
 *     fixed one
 */
public record CouponTerms(
    CouponKind kind,
    @Nullable Integer percent,
    @Nullable Money amount,
    @Nullable Money minimumOrder,
    @Nullable Money maximumDiscount) {

  /**
   * What every order still pays for its goods, however large the coupon: Razorpay takes no payment below one rupee
   * (delegated choice, 2026-12-22).
   */
  public static final Money LEAST_TO_PAY = new Money(100);

  public CouponTerms {
    Objects.requireNonNull(kind, "kind");
    boolean fits =
        switch (kind) {
          case PERCENT -> percent != null && percent >= 1 && percent <= 90 && amount == null;
          case FIXED ->
              amount != null && amount.paise() > 0 && percent == null && maximumDiscount == null;
        };
    if (!fits) {
      throw new IllegalArgumentException(
          "a percent coupon has a percent from 1 to 90, a fixed one an amount and no maximum");
    }
  }

  /** The goods come to the minimum order, or there is none. */
  public boolean reaches(Money goods) {
    return minimumOrder == null || goods.compareTo(minimumOrder) >= 0;
  }

  /**
   * What the coupon takes off these goods: a share rounded down to the paisa, or the amount, never more than the
   * maximum discount, and never so much that the goods cost less than {@link #LEAST_TO_PAY}.
   */
  public Money discountOn(Money goods) {
    Objects.requireNonNull(goods, "goods");
    long off =
        switch (kind) {
          case PERCENT -> Math.multiplyExact(goods.paise(), (long) Objects.requireNonNull(percent)) / 100;
          case FIXED -> Objects.requireNonNull(amount).paise();
        };
    if (maximumDiscount != null) {
      off = Math.min(off, maximumDiscount.paise());
    }
    return new Money(Math.max(0, Math.min(off, goods.paise() - LEAST_TO_PAY.paise())));
  }
}
