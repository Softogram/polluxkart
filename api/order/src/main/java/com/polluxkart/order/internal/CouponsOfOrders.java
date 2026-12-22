package com.polluxkart.order.internal;

import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.promotion.api.PromotionApi;
import com.polluxkart.promotion.api.RedemptionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Tells promotion what became of an order that took a coupon, after the order's own transaction. Each is tried again
 * until it succeeds, and a repeat changes nothing. An order without a coupon asks once and changes nothing.
 */
@Component
class CouponsOfOrders {

  private static final Logger LOG = LoggerFactory.getLogger(CouponsOfOrders.class);

  private final PromotionApi promotion;

  CouponsOfOrders(PromotionApi promotion) {
    this.promotion = promotion;
  }

  /** The order is saved, so its use counts for good, also past the hold of 30 minutes. */
  @ApplicationModuleListener(id = "order.use_coupon", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderPlaced placed) {
    if (promotion.use(placed.order()) == RedemptionStatus.RELEASED) {
      // Only the sweeper gives back a held use, after the 30 minutes that this listener did not get.
      LOG.atError()
          .addKeyValue("event", "coupon_use_lost")
          .addKeyValue("orderId", placed.order().value())
          .log("an order keeps the discount of a coupon whose use was given back");
    }
  }

  /**
   * A cancelled order gives its use back, whoever cancelled it and from which status: it was never shipped (delegated
   * choice, 2026-12-22). A return or a parcel that came back does not.
   */
  @ApplicationModuleListener(id = "order.give_back_coupon", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderCancelled cancelled) {
    promotion.release(cancelled.order());
  }
}
