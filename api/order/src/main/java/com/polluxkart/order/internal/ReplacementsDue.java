package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.inventory.api.InventoryApi;
import com.polluxkart.inventory.api.MoveOutcome;
import com.polluxkart.inventory.api.ReservationMove;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.ReplacementDueEmail;
import com.polluxkart.order.api.OrderReplacementDue;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.Replacements;
import com.polluxkart.order.internal.persistence.ReturnedLines;
import com.polluxkart.shared.OrderId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows an order's move to REPLACEMENT_DUE (#403), once for each order, after the move is saved: the units held
 * for the replacement stay held, the units that came back and passed the check go back on sale, and the shopper gets
 * one email. Nothing asks for a credit note or a refund: the first invoice stays, and so does the payment. Each
 * listener has no transaction, because each calls another service, which no open transaction may do. Each runs again
 * until it succeeds, and a repeat changes nothing: a committed reservation stays committed, a reservation comes back
 * once, and the outbox keeps an email's key once. No listener waits for another. The design:
 * docs/design/low-level/issue-403-replacement.md.
 */
@Component
class ReplacementsDue {

  private static final Logger LOG = LoggerFactory.getLogger(ReplacementsDue.class);

  private final OrderBook book;
  private final ReturnedLines lines;
  private final Replacements replacements;
  private final InventoryApi inventory;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ReplacementsDue(
      OrderBook book,
      ReturnedLines lines,
      Replacements replacements,
      InventoryApi inventory,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.lines = lines;
    this.replacements = replacements;
    this.inventory = inventory;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /**
   * The replacement's units were held for 30 minutes at the press; now they stay held until the replacement ships
   * (#435). The sweeper gives an active reservation back only 15 minutes after its hold, so a listener that comes so
   * late finds it given back, and says so for the alarm (#177).
   */
  @ApplicationModuleListener(id = "order.hold_replacement_stock", propagation = Propagation.NOT_SUPPORTED)
  void hold(OrderReplacementDue due) {
    OrderId id = due.order();
    Replacements.Replacement replacement =
        replacements.of(id).orElseThrow(() -> new IllegalStateException("no replacement of order " + id.value()));
    ReservationMove move = inventory.commit(replacement.reservation());
    if (move.outcome() == MoveOutcome.NOT_ALLOWED) {
      LOG.atError()
          .addKeyValue("event", "replacement_lost_its_stock")
          .addKeyValue("orderId", id.value())
          .addKeyValue("reservationId", replacement.reservation().value())
          .addKeyValue("status", move.status())
          .log("the replacement of an order holds no stock");
    }
  }

  /** The units that came back and passed the check go back on sale, as for a return with a refund (#401). */
  @ApplicationModuleListener(id = "order.restock_replaced_order", propagation = Propagation.NOT_SUPPORTED)
  void restock(OrderReplacementDue due) {
    ReturnedOrders.putBack(book, lines, inventory, due.order());
  }

  /**
   * One email for each order, which says that the same item comes again at no charge and nothing is refunded. The key
   * names the order. A shopper who deleted the account since is told nothing (#167).
   */
  @ApplicationModuleListener(id = "order.replacement_due_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(OrderReplacementDue due) {
    OrderId id = due.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.replacement_due/" + id.value(), shopper.email(), new ReplacementDueEmail(OrderEmails.emailed(order)));
  }
}
