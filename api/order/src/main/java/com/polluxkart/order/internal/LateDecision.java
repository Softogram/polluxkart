package com.polluxkart.order.internal;

import com.polluxkart.notification.api.LatePaymentEmail;
import com.polluxkart.payment.api.RefundReason;
import org.jspecify.annotations.Nullable;

/**
 * What becomes of a payment that came when its order could no longer take it (#144): it is kept, with the order
 * confirmed on new stock, or it goes back in full, and never both. Written once in {@code orders.late_payments}.
 */
public enum LateDecision {
  /** The order waited for its payment, its stock had gone back, and new stock is held: it is confirmed. */
  HELD_AGAIN(null, null),
  /** The shop had cancelled it when its time to pay ran out, and new stock is held: it is confirmed again. */
  CAME_BACK(null, null),
  /** As either of those, with nothing left in stock: the money goes back, and a waiting order is cancelled. */
  OUT_OF_STOCK(RefundReason.PAID_LATE, LatePaymentEmail.Why.OUT_OF_STOCK),
  /** The shop had cancelled it when its time to pay ran out, which gave its coupon back: the money goes back. */
  COUPON_GIVEN_BACK(RefundReason.PAID_LATE, LatePaymentEmail.Why.COUPON_GIVEN_BACK),
  /** Its shopper or an admin had cancelled it, or the shop after a payment: the money goes back. */
  CANCELLED_FIRST(RefundReason.PAID_LATE, LatePaymentEmail.Why.CANCELLED_FIRST),
  /** Another payment paid it: this one goes back, and the order stays as it is. */
  PAID_ALREADY(RefundReason.PAID_TWICE, LatePaymentEmail.Why.PAID_ALREADY),
  /** The shop had cancelled it, and its shopper deleted the account since (#167): the money goes back, unsaid. */
  ACCOUNT_DELETED(RefundReason.PAID_LATE, null);

  private final @Nullable RefundReason refund;
  private final LatePaymentEmail.@Nullable Why why;

  LateDecision(@Nullable RefundReason refund, LatePaymentEmail.@Nullable Why why) {
    this.refund = refund;
    this.why = why;
  }

  /** The order is confirmed with this payment. */
  public boolean keeps() {
    return refund == null;
  }

  /** Why the payment goes back, as its refund says. Only for one that is not kept. */
  public RefundReason refundReason() {
    if (refund == null) {
      throw new IllegalStateException(this + " keeps the payment");
    }
    return refund;
  }

  /** Why the payment goes back, as its email says. Only for one that is not kept, and whose shopper is there. */
  public LatePaymentEmail.Why why() {
    if (why == null) {
      throw new IllegalStateException(this + " is told to nobody by such an email");
    }
    return why;
  }
}
