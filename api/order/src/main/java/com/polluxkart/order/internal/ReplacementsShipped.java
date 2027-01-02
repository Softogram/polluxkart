package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.invoice.api.IssuedChallan;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.ReplacedEmail;
import com.polluxkart.notification.api.ReplacementShippedEmail;
import com.polluxkart.order.api.OrderReplaced;
import com.polluxkart.order.api.OrderReplacementShipped;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReplacementShipRequests;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.Shipment;
import com.polluxkart.shipping.api.ShippingApi;
import java.util.List;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows the moves of a replacement (#435), once for each order, after the move is saved: the shopper's email
 * that it left, and once it is delivered, its parcel marked delivered at the move's moment and the shopper's email. Each
 * has no transaction, because each calls another service, and each is safe to repeat: a delivered parcel stays as it
 * was, and the outbox keeps an email's key once. The design: docs/design/low-level/issue-435-ship-replacement.md.
 */
@Component
class ReplacementsShipped {

  private final OrderBook book;
  private final ReplacementShipRequests requests;
  private final ShippingApi shipping;
  private final InvoiceApi invoices;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ReplacementsShipped(
      OrderBook book,
      ReplacementShipRequests requests,
      ShippingApi shipping,
      InvoiceApi invoices,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.requests = requests;
    this.shipping = shipping;
    this.invoices = invoices;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /**
   * One email for each order, with where to follow the replacement and the number of its challan, which the shopper
   * downloads on the order's page. The key names the order. A shopper who deleted the account since is told nothing
   * (#167).
   */
  @ApplicationModuleListener(id = "order.replacement_shipped_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderReplacementShipped shipped) {
    OrderId id = shipped.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    Shipment parcel = Parcels.replacementOf(shipping.shipmentsOf(List.of(id)));
    List<IssuedChallan> challans = invoices.challansOf(List.of(id));
    if (parcel == null || challans.isEmpty()) {
      throw new IllegalStateException("the replacement of order " + id.value() + " left without its parcel or challan");
    }
    notification.send(
        "order.replacement_shipped/" + id.value(),
        shopper.email(),
        new ReplacementShippedEmail(
            OrderEmails.emailed(order),
            parcel.courier(),
            parcel.trackingNumber(),
            parcel.trackingLink(),
            challans.getFirst().number()));
  }

  /**
   * The replacement's parcel, by the key of its request, so the sale's parcel stays as it was. It keeps the moment of
   * the press, as the sale's parcel does (#455).
   */
  @ApplicationModuleListener(id = "order.replacement_parcel_delivered", propagation = Propagation.NOT_SUPPORTED)
  void markParcel(OrderReplaced replaced) {
    OrderId id = replaced.order();
    ReplacementShipRequest request =
        requests
            .of(id)
            .orElseThrow(() -> new IllegalStateException("the replacement of order " + id.value() + " has no request"));
    shipping.markDelivered(id, request.request().key(), replaced.at());
  }

  /** One email for each order, with the day of the delivery that the admin gave (#455). The key names the order. */
  @ApplicationModuleListener(id = "order.replaced_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderReplaced replaced) {
    OrderId id = replaced.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.replaced/" + id.value(),
        shopper.email(),
        new ReplacedEmail(OrderEmails.emailed(order), replaced.deliveredOn()));
  }
}
