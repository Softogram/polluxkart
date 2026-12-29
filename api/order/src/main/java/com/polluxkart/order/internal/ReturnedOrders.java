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
import com.polluxkart.notification.api.OrderReturnedEmail;
import com.polluxkart.order.api.OrderReturned;
import com.polluxkart.order.internal.persistence.LatePaymentBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnedLines;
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
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows an order's move to RETURNED (#401), once for each order, after the move is saved: its invoice is taken
 * back by a credit note, the units that passed the check go back on sale, each payment of it that Razorpay took is
 * refunded in full, and its shopper gets one email. The cash of an order paid in cash is owed in the move's own
 * transaction, so nothing here pays it. Each listener has no transaction, because each calls another service, which no
 * open transaction may do. Each runs again until it succeeds, and a repeat changes nothing: an order has one credit
 * note, a reservation comes back once, a refund's key gets the same refund, and the outbox keeps an email's key once.
 * No listener waits for another. The parcel was delivered and stays so. The design:
 * docs/design/low-level/issue-401-accept-returns.md.
 */
@Component
class ReturnedOrders {

  private static final Logger LOG = LoggerFactory.getLogger(ReturnedOrders.class);

  private final OrderBook book;
  private final LatePaymentBook late;
  private final ReturnedLines lines;
  private final InvoiceApi invoices;
  private final InventoryApi inventory;
  private final PaymentApi payments;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ReturnedOrders(
      OrderBook book,
      LatePaymentBook late,
      ReturnedLines lines,
      InvoiceApi invoices,
      InventoryApi inventory,
      PaymentApi payments,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.late = late;
    this.lines = lines;
    this.invoices = invoices;
    this.inventory = inventory;
    this.payments = payments;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** The goods are in the shop again, so the invoice is taken back whole. A repeat gets the same credit note. */
  @ApplicationModuleListener(id = "order.credit_returned_order", propagation = Propagation.NOT_SUPPORTED)
  void credit(OrderReturned returned) {
    invoices.issueCreditNote(returned.order(), CreditNoteReason.RETURNED);
  }

  /**
   * The units of each line that passed the check go back on sale, as the admin recorded them with the move. The
   * reservation was consumed when the parcel left, and comes back once. The database keeps a row for every line of a
   * returned order, and the inventory refuses units that leave out one, so an empty list is never taken back.
   */
  @ApplicationModuleListener(id = "order.restock_returned_order", propagation = Propagation.NOT_SUPPORTED)
  void restock(OrderReturned returned) {
    putBack(book, lines, inventory, returned.order());
  }

  /**
   * The units of each line of an order whose return was accepted that passed the check go back on sale, as the admin
   * recorded them with the move: for a refund, and for a replacement (#403), whose own units are another reservation.
   * The order's reservation was consumed when the parcel left, and comes back once.
   */
  static void putBack(OrderBook book, ReturnedLines lines, InventoryApi inventory, OrderId id) {
    PayableOrder order =
        book.payable(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    List<UnitsBack> units =
        lines.of(id).stream().map(line -> new UnitsBack(line.sku(), line.unitsBack())).toList();
    ReservationMove move = inventory.takeBack(order.reservation(), units);
    if (move.outcome() == MoveOutcome.NOT_ALLOWED) {
      LOG.atError()
          .addKeyValue("event", "returned_order_stock_kept")
          .addKeyValue("orderId", id.value())
          .addKeyValue("reservationId", order.reservation().value())
          .addKeyValue("status", move.status())
          .log("the units of a returned order cannot go back on sale");
    }
  }

  /**
   * Every payment of the order that Razorpay took goes back whole, the delivery fee included, but a second one of an
   * order paid twice, which goes back by itself (#144). A cash order has none: its cash is owed, and #402 pays it.
   * Payment writes each refund before it asks Razorpay, and finishes it by itself, so this asks once.
   */
  @ApplicationModuleListener(id = "order.refund_returned_order", propagation = Propagation.NOT_SUPPORTED)
  void refund(OrderReturned returned) {
    for (PaymentCaptured taken : toGiveBack(returned.order())) {
      RefundAnswer answer =
          payments.refund(
              new RefundPayment(
                  returned.order(),
                  taken.payment(),
                  taken.amount(),
                  RefundReason.RETURNED,
                  keyOf(returned.order(), taken.payment())));
      if (answer.outcome() != RefundOutcome.ASKED) {
        LOG.atWarn()
            .addKeyValue("event", "returned_order_refund_not_asked")
            .addKeyValue("orderId", returned.order().value())
            .addKeyValue("paymentId", taken.payment())
            .addKeyValue("outcome", answer.outcome().name())
            .log("a payment of a returned order was not refunded");
      }
    }
  }

  /**
   * One email for each returned order, which says what becomes of the money. The key names the order. A shopper who
   * deleted the account since is told nothing (#167); the money goes back all the same.
   */
  @ApplicationModuleListener(id = "order.order_returned_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderReturned returned) {
    OrderId id = returned.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send("order.order_returned/" + id.value(), shopper.email(), emailOf(order, toGiveBack(id)));
  }

  /** What Razorpay took that the return gives back: as a cancel, not a second payment (#144). */
  private List<PaymentCaptured> toGiveBack(OrderId order) {
    return CancelledOrders.toGiveBack(payments.taken(order), late.paidTwice(order));
  }

  /** The same for one order and one payment: an order is returned once at most, because RETURNED is an end. */
  static UUID keyOf(OrderId order, UUID payment) {
    return UUID.nameUUIDFromBytes(
        ("order.refund_returned_order/" + order.value() + "/" + payment).getBytes(StandardCharsets.UTF_8));
  }

  /**
   * What goes back: for cash, the order's total, which the courier collected and the shop owes; online, what Razorpay
   * took.
   */
  static OrderReturnedEmail emailOf(ShownOrder order, List<PaymentCaptured> taken) {
    if (order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY) {
      return new OrderReturnedEmail(OrderEmails.emailed(order), true, order.total());
    }
    Money refund = CancelledOrders.sumOf(taken);
    return new OrderReturnedEmail(OrderEmails.emailed(order), false, refund.paise() > 0 ? refund : null);
  }
}
