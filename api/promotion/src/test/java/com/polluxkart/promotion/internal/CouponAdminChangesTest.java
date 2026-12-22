package com.polluxkart.promotion.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.promotion.api.CouponKind;
import com.polluxkart.shared.ServiceException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** What an admin may type, and the trace that a change leaves: each field that changed, and nothing else. */
class CouponAdminChangesTest {

  private static final LocalDate START = LocalDate.of(2026, 12, 1);

  @Test
  void aValueThatDoesNotFitItsKindIsCouponValueInvalid() {
    assertThatThrownBy(() -> new CouponDraft(CouponKind.FIXED, 10, null, null, null, START, null, null, 1))
        .isInstanceOfSatisfying(
            ServiceException.class,
            failed -> assertThat(failed.errorCode()).isEqualTo(PromotionErrorCode.COUPON_VALUE_INVALID));
  }

  @Test
  void anEndBeforeTheStartIsCouponDatesInvalidButOneDayIsAllowed() {
    assertThatThrownBy(
            () -> new CouponDraft(CouponKind.PERCENT, 10, null, null, null, START, START.minusDays(1), null, 1))
        .isInstanceOfSatisfying(
            ServiceException.class,
            failed -> assertThat(failed.errorCode()).isEqualTo(PromotionErrorCode.COUPON_DATES_INVALID));
    assertThat(new CouponDraft(CouponKind.PERCENT, 10, null, null, null, START, START, null, 1).endsOn())
        .isEqualTo(START);
  }

  @Test
  void aChangeNamesEachFieldThatChangedAndNothingElse() {
    var before = new CouponDraft(CouponKind.PERCENT, 10, null, null, null, START, null, 100, 1);
    var after = new CouponDraft(CouponKind.PERCENT, 15, null, null, 50_000L, START, null, 100, 1);

    assertThat(CouponAdmin.changesOf(before, after))
        .extracting(change -> change.field())
        .containsExactly(AuditedField.COUPON_PERCENT, AuditedField.COUPON_MAXIMUM_DISCOUNT_PAISE);
    assertThat(CouponAdmin.changesOf(before, before)).isEmpty();
  }

  @Test
  void aChangeOfKindNamesTheValuesOfBothKinds() {
    var percent = new CouponDraft(CouponKind.PERCENT, 10, null, null, null, START, null, null, 1);
    var fixed = new CouponDraft(CouponKind.FIXED, null, 50_000L, null, null, START, null, null, 1);

    assertThat(CouponAdmin.changesOf(percent, fixed))
        .extracting(change -> change.field())
        .containsExactly(AuditedField.COUPON_KIND, AuditedField.COUPON_PERCENT, AuditedField.COUPON_AMOUNT_PAISE);
  }
}
