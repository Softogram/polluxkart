package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderCancelledEmail;
import com.polluxkart.order.api.OrderCancelled;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.payment.api.PaymentApi;
import com.polluxkart.payment.api.PaymentCaptured;
import com.polluxkart.payment.api.RefundAnswer;
import com.polluxkart.payment.api.RefundOutcome;
import com.polluxkart.payment.api.RefundPayment;
import com.polluxkart.payment.api.RefundReason;
import com.polluxkart.shared.Money;
import com.polluxkart.shared.OrderId;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows when a person cancelled an order, its shopper (#137) or an admin (#153), after the cancel is saved: its
 * stock goes back, each payment of it that Razorpay took is refunded in full, and the shopper gets an email, which says
 * why when the shop cancelled it. A second payment of an order that was paid already goes back by itself when it comes
 * (#144), so the cancel leaves it out. Each listener runs again until it succeeds, and a repeat changes nothing: a
 * released reservation is released already, a refund's key gets the same refund, and the outbox keeps an email's key
 * once.
 *
 * <p>The shop's own cancel of an order whose time to pay ran out has its own ({@link ExpiredOrders}, #142). No listener
 * has a transaction, because each calls another service, which no open transaction may do. Each keeps the id that it
 * had before #153, because a waiting publication of an event names its listener.
 */
@Component
class CancelledOrders {

  private static final Logger LOG = LoggerFactory.getLogger(CancelledOrders.class);

  private final OrderBook book;
  private final LatePaymentBook late;
  private final InventoryApi inventory;
  private final PaymentApi payments;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  CancelledOrders(
      OrderBook book,
      LatePaymentBook late,
      InventoryApi inventory,
      PaymentApi payments,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.late = late;
    this.inventory = inventory;
    this.payments = payments;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** Active while the order waited for its payment, committed once it was confirmed: either goes back on the shelf. */
  @ApplicationModuleListener(id = "order.release_cancelled_order", propagation = Propagation.NOT_SUPPORTED)
  void release(OrderCancelled cancelled) {
    if (cancelled.byTheShop()) {
      return;
    }
    PayableOrder order = payableOf(cancelled.order());
    ReservationMove move = inventory.release(order.reservation());
    if (move.outcome() == MoveOutcome.NOT_ALLOWED) {
      LOG.atError()
          .addKeyValue("event", "cancelled_order_stock_kept")
          .addKeyValue("orderId", cancelled.order().value())
          .addKeyValue("reservationId", order.reservation().value())
          .addKeyValue("status", move.status())
          .log("the stock of a cancelled order cannot go back");
    }
  }

  /**
   * Every payment of the order that Razorpay took goes back whole, but a second one of an order paid twice, which goes
   * back by itself (#144). Payment writes each refund before it asks Razorpay, and finishes it by itself, so this asks
   * once.
   */
  @ApplicationModuleListener(id = "order.refund_cancelled_order", propagation = Propagation.NOT_SUPPORTED)
  void refund(OrderCancelled cancelled) {
    if (cancelled.byTheShop()) {
      return;
    }
    for (PaymentCaptured taken : toGiveBack(cancelled.order())) {
      RefundAnswer answer =
          payments.refund(
              new RefundPayment(
                  cancelled.order(),
                  taken.payment(),
                  taken.amount(),
                  RefundReason.CANCELLED,
                  keyOf(cancelled.move(), taken.payment())));
      if (answer.outcome() != RefundOutcome.ASKED) {
        LOG.atWarn()
            .addKeyValue("event", "cancelled_order_refund_not_asked")
            .addKeyValue("orderId", cancelled.order().value())
            .addKeyValue("paymentId", taken.payment())
            .addKeyValue("outcome", answer.outcome().name())
            .log("a payment of a cancelled order was not refunded by its cancel");
      }
    }
  }

  /** One email for each cancel, which says what becomes of the money, and why when an admin cancelled it. */
  @ApplicationModuleListener(id = "order.order_cancelled_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderCancelled cancelled) {
    if (cancelled.byTheShop()) {
      return;
    }
    ShownOrder order =
        book.shown(cancelled.order())
            .orElseThrow(() -> new IllegalStateException("no order " + cancelled.order().value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    OrderCancelledEmail.Why why =
        cancelled.byTheShopper()
            ? null
            : book.reasonOf(cancelled.move())
                .orElseThrow(() -> new IllegalStateException("no reason of the admin's cancel " + cancelled.move()))
                .toldAs();
    notification.send(
        "order.order_cancelled/" + cancelled.move(),
        shopper.email(),
        emailOf(order.number(), order.paymentMethod(), toGiveBack(order.id()), why));
  }

  /** What Razorpay took that the cancel gives back: not a second payment, whose own email told the shopper (#144). */
  private List<PaymentCaptured> toGiveBack(OrderId order) {
    return toGiveBack(payments.taken(order), late.paidTwice(order));
  }

  /**
   * What a person's cancel gives back, of what Razorpay took: every payment but those that went back by themselves as
   * paid twice. The admin's page names the same sum before the cancel (#153).
   */
  static List<PaymentCaptured> toGiveBack(List<PaymentCaptured> taken, Set<UUID> paidTwice) {
    return taken.stream().filter(one -> !paidTwice.contains(one.payment())).toList();
  }

  /** The sum of what the cancel gives back. Zero for nothing. */
  static Money sumOf(List<PaymentCaptured> back) {
    return back.stream().map(PaymentCaptured::amount).reduce(Money.ZERO, Money::plus);
  }

  /** The same for one move and one payment, so that a repeated event asks for the same refund. */
  static UUID keyOf(UUID move, UUID payment) {
    return UUID.nameUUIDFromBytes(
        ("order.refund_cancelled_order/" + move + "/" + payment).getBytes(StandardCharsets.UTF_8));
  }

  /**
   * What goes back is what Razorpay took: nothing for cash, and nothing for an order that was not paid.
   *
   * @param why what the shopper is told of an admin's cancel. Null for their own
   */
  static OrderCancelledEmail emailOf(
      String number, PaymentMethod method, List<PaymentCaptured> taken, OrderCancelledEmail.@Nullable Why why) {
    String page = ShownOrder.pageOf(number);
    if (method == PaymentMethod.CASH_ON_DELIVERY) {
      return new OrderCancelledEmail(number, page, OrderCancelledEmail.Paid.IN_CASH, null, why);
    }
    if (taken.isEmpty()) {
      return new OrderCancelledEmail(number, page, OrderCancelledEmail.Paid.NOT_YET, null, why);
    }
    return new OrderCancelledEmail(number, page, OrderCancelledEmail.Paid.ONLINE, sumOf(taken), why);
  }

  private PayableOrder payableOf(OrderId id) {
    return book.payable(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
  }
}
