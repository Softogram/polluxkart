package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.PaymentRanOutEmail;
import com.polluxkart.order.internal.persistence.OrderBook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows when the time to pay an order ran out (#142), after its cancel is saved: its stock goes back, and the
 * shopper who started paying is told. Each listener runs again until it succeeds, and a repeat changes nothing: a
 * release of a released reservation is done already, and the outbox keeps an email's key once.
 *
 * <p>Neither listener has a transaction, because each calls another service, which no open transaction may do.
 */
@Component
class ExpiredOrders {

  private static final Logger LOG = LoggerFactory.getLogger(ExpiredOrders.class);

  private final OrderBook book;
  private final InventoryApi inventory;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ExpiredOrders(OrderBook book, InventoryApi inventory, ShoppersApi shoppers, NotificationApi notification) {
    this.book = book;
    this.inventory = inventory;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** Also when the sweeper gave the stock back first (#124), or a late capture kept it a moment before the cancel. */
  @ApplicationModuleListener(id = "order.release_expired_order", propagation = Propagation.NOT_SUPPORTED)
  void release(PaymentRanOut ranOut) {
    if (inventory.release(ranOut.reservation()).outcome() == MoveOutcome.NOT_ALLOWED) {
      LOG.atError()
          .addKeyValue("event", "expired_order_stock_kept")
          .addKeyValue("orderId", ranOut.order().value())
          .log("the stock of an order whose time to pay ran out cannot go back");
    }
  }

  /** Only to a shopper who started paying: one who never pressed "Pay" placed an order and left it. */
  @ApplicationModuleListener(id = "order.payment_ran_out_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(PaymentRanOut ranOut) {
    if (!ranOut.startedPaying()) {
      return;
    }
    ShownOrder order =
        book.shown(ranOut.order())
            .orElseThrow(() -> new IllegalStateException("no order " + ranOut.order().value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.payment_ran_out/" + order.id().value(),
        shopper.email(),
        new PaymentRanOutEmail(order.number(), order.page()));
  }
}
