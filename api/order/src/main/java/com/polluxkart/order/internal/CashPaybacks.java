package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.CashPaybackBook;
import com.polluxkart.order.internal.persistence.OrderBook;
import com.polluxkart.shared.OrderId;
import com.polluxkart.shared.ServiceException;
import com.polluxkart.shared.UserId;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An admin records that the shop paid back the cash of a returned order paid in cash on delivery (#402): once for each
 * order, under the order's lock, with the record, the payment status, the audit entry and the event of its email in
 * one transaction. Where the money went stands in the record alone: no log line, audit entry or event names it. The
 * design: docs/design/low-level/issue-402-cash-paid-back.md.
 */
@Service
public class CashPaybacks {

  private static final Logger LOG = LoggerFactory.getLogger(CashPaybacks.class);

  private final OrderBook book;
  private final CashPaybackBook paybacks;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  CashPaybacks(
      OrderBook book,
      CashPaybackBook paybacks,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.paybacks = paybacks;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Records the payback of the order, or answers with what this key recorded before with the same details. Call it
   * with no transaction open.
   *
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code order_not_found} for a number that no order has; {@code payback_key_reused} for a
   *     key that recorded another order's payback, or this one's with other details; {@code not_paid_in_cash} for an
   *     order paid online; {@code cash_paid_back_already} when another press recorded it; {@code cash_not_owed} for an
   *     order that owes no cash; {@code payback_amount_wrong} for an amount other than the order's total. Nothing
   *     changed then
   */
  public CashPayback record(UserId admin, String number, PaybackAsked asked, UUID key) {
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    CashPayback recorded = Objects.requireNonNull(transaction.execute(status -> recordHeld(admin, order, asked, key)));
    LOG.atInfo()
        .addKeyValue("event", "order_cash_paid_back")
        .addKeyValue("orderId", order.value())
        .log("an admin recorded the cash paid back of a returned order");
    return recorded;
  }

  private CashPayback recordHeld(UserId admin, OrderId order, PaybackAsked asked, UUID key) {
    // Held until the transaction ends: a move, the record of the cash or another payback of the same order waits here,
    // and then reads what this one did. Each statement below comes after the lock, so it reads what was saved while
    // this one waited.
    CashPaybackBook.Held held =
        paybacks
            .hold(order)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
    Optional<CashPayback> earlier = paybacks.withKey(key);
    if (earlier.isPresent()) {
      if (earlier.get().order().equals(order) && earlier.get().is(asked)) {
        return earlier.get();
      }
      throw new ServiceException(
          OrderErrorCode.PAYBACK_KEY_REUSED, "the key recorded another payback, or this one with other details");
    }
    if (held.method() != PaymentMethod.CASH_ON_DELIVERY) {
      throw new ServiceException(OrderErrorCode.NOT_PAID_IN_CASH, "the order is paid " + held.method());
    }
    if (paybacks.of(order).isPresent()) {
      throw new ServiceException(OrderErrorCode.CASH_PAID_BACK_ALREADY, "another press recorded the payback");
    }
    if (!CashPayback.mayRecord(held.method(), held.payment(), held.status())) {
      throw new ServiceException(
          OrderErrorCode.CASH_NOT_OWED, "the order is " + held.status() + " and its payment " + held.payment());
    }
    if (!asked.amount().equals(held.total())) {
      throw new ServiceException(OrderErrorCode.PAYBACK_AMOUNT_WRONG, "the amount is not the order's total");
    }
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var made = new CashPayback(order, key, CashPayback.Sent.of(asked), admin, at, null);
    paybacks.write(made);
    if (!book.markCashPaidBack(order)) {
      throw new IllegalStateException("the payment status of order " + order.value() + " did not follow its payback");
    }
    events.publishEvent(
        new AuditEntry(
            UUID.randomUUID(),
            at,
            Mover.admin(admin).actor(),
            AuditedAction.ORDER_CASH_PAID_BACK,
            held.number(),
            List.of(
                new AuditEntry.Change(
                    AuditedField.ORDER_PAYMENT_STATUS,
                    PaymentStatus.REFUND_PENDING.name(),
                    PaymentStatus.REFUNDED.name())),
            MDC.get("requestId")));
    events.publishEvent(new CashPaidBack(order));
    return made;
  }

  /**
   * Forgets where the money of every payback of a deleted account went (#167), at the moment that the account's row
   * keeps for its deletion. A second call finds nothing more. Call it with no transaction open.
   */
  public void forget(UserId shopper, Instant deletedAt) {
    int forgotten = paybacks.forgetOf(shopper, deletedAt);
    if (forgotten > 0) {
      LOG.atInfo()
          .addKeyValue("event", "cash_paybacks_forgotten")
          .addKeyValue("userId", shopper.value())
          .addKeyValue("paybacks", forgotten)
          .log("where the cash of a deleted account's paybacks went is forgotten");
    }
  }
}
