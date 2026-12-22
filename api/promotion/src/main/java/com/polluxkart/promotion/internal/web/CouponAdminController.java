package com.polluxkart.promotion.internal.web;

import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.promotion.internal.Coupon;
import com.polluxkart.promotion.internal.CouponAdmin;
import com.polluxkart.promotion.internal.CouponDraft;
import com.polluxkart.promotion.internal.CouponStanding;
import com.polluxkart.promotion.internal.CouponStatus;
import com.polluxkart.shared.UserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Where admins keep the coupons that shoppers type in at checkout. A change names the version that it begins with.
 * There is no delete: a coupon is paused instead, and orders that used it keep it.
 */
@RestController
@RequestMapping("/api/v1/admin/promotions/coupons")
class CouponAdminController {

  private final CouponAdmin coupons;

  CouponAdminController(CouponAdmin coupons) {
    this.coupons = coupons;
  }

  /** Every coupon, the newest first, with its uses. */
  @GetMapping
  ListView readCoupons() {
    return new ListView(coupons.all().stream().map(View::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  Added addCoupon(@AuthenticationPrincipal UserId admin, @Valid @RequestBody NewCoupon form) {
    return new Added(coupons.add(admin, form.code(), form.draft()));
  }

  @GetMapping("/{id}")
  View readCoupon(@PathVariable UUID id) {
    return View.of(coupons.read(id));
  }

  /** Everything but its code and its status. */
  @PutMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCoupon(
      @AuthenticationPrincipal UserId admin,
      @PathVariable UUID id,
      @RequestParam long version,
      @Valid @RequestBody Terms form) {
    coupons.change(admin, id, version, form.draft());
  }

  /** Pauses a coupon, or lets checkout take it again. */
  @PutMapping("/{id}/status")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  void changeCouponStatus(
      @AuthenticationPrincipal UserId admin, @PathVariable UUID id, @Valid @RequestBody StatusForm form) {
    coupons.changeStatus(admin, id, form.status());
  }

  record ListView(List<View> items) {}

  record Added(UUID id) {}

  /**
   * One coupon. Every amount is in paise, GST included. The days are days in India.
   *
   * @param code in capitals, and never changes
   * @param percent for PERCENT, null for FIXED
   * @param amountPaise for FIXED, null for PERCENT
   * @param minimumOrderPaise the goods of an order must come to this much or more. Null for no minimum
   * @param maximumDiscountPaise the most that a PERCENT coupon takes off one order. Null for no such limit
   * @param startsOn the first day on which it can be used
   * @param endsOn the last day on which it can be used. Null for no end
   * @param totalLimit how many orders may use it at all. Null for no limit
   * @param perShopperLimit how many orders of one shopper may use it
   * @param uses held for orders being placed, or used by orders
   * @param standing where it stands today
   */
  record View(
      UUID id,
      long version,
      String code,
      CouponKind kind,
      @Nullable Integer percent,
      @Nullable Long amountPaise,
      @Nullable Long minimumOrderPaise,
      @Nullable Long maximumDiscountPaise,
      LocalDate startsOn,
      @Nullable LocalDate endsOn,
      @Nullable Integer totalLimit,
      int perShopperLimit,
      int uses,
      CouponStatus status,
      CouponStanding standing,
      Instant createdAt) {

    private static View of(CouponAdmin.Listed listed) {
      Coupon coupon = listed.coupon();
      CouponDraft draft = CouponAdmin.draftOf(coupon);
      return new View(
          coupon.id(),
          coupon.version(),
          coupon.code(),
          coupon.kind(),
          coupon.percent(),
          coupon.amountPaise(),
          coupon.minimumOrderPaise(),
          coupon.maximumDiscountPaise(),
          draft.startsOn(),
          draft.endsOn(),
          coupon.totalLimit(),
          coupon.perShopperLimit(),
          coupon.uses(),
          coupon.status(),
          listed.standing(),
          coupon.createdAt());
    }
  }

  /**
   * A new coupon: its code, and its terms as {@link Terms} has them.
   *
   * @param code 3 to 20 letters and digits, in any letters: the shop keeps it in capitals
   */
  record NewCoupon(
      @NotNull @Size(max = 40) String code,
      @NotNull CouponKind kind,
      @Nullable @Min(1) @Max(90) Integer percent,
      @Nullable @Min(100) @Max(10_000_000) Long amountPaise,
      @Nullable @Min(1) @Max(100_000_000) Long minimumOrderPaise,
      @Nullable @Min(100) @Max(10_000_000) Long maximumDiscountPaise,
      @NotNull LocalDate startsOn,
      @Nullable LocalDate endsOn,
      @Nullable @Min(1) @Max(1_000_000) Integer totalLimit,
      @NotNull @Min(1) @Max(100) Integer perShopperLimit) {

    CouponDraft draft() {
      return new Terms(
              kind,
              percent,
              amountPaise,
              minimumOrderPaise,
              maximumDiscountPaise,
              startsOn,
              endsOn,
              totalLimit,
              perShopperLimit)
          .draft();
    }
  }

  /**
   * What a coupon takes off, from which order, when and how often. Every amount is in paise, GST included.
   *
   * @param percent from 1 to 90, only for PERCENT
   * @param amountPaise from 1 rupee to 1 lakh, only for FIXED
   * @param maximumDiscountPaise only for PERCENT, and may be left out
   * @param endsOn the last day, on or after the first. Null for no end
   * @param totalLimit null for no limit
   */
  record Terms(
      @NotNull CouponKind kind,
      @Nullable @Min(1) @Max(90) Integer percent,
      @Nullable @Min(100) @Max(10_000_000) Long amountPaise,
      @Nullable @Min(1) @Max(100_000_000) Long minimumOrderPaise,
      @Nullable @Min(100) @Max(10_000_000) Long maximumDiscountPaise,
      @NotNull LocalDate startsOn,
      @Nullable LocalDate endsOn,
      @Nullable @Min(1) @Max(1_000_000) Integer totalLimit,
      @NotNull @Min(1) @Max(100) Integer perShopperLimit) {

    CouponDraft draft() {
      return new CouponDraft(
          kind,
          percent,
          amountPaise,
          minimumOrderPaise,
          maximumDiscountPaise,
          startsOn,
          endsOn,
          totalLimit,
          perShopperLimit);
    }
  }

  record StatusForm(@NotNull CouponStatus status) {}
}
