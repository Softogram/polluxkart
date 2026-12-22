package com.polluxkart.promotion.api;

import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * What other services may ask promotion about coupons.
 *
 * <p>The checkout quote asks {@link #check} whether a shopper may use a code now, and works out its discount from the
 * terms with {@link CouponTerms#discountOn}. Placing an order takes a use with {@link #redeem} before the order is
 * saved, under the coupon's lock, so that many shoppers at once never take more uses than a limit allows. The order
 * service then says what became of the order: {@link #use} once it is saved, {@link #release} when it failed or was
 * cancelled. A use that stays held past its hold, because the order never came, is given back by the sweeper.
 */
public interface PromotionApi {

  /** How long a use stays held for an order that is being placed, before the sweeper may give it back. */
  int HOLD_MINUTES = 30;

  /**
   * Whether the shopper may use the code now, and if so its terms. It writes nothing. A code in other letters, or
   * with spaces, is the same code.
   *
   * @param placing the order being placed, whose own held use does not count against it: a repeat that takes over a
   *     run that died after {@link #redeem} would otherwise be refused the use that it holds. Null for a quote
   */
  CouponCheck check(UserId shopper, String typed, @Nullable OrderId placing);

  /**
   * Takes a use of the coupon for an order, held until {@link #use} or {@link #release}. It checks everything again
   * under the coupon's lock, and the discount too: a coupon whose terms changed since the quote is refused as {@link
   * RedemptionOutcome#CHANGED}. Asked again for the same order, it takes nothing a second time and answers as before.
   */
  Redemption redeem(RedeemCoupon command);

  /** The order is saved: its held use counts for good. Asked again, it changes nothing. */
  RedemptionStatus use(OrderId order);

  /** The order failed or was cancelled: its use goes back to the coupon. Asked again, it changes nothing. */
  RedemptionStatus release(OrderId order);

  /** A code as the shop keeps it: without spaces, in capitals, whatever a shopper typed. */
  static String tidy(String typed) {
    return typed.replaceAll("\\s+", "").toUpperCase(Locale.ROOT);
  }
}
