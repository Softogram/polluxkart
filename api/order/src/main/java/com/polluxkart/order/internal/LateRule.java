package com.polluxkart.order.internal;

/**
 * Decides what becomes of a payment that came late (#144), from the order as it stands under its lock and the stock
 * that was tried for it. Nothing here reads or writes anything.
 *
 * <p>Only an order that the shop gave up on may take the payment: one that waits for it while its stock went back on
 * the shelf, or one that the shop cancelled when its time to pay ran out, without a coupon, because the cancel gave
 * the coupon's use back and it may be used up since. An order that its shopper or an admin cancelled is never brought
 * back, and an order that is paid already keeps its own payment.
 */
final class LateRule {

  /** What became of the stock that the payment tried to hold. */
  enum Stock {
    /** Nobody tried. */
    NOT_TRIED,
    /** Every line is held and committed. */
    HELD,
    /** Too few units of a line, or the units went back before they were committed. */
    NONE,
    /** Nobody tried, because the shopper deleted their account since the shop cancelled the order (#167). */
    NOBODY_WAITS
  }

  private LateRule() {}

  /** Whether the order may still take the payment, if its stock can be held again. */
  static boolean triesStock(LateOrder order) {
    if (order.method() != PaymentMethod.ONLINE) {
      return false;
    }
    return switch (order.status()) {
      case PENDING_PAYMENT -> order.payment() == PaymentStatus.AWAITING;
      case CANCELLED -> cancelledWhenTheTimeRanOut(order) && !order.coupon();
      default -> false;
    };
  }

  /**
   * Whether the order would come back to life, so that its shopper must still be there: a deleted account has no order
   * under way, and nobody could tell them about a parcel (#167).
   */
  static boolean needsItsShopper(LateOrder order) {
    return triesStock(order) && order.status() == OrderStatus.CANCELLED;
  }

  /**
   * @throws IllegalStateException when the order may take the payment and nobody tried its stock: "out of stock" is
   *     said only after a real try
   */
  static LateDecision decide(LateOrder order, Stock stock) {
    if (triesStock(order)) {
      return switch (stock) {
        case NOT_TRIED -> throw new IllegalStateException("the stock of the order was not tried");
        case HELD ->
            order.status() == OrderStatus.PENDING_PAYMENT ? LateDecision.HELD_AGAIN : LateDecision.CAME_BACK;
        case NONE -> LateDecision.OUT_OF_STOCK;
        case NOBODY_WAITS -> LateDecision.ACCOUNT_DELETED;
      };
    }
    if (order.status() == OrderStatus.CANCELLED) {
      return cancelledWhenTheTimeRanOut(order) ? LateDecision.COUPON_GIVEN_BACK : LateDecision.CANCELLED_FIRST;
    }
    return LateDecision.PAID_ALREADY;
  }

  /** The shop cancelled it, when no payment of it had come (#142). */
  private static boolean cancelledWhenTheTimeRanOut(LateOrder order) {
    return order.cancelledBy() == Mover.Kind.SYSTEM && order.payment() == PaymentStatus.FAILED;
  }
}
