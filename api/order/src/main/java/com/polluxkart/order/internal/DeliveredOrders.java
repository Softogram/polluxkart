package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderDeliveredEmail;
import com.polluxkart.order.api.OrderDelivered;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.ShippingApi;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows an order's move to DELIVERED (#150), once for each order, after the move is saved: its parcel is
 * marked delivered at the move's moment, and its shopper gets one email. Both have no transaction, because they call
 * shipping, identity and notification, and each is safe to repeat. The move comes first, so the parcel follows the
 * move that won.
 */
@Component
class DeliveredOrders {

  private final OrderBook book;
  private final ShippingApi shipping;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  DeliveredOrders(OrderBook book, ShippingApi shipping, ShoppersApi shoppers, NotificationApi notification) {
    this.book = book;
    this.shipping = shipping;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** A parcel that is delivered already stays as it was, so a repeat of the event changes nothing. */
  @ApplicationModuleListener(id = "order.parcel_delivered", propagation = Propagation.NOT_SUPPORTED)
  void markParcel(OrderDelivered delivered) {
    shipping.markDelivered(delivered.order(), delivered.at());
  }

  /** The key names the order, so a repeat of the event writes no second email. */
  @ApplicationModuleListener(id = "order.order_delivered_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderDelivered delivered) {
    OrderId id = delivered.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.order_delivered/" + id.value(),
        shopper.email(),
        new OrderDeliveredEmail(OrderEmails.emailed(order), delivered.at()));
  }
}
