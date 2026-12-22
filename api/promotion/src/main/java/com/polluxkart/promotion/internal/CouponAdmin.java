package com.polluxkart.promotion.internal;

import com.polluxkart.audit.api.AuditEntry.Change;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.internal.persistence.Coupons;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The coupons that admins hand out. Only admins change them, and nobody deletes one, because orders name them. */
@Service
public class CouponAdmin {

  private final Coupons coupons;
  private final PromotionLog log;
  private final Clock clock;

  CouponAdmin(Coupons coupons, PromotionLog log, Clock clock) {
    this.coupons = coupons;
    this.log = log;
    this.clock = clock;
  }

  /** A coupon with where it stands today. */
  public record Listed(Coupon coupon, CouponStanding standing) {}

  /** The newest first. */
  public List<Listed> all() {
    Instant now = clock.instant();
    return coupons.all().stream().map(coupon -> listed(coupon, now)).toList();
  }

  public Listed read(UUID id) {
    return listed(coupons.find(id).orElseThrow(() -> noCoupon(id)), clock.instant());
  }

  /**
   * @param typed the code as the admin typed it: spaces go, and small letters become capitals
   * @throws ServiceException {@code coupon_code_invalid} or {@code coupon_exists}
   */
  @Transactional
  public UUID add(UserId admin, String typed, CouponDraft draft) {
    String code = PromotionApi.tidy(typed);
    if (!Promotions.CODE.matcher(code).matches()) {
      throw new ServiceException(PromotionErrorCode.COUPON_CODE_INVALID, "a code of " + code.length() + " signs");
    }
    UUID id =
        coupons
            .add(code, draft, clock.instant())
            .orElseThrow(
                () -> new ServiceException(PromotionErrorCode.COUPON_EXISTS, "another coupon has the code"));
    var changes = new ArrayList<Change>();
    changes.add(new Change(AuditedField.COUPON_CODE, null, code));
    changes.addAll(changesOf(null, draft));
    log.write(admin, AuditedAction.COUPON_ADDED, id, changes);
    return id;
  }

  /**
   * Its code, its status and its uses stay. A change that changes nothing leaves no trace.
   *
   * @throws ServiceException {@code coupon_limit_below_uses} for a total limit below the uses that are taken
   */
  @Transactional
  public void change(UserId admin, UUID id, long version, CouponDraft draft) {
    Coupon before = coupons.findAndHold(id).orElseThrow(() -> noCoupon(id));
    if (version != before.version()) {
      throw new OptimisticLockingFailureException(
          "the form shows version " + version + ", and the newest is " + before.version());
    }
    List<Change> changes = changesOf(CouponDraft.of(before), draft);
    if (changes.isEmpty()) {
      return;
    }
    // Our own rule before the database's, which says only that a rule broke.
    if (draft.totalLimit() != null && draft.totalLimit() < before.uses()) {
      throw new ServiceException(
          PromotionErrorCode.COUPON_LIMIT_BELOW_USES,
          "a limit of " + draft.totalLimit() + " below " + before.uses() + " uses");
    }
    coupons.change(id, draft);
    log.write(admin, AuditedAction.COUPON_CHANGED, id, changes);
  }

  /**
   * Pauses a coupon or lets checkout take it again. It does not count up the version, so a form that another admin
   * has open still saves, and that form does not hold the status.
   */
  @Transactional
  public void changeStatus(UserId admin, UUID id, CouponStatus status) {
    Coupon before = coupons.findAndHold(id).orElseThrow(() -> noCoupon(id));
    if (before.status() == status) {
      return;
    }
    coupons.changeStatus(id, status);
    log.write(
        admin,
        status == CouponStatus.PAUSED ? AuditedAction.COUPON_PAUSED : AuditedAction.COUPON_RESUMED,
        id,
        List.of(new Change(AuditedField.COUPON_STATUS, before.status().name(), status.name())));
  }

  /** What the form of a coupon shows: its days in India. */
  public static CouponDraft draftOf(Coupon coupon) {
    return CouponDraft.of(coupon);
  }

  private static Listed listed(Coupon coupon, Instant now) {
    return new Listed(coupon, CouponRules.standing(coupon, now));
  }

  /** Each field that differs, in the order of the form. Every field of a new coupon that has a value. */
  static List<Change> changesOf(@Nullable CouponDraft before, CouponDraft after) {
    var changes = new ArrayList<Change>();
    compare(changes, AuditedField.COUPON_KIND, before == null ? null : before.kind(), after.kind());
    compare(changes, AuditedField.COUPON_PERCENT, before == null ? null : before.percent(), after.percent());
    compare(
        changes, AuditedField.COUPON_AMOUNT_PAISE, before == null ? null : before.amountPaise(), after.amountPaise());
    compare(
        changes,
        AuditedField.COUPON_MINIMUM_ORDER_PAISE,
        before == null ? null : before.minimumOrderPaise(),
        after.minimumOrderPaise());
    compare(
        changes,
        AuditedField.COUPON_MAXIMUM_DISCOUNT_PAISE,
        before == null ? null : before.maximumDiscountPaise(),
        after.maximumDiscountPaise());
    compare(changes, AuditedField.COUPON_STARTS_ON, before == null ? null : before.startsOn(), after.startsOn());
    compare(changes, AuditedField.COUPON_ENDS_ON, before == null ? null : before.endsOn(), after.endsOn());
    compare(
        changes, AuditedField.COUPON_TOTAL_LIMIT, before == null ? null : before.totalLimit(), after.totalLimit());
    compare(
        changes,
        AuditedField.COUPON_PER_SHOPPER_LIMIT,
        before == null ? null : before.perShopperLimit(),
        after.perShopperLimit());
    return changes;
  }

  private static void compare(
      List<Change> changes, AuditedField field, @Nullable Object before, @Nullable Object after) {
    if (!Objects.equals(before, after)) {
      changes.add(new Change(field, textOf(before), textOf(after)));
    }
  }

  private static @Nullable String textOf(@Nullable Object value) {
    return value == null ? null : value.toString();
  }

  private static ServiceException noCoupon(UUID id) {
    return new ServiceException(PromotionErrorCode.COUPON_NOT_FOUND, "there is no coupon " + id);
  }
}
