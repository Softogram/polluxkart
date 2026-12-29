package com.polluxkart.order.internal;

import com.polluxkart.identity.api.AccountDeleted;
import com.polluxkart.identity.api.Contact;
import com.polluxkart.identity.api.ShoppersApi;
import com.polluxkart.notification.api.CashPaidBackEmail;
import com.polluxkart.notification.api.NotificationApi;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;

/**
 * What follows a payback of a returned order's cash (#402): one email to its shopper. And when a shopper deletes the
 * account (#167), where the cash of their paybacks went is forgotten. Each runs with no transaction open, and a second
 * delivery of its event changes nothing.
 */
@Component
class PaidBackCash {

  private final OrderBook book;
  private final CashPaybackBook paybacks;
  private final CashPaybacks cash;
  private final ShoppersApi shoppers;
  private final NotificationApi notification;

  PaidBackCash(
      OrderBook book,
      CashPaybackBook paybacks,
      CashPaybacks cash,
      ShoppersApi shoppers,
      NotificationApi notification) {
    this.book = book;
    this.paybacks = paybacks;
    this.cash = cash;
    this.shoppers = shoppers;
    this.notification = notification;
  }

  /**
   * One email for each payback, which names the amount, the way and the bank's reference, never where the money went.
   * The key names the order, which is paid back once at most. A shopper who deleted the account since is told nothing
   * (#167).
   */
  @ApplicationModuleListener(id = "order.cash_paid_back_email", propagation = Propagation.NOT_SUPPORTED)
  void tell(CashPaidBack paid) {
    OrderId id = paid.order();
    ShownOrder order =
        book.shown(id).orElseThrow(() -> new IllegalStateException("no order " + id.value() + " for its event"));
    Contact shopper = shoppers.contactOf(order.shopper());
    if (shopper == null) {
      return;
    }
    CashPayback payback =
        paybacks.of(id).orElseThrow(() -> new IllegalStateException("no payback of order " + id.value()));
    notification.send("order.cash_paid_back/" + id.value(), shopper.email(), emailOf(order, payback));
  }

  /** Where the money of the account's paybacks went is the shopper's, and goes with the account (#167). */
  @ApplicationModuleListener(id = "order.forget_paybacks_of_deleted_account", propagation = Propagation.NOT_SUPPORTED)
  void forget(AccountDeleted deleted) {
    cash.forget(deleted.userId(), deleted.at());
  }

  static CashPaidBackEmail emailOf(ShownOrder order, CashPayback payback) {
    CashPayback.Sent sent = payback.sent();
    return new CashPaidBackEmail(
        order.number(),
        order.page(),
        sent.amount(),
        sent.way() == PaybackWay.UPI ? CashPaidBackEmail.Way.UPI : CashPaidBackEmail.Way.BANK_TRANSFER,
        sent.reference());
  }
}
