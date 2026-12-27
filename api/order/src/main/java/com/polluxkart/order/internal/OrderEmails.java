package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.EmailedOrder;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderPlacedEmail;
import com.polluxkart.notification.api.PaymentConfirmedEmail;
import com.polluxkart.notification.api.RefundProcessedEmail;
import com.polluxkart.order.api.OrderConfirmed;
import com.polluxkart.order.api.OrderPlaced;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.api.RefundProcessed;
import com.polluxkart.shared.OrderId;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * Writes the emails of an order, after the order's own change is saved (#135). Each email is made from the order as it
 * was saved, read by its id, so it holds nothing of another order. Its key names the order, and the outbox keeps a key
 * once: an event that comes twice, or two listeners at once, write one email. A shopper who deleted their account
 * since (#167) gets none, here and in every other listener that writes to them.
 *
 * <p>No listener has a transaction, because each calls identity and notification, which no open transaction may do.
 * Reading the order needs none.
 */
@Component
class OrderEmails {

  private final OrderBook book;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  OrderEmails(OrderBook book, ShoppersApi shoppers, NotificationApi notification) {
    this.book = book;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** A cash order is confirmed when it is placed. An order paid online gets its email when its payment is verified. */
  @ApplicationModuleListener(id = "order.order_placed_email", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderPlaced placed) {
    ShownOrder order = orderOf(placed.order());
    if (order.paymentMethod() != PaymentMethod.CASH_ON_DELIVERY) {
      return;
    }
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.order_placed/" + order.id().value(), shopper.email(), new OrderPlacedEmail(emailed(order)));
  }

  /**
   * Only an order that waited for its payment moves to confirmed (#146), when the payment is verified (E13), or one
   * that the shop had cancelled when its time to pay ran out and a late payment brought back (#144). Each is confirmed
   * once, so it gets one email.
   */
  @ApplicationModuleListener(id = "order.payment_confirmed_email", propagation = Propagation.NOT_SUPPORTED)
  void on(OrderConfirmed confirmed) {
    ShownOrder order = orderOf(confirmed.order());
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.payment_confirmed/" + order.id().value(),
        shopper.email(),
        new PaymentConfirmedEmail(emailed(order), cameBack(order)));
  }

  /** A late payment brought the order back from a cancel. A cancel after the order was confirmed does not count. */
  static boolean cameBack(ShownOrder order) {
    return order.history().stream()
        .anyMatch(step -> step.from() == OrderStatus.CANCELLED && step.to() == OrderStatus.CONFIRMED);
  }

  /**
   * One email for each refund whose money Razorpay sent back (#145), also for an order that goes on. Its key names the
   * refund, so a repeat of the event writes none.
   */
  @ApplicationModuleListener(id = "order.refund_processed_email", propagation = Propagation.NOT_SUPPORTED)
  void on(RefundProcessed processed) {
    ShownOrder order = orderOf(processed.order());
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.refund_processed/" + processed.refund(),
        shopper.email(),
        new RefundProcessedEmail(order.number(), order.page(), processed.amount()));
  }

  /** The event is saved in the transaction of its order, so the order is there. */
  private ShownOrder orderOf(OrderId id) {
    return book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
  }

  /** What the email tells of the order: every amount as the order saved it. */
  static EmailedOrder emailed(ShownOrder order) {
    var to = order.deliverTo();
    return new EmailedOrder(
        order.number(),
        order.page(),
        order.lines().stream()
            .map(
                line ->
                    new EmailedOrder.Line(
                        line.brand(), line.name(), line.choices(), line.quantity(), line.unitPrice(), line.amount()))
            .toList(),
        order.units(),
        order.goods(),
        order.discount(),
        order.deliveryFee(),
        order.cashFee(),
        order.total(),
        order.supply() == Supply.WITHIN_STATE,
        order.cgst(),
        order.sgst(),
        order.igst(),
        new EmailedOrder.Address(
            to.name(),
            to.phone(),
            to.line1(),
            to.line2(),
            to.landmark(),
            to.city(),
            to.pincode(),
            to.state().inWords()),
        order.fewestDays(),
        order.mostDays());
  }
}
