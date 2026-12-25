package com.polluxkart.order.internal;

import com.polluxkart.audit.api.AuditEntry;
import com.polluxkart.audit.api.AuditedAction;
import com.polluxkart.audit.api.AuditedField;
import com.polluxkart.order.internal.persistence.CollectedCash;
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
 * An admin records that the courier paid the shop the cash of an order paid in cash on delivery (#150): once for each
 * order, under the order's lock, with the record, the payment status and the audit entry in one transaction. The
 * design: docs/design/low-level/issue-150-mark-delivered-and-cash-collected.md.
 */
@Service
public class CashCollections {

  private static final Logger LOG = LoggerFactory.getLogger(CashCollections.class);

  private final OrderBook book;
  private final CollectedCash collected;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final TransactionTemplate transaction;

  CashCollections(
      OrderBook book,
      CollectedCash collected,
      ApplicationEventPublisher events,
      Clock clock,
      PlatformTransactionManager transactions) {
    this.book = book;
    this.collected = collected;
    this.events = events;
    this.clock = clock;
    this.transaction = new TransactionTemplate(transactions);
  }

  /**
   * Records the cash of the order, or answers with what this key recorded before. Call it with no transaction open.
   *
   * @param key the page's own, one for each confirm dialog
   * @throws ServiceException {@code order_not_found} for a number that no order has; {@code cash_key_reused} for a key
   *     that recorded another order's cash; {@code not_paid_in_cash} for an order paid online; {@code
   *     cash_collected_already} when another press recorded it; {@code order_not_delivered} for an order that did not
   *     reach its shopper. Nothing changed then
   */
  public CashCollection record(UserId admin, String number, UUID key) {
    OrderId order =
        book.idOf(number)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this number"));
    CashCollection recorded = Objects.requireNonNull(transaction.execute(status -> recordHeld(admin, order, key)));
    LOG.atInfo()
        .addKeyValue("event", "order_cash_collected")
        .addKeyValue("orderId", order.value())
        .log("an admin recorded the cash of an order");
    return recorded;
  }

  private CashCollection recordHeld(UserId admin, OrderId order, UUID key) {
    // Held until the transaction ends: a move or another record of the same order waits here, and then reads what this
    // one did. Each statement below comes after the lock, so it reads what was saved while this one waited.
    CollectedCash.Held held =
        collected
            .hold(order)
            .orElseThrow(() -> new ServiceException(OrderErrorCode.ORDER_NOT_FOUND, "no order has this id"));
    Optional<CashCollection> earlier = collected.withKey(key);
    if (earlier.isPresent()) {
      if (earlier.get().order().equals(order)) {
        return earlier.get();
      }
      throw new ServiceException(OrderErrorCode.CASH_KEY_REUSED, "the key recorded the cash of another order");
    }
    if (held.method() != PaymentMethod.CASH_ON_DELIVERY) {
      throw new ServiceException(OrderErrorCode.NOT_PAID_IN_CASH, "the order is paid " + held.method());
    }
    if (collected.of(order).isPresent()) {
      throw new ServiceException(OrderErrorCode.CASH_COLLECTED_ALREADY, "another press recorded the cash");
    }
    if (!CashCollection.AT_ITS_SHOPPER.contains(held.status())) {
      throw new ServiceException(OrderErrorCode.ORDER_NOT_DELIVERED, "the order is " + held.status());
    }
    if (!CashCollection.mayRecord(held.method(), held.payment(), held.status())) {
      // Only a cash order whose cash was recorded leaves COD_PENDING, and then it has its record: the database refuses
      // it otherwise (orders_cash_collected_as_recorded).
      throw new IllegalStateException("the cash of an order without its record is " + held.payment());
    }
    Instant at = clock.instant().truncatedTo(ChronoUnit.MICROS);
    var made = new CashCollection(order, key, admin, at);
    collected.write(made);
    if (!book.markCashCollected(order)) {
      throw new IllegalStateException("the payment status of order " + order.value() + " did not follow its cash");
    }
    events.publishEvent(
        new AuditEntry(
            UUID.randomUUID(),
            at,
            Mover.admin(admin).actor(),
            AuditedAction.ORDER_CASH_COLLECTED,
            held.number(),
            List.of(
                new AuditEntry.Change(
                    AuditedField.ORDER_PAYMENT_STATUS,
                    PaymentStatus.COD_PENDING.name(),
                    PaymentStatus.COD_COLLECTED.name())),
            MDC.get("requestId")));
    return made;
  }
}
