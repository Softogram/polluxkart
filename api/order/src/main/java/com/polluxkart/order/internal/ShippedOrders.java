package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedInvoice;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderShippedEmail;
import com.polluxkart.order.api.OrderShipped;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.util.List;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Tells the shopper that their order left (#149), once for each order, after its move to SHIPPED is saved. The email
 * reads the parcel and the invoice when it is written, so it shows the link as the courier's tracking page makes it
 * now. It has no transaction, because it calls shipping, invoice, identity and notification.
 */
@Component
class ShippedOrders {

  private final OrderBook book;
  private final ShippingApi shipping;
  private final InvoiceApi invoices;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ShippedOrders(
      OrderBook book,
      ShippingApi shipping,
      InvoiceApi invoices,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.shipping = shipping;
    this.invoices = invoices;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** The key names the order, so a repeat of the event writes no second email. */
  @ApplicationModuleListener(id = "order.order_shipped_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderShipped shipped) {
    OrderId id = shipped.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    // The sale's parcel: a late repeat after the replacement left (#435) still tells of the first one.
    Shipment parcel = Parcels.saleOf(shipping.shipmentsOf(List.of(id)));
    List<IssuedInvoice> issued = invoices.invoicesOf(List.of(id));
    if (parcel == null || issued.isEmpty()) {
      throw new IllegalStateException("order " + id.value() + " was shipped without its parcel or its invoice");
    }
    notification.send(
        "order.order_shipped/" + id.value(),
        shopper.email(),
        new OrderShippedEmail(
            OrderEmails.emailed(order),
            parcel.courier(),
            parcel.trackingNumber(),
            parcel.trackingLink(),
            issued.getFirst().number(),
            order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY));
  }
}
