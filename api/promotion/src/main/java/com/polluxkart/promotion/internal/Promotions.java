package com.polluxkart.promotion.internal;

import com.polluxkart.promotion.api.CouponCheck;
import com.polluxkart.promotion.api.CouponOutcome;
import com.polluxkart.promotion.api.CouponTerms;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.api.RedeemCoupon;
import com.polluxkart.promotion.api.Redemption;
import com.polluxkart.promotion.api.RedemptionOutcome;
import com.polluxkart.promotion.api.RedemptionStatus;
import com.polluxkart.promotion.internal.persistence.Coupons;
import com.polluxkart.promotion.internal.persistence.Redemptions;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What other services may ask promotion. Each change is one transaction of its own, because no service may call
 * another inside one.
 */
@Service
class Promotions implements PromotionApi {

  /** What a code may be, as the table's rule says too. Anything else is no coupon's, and needs no query. */
  static final Pattern CODE = Pattern.compile("[A-Z0-9]{3,20}");

  private final Coupons coupons;
  private final Redemptions redemptions;
  private final Clock clock;

  Promotions(Coupons coupons, Redemptions redemptions, Clock clock) {
    this.coupons = coupons;
    this.redemptions = redemptions;
    this.clock = clock;
  }

  @Override
  public CouponCheck check(UserId shopper, String typed, @Nullable OrderId placing) {
    String code = PromotionApi.tidy(typed);
    Optional<Coupon> coupon = CODE.matcher(code).matches() ? coupons.withCode(code) : Optional.empty();
    if (coupon.isEmpty()) {
      return CouponCheck.refused(code, CouponOutcome.NOT_FOUND);
    }
    // The order's own use, held by a run of its attempt that died, is the use that its redemption takes again.
    int own =
        placing == null
            ? 0
            : redemptions
                .of(placing.value())
                .filter(use -> use.couponId().equals(coupon.get().id()) && use.status() != RedemptionStatus.RELEASED)
                .map(use -> 1)
                .orElse(0);
    CouponOutcome outcome =
        CouponRules.outcome(
            coupon.get(),
            clock.instant(),
            coupon.get().uses() - own,
            redemptions.usesOf(coupon.get().id(), shopper.value()) - own);
    return outcome == CouponOutcome.APPLIES
        ? CouponCheck.applies(code, coupon.get().terms())
        : CouponCheck.refused(code, outcome);
  }

  @Override
  @Transactional
  public Redemption redeem(RedeemCoupon command) {
    String code = PromotionApi.tidy(command.code());
    // Every use of this coupon waits here for the one before it, so what is read below stays true until the end.
    Optional<Coupon> held = CODE.matcher(code).matches() ? coupons.withCodeAndHold(code) : Optional.empty();
    if (held.isEmpty()) {
      return Redemption.refused(CouponOutcome.NOT_FOUND);
    }
    Coupon coupon = held.get();
    Optional<Redemptions.Use> earlier = redemptions.of(command.order().value());
    if (earlier.isPresent()) {
      if (!earlier.get().couponId().equals(coupon.id())) {
        throw new IllegalStateException("an order takes one coupon, and this one took another before");
      }
      return Redemption.of(
          earlier.get().status() == RedemptionStatus.RELEASED
              ? RedemptionOutcome.RELEASED
              : RedemptionOutcome.REDEEMED);
    }
    Instant now = clock.instant();
    CouponOutcome outcome =
        CouponRules.outcome(
            coupon, now, coupon.uses(), redemptions.usesOf(coupon.id(), command.shopper().value()));
    if (outcome != CouponOutcome.APPLIES) {
      return Redemption.refused(outcome);
    }
    CouponTerms terms = coupon.terms();
    if (!terms.reaches(command.goods())) {
      return Redemption.refused(CouponOutcome.BELOW_MINIMUM);
    }
    if (!terms.discountOn(command.goods()).equals(command.discount())) {
      return Redemption.of(RedemptionOutcome.CHANGED);
    }
    redemptions.hold(
        command.order().value(),
        coupon.id(),
        command.shopper().value(),
        command.discount(),
        now,
        now.plus(Duration.ofMinutes(HOLD_MINUTES)));
    return Redemption.of(RedemptionOutcome.REDEEMED);
  }

  @Override
  @Transactional
  public RedemptionStatus use(OrderId order) {
    return redemptions.move(
        order.value(), List.of(RedemptionStatus.HELD), RedemptionStatus.USED, clock.instant());
  }

  @Override
  @Transactional
  public RedemptionStatus release(OrderId order) {
    return redemptions.move(
        order.value(),
        List.of(RedemptionStatus.HELD, RedemptionStatus.USED),
        RedemptionStatus.RELEASED,
        clock.instant());
  }
}
