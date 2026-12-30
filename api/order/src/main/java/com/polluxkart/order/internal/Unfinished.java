package com.polluxkart.order.internal;

import com.polluxkart.order.api.UnfinishedOrder.Reason;
import java.util.Optional;

/**
 * Decides whether an order stands in the way when its shopper wants to delete their account (#167). Nothing here
 * reads or writes anything. A new status does not compile until somebody says what it means here.
 */
final class Unfinished {

  private Unfinished() {}

  /** @param refundRuns a refund of its money was asked for, and Razorpay has not sent the money yet */
  static Optional<Reason> reasonOf(OrderStatus status, PaymentStatus payment, boolean refundRuns) {
    return switch (status) {
      case PENDING_PAYMENT -> Optional.of(Reason.NOT_PAID);
      // A replacement due or on its way is a parcel that its shopper waits for (#403, #435).
      case CONFIRMED, PACKED, SHIPPED, REPLACEMENT_DUE, REPLACEMENT_SHIPPED -> Optional.of(Reason.NOT_DELIVERED);
      case RETURN_REQUESTED -> Optional.of(Reason.COMING_BACK);
      // The order goes on, and only what was paid twice may be on its way back. A replaced order keeps its money.
      case DELIVERED, REPLACED -> moneyIf(refundRuns || payment == PaymentStatus.REFUND_PENDING);
      case CANCELLED, RTO -> moneyIf(refundRuns || owes(payment));
      // Paid in cash too: whoever sent the goods back gets the money back.
      case RETURNED -> moneyIf(refundRuns || owes(payment) || payment == PaymentStatus.COD_COLLECTED);
    };
  }

  private static boolean owes(PaymentStatus payment) {
    return payment == PaymentStatus.CAPTURED || payment == PaymentStatus.REFUND_PENDING;
  }

  private static Optional<Reason> moneyIf(boolean owed) {
    return owed ? Optional.of(Reason.MONEY_COMING_BACK) : Optional.empty();
  }
}
