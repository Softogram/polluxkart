package com.polluxkart.order.internal;

import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.notification.api.OrderReturnDeclinedEmail;
import com.polluxkart.notification.api.OrderReturnRequestedEmail;
import com.polluxkart.order.api.OrderReturnDeclined;
import com.polluxkart.order.api.OrderReturnRequested;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.order.internal.persistence.ReturnRequests;
import com.polluxkart.shared.OrderId;
import java.util.UUID;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * The emails of a return (#151), one for each move, after the move is saved: a return asked for, and a return
 * declined, with the reason that the admin wrote for the shopper. Each listener has no transaction, because it calls
 * other services, which no open transaction may do, and each runs again until it succeeds; the outbox keeps an email's
 * key once, and the key names the move, because one order may be asked to return, declined and asked again. A shopper
 * who deleted the account since is told nothing (#167). The design: docs/design/low-level/issue-151-returns.md.
 */
@Component
class ReturnEmails {

  private final OrderBook book;
  private final ReturnRequests requests;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  ReturnEmails(OrderBook book, ReturnRequests requests, ShoppersApi shoppers, NotificationApi notification) {
    this.book = book;
    this.requests = requests;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /** "We have your request": why, and that the shop arranges the way back at its own cost. */
  @ApplicationModuleListener(id = "order.return_requested_email", propagation = Propagation.NOT_SUPPORTED)
  void asked(OrderReturnRequested asked) {
    ReturnReason reason =
        requests
            .reasonOf(asked.move())
            .orElseThrow(() -> new IllegalStateException("the return asked for in " + asked.move() + " has no reason"));
    ShownOrder order = orderOf(asked.order());
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.return_requested/" + asked.move(),
        shopper.email(),
        new OrderReturnRequestedEmail(OrderEmails.emailed(order), reason.toldAs()));
  }

  /** "We could not accept the return": the admin's reason, the note of the move, as they wrote it. */
  @ApplicationModuleListener(id = "order.return_declined_email", propagation = Propagation.NOT_SUPPORTED)
  void declined(OrderReturnDeclined declined) {
    UUID move = declined.move();
    String reason = requests.noteOf(move);
    if (reason == null) {
      throw new IllegalStateException("the declined return of " + move + " says no reason");
    }
    ShownOrder order = orderOf(declined.order());
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    notification.send(
        "order.return_declined/" + move,
        shopper.email(),
        new OrderReturnDeclinedEmail(OrderEmails.emailed(order), reason));
  }

  private ShownOrder orderOf(OrderId id) {
    return book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
  }
}
