package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.inventory.api.UnitsBack;
import com.polluxkart.invoice.api.CreditNoteReason;
import com.polluxkart.invoice.api.InvoiceApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderSentBackEmail;
import com.polluxkart.order.api.OrderSentBack;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.SentBackLines;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shipping.api.ShippingApi;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows an order's move to RTO (#152), once for each order, after the move is saved: its parcel is marked come
 * back at the move's moment, its invoice is taken back by a credit note, the units that passed the check go back on
 * sale, each payment of it that Razorpay took is refunded in full, and its shopper gets one email. Each listener has no
 * transaction, because each calls another service, which no open transaction may do. Each runs again until it
 * succeeds, and a repeat changes nothing: a parcel that came back stays as it was, an order has one credit note, a
 * reservation comes back once, a refund's key gets the same refund, and the outbox keeps an email's key once. No
 * listener waits for another. The design: docs/design/low-level/issue-152-returned-to-origin.md.
 */
@Component
class SentBackOrders {

  private static final Logger LOG = LoggerFactory.getLogger(SentBackOrders.class);

  private final OrderBook book;
  private final LatePaymentBook late;
  private final SentBackLines lines;
  private final ShippingApi shipping;
  private final InvoiceApi invoices;
  private final InventoryApi inventory;
  private final PaymentApi payments;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  SentBackOrders(
      OrderBook book,
      LatePaymentBook late,
      SentBackLines lines,
      ShippingApi shipping,
      InvoiceApi invoices,
      InventoryApi inventory,
      PaymentApi payments,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.late = late;
    this.lines = lines;
    this.shipping = shipping;
    this.invoices = invoices;
    this.inventory = inventory;
    this.payments = payments;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** A parcel that came back already stays as it was, so a repeat of the event changes nothing. */
  @ApplicationModuleListener(id = "order.parcel_sent_back", propagation = Propagation.NOT_SUPPORTED)
  void markParcel(OrderSentBack back) {
    shipping.markSentBack(back.order(), back.at());
  }

  /** The goods are in the shop again, so the invoice is taken back whole. A repeat gets the same credit note. */
  @ApplicationModuleListener(id = "order.credit_sent_back_order", propagation = Propagation.NOT_SUPPORTED)
  void credit(OrderSentBack back) {
    invoices.issueCreditNote(back.order(), CreditNoteReason.SENT_BACK);
  }

  /**
   * The units of each line that passed the check go back on sale, as the admin recorded them with the move. The
   * reservation was consumed when the parcel left, and comes back once.
   */
  @ApplicationModuleListener(id = "order.restock_sent_back_order", propagation = Propagation.NOT_SUPPORTED)
  void restock(OrderSentBack back) {
    OrderId id = back.order();
    PayableOrder order =
        book.payable(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    List<UnitsBack> units =
        lines.of(id).stream().map(line -> new UnitsBack(line.sku(), line.unitsBack())).toList();
    if (units.isEmpty()) {
      throw new IllegalStateException("order " + id.value() + " came back without what was found in its parcel");
    }
    ReservationMove move = inventory.sendBack(order.reservation(), units);
    if (move.outcome() == MoveOutcome.NOT_ALLOWED) {
      LOG.atError()
          .addKeyValue("event", "sent_back_order_stock_kept")
          .addKeyValue("orderId", id.value())
          .addKeyValue("reservationId", order.reservation().value())
          .addKeyValue("status", move.status())
          .log("the units of an order that came back cannot go back on sale");
    }
  }

  /**
   * Every payment of the order that Razorpay took goes back whole, the delivery fee included, but a second one of an
   * order paid twice, which goes back by itself (#144). A cash order has none. Payment writes each refund before it
   * asks Razorpay, and finishes it by itself, so this asks once.
   */
  @ApplicationModuleListener(id = "order.refund_sent_back_order", propagation = Propagation.NOT_SUPPORTED)
  void refund(OrderSentBack back) {
    for (PaymentCaptured taken : toGiveBack(back.order())) {
      RefundAnswer answer =
          payments.refund(
              new RefundPayment(
                  back.order(),
                  taken.payment(),
                  taken.amount(),
                  RefundReason.SENT_BACK,
                  keyOf(back.order(), taken.payment())));
      if (answer.outcome() != RefundOutcome.ASKED) {
        LOG.atWarn()
            .addKeyValue("event", "sent_back_order_refund_not_asked")
            .addKeyValue("orderId", back.order().value())
            .addKeyValue("paymentId", taken.payment())
            .addKeyValue("outcome", answer.outcome().name())
            .log("a payment of an order that came back was not refunded");
      }
    }
  }

  /**
   * One email for each order that came back, which says what becomes of the money. The key names the order. A shopper
   * who deleted the account since is told nothing (#167); the money goes back all the same.
   */
  @ApplicationModuleListener(id = "order.order_sent_back_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderSentBack back) {
    OrderId id = back.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send("order.order_sent_back/" + id.value(), shopper.email(), emailOf(order, toGiveBack(id)));
  }

  /** What Razorpay took that the order's coming back gives back: as a cancel, not a second payment (#144). */
  private List<PaymentCaptured> toGiveBack(OrderId order) {
    return CancelledOrders.toGiveBack(payments.taken(order), late.paidTwice(order));
  }

  /** The same for one order and one payment: an order comes back once at most, because RTO is an end. */
  static UUID keyOf(OrderId order, UUID payment) {
    return UUID.nameUUIDFromBytes(
        ("order.refund_sent_back_order/" + order.value() + "/" + payment).getBytes(StandardCharsets.UTF_8));
  }

  /** What goes back is what Razorpay took: nothing for cash. */
  static OrderSentBackEmail emailOf(ShownOrder order, List<PaymentCaptured> taken) {
    if (order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY) {
      return new OrderSentBackEmail(OrderEmails.emailed(order), true, null);
    }
    Money refund = CancelledOrders.sumOf(taken);
    return new OrderSentBackEmail(OrderEmails.emailed(order), false, refund.paise() > 0 ? refund : null);
  }
}
